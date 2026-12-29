package com.onip.facm01.paie;

import com.onip.facm01.attendance.Attendance;
import com.onip.facm01.attendance.AttendanceRepository;
import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.contrat.Contrat;
import com.onip.facm01.contrat.ContratRepository;
import com.onip.facm01.contrat.ModeRemuneration;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Rémunération journalière des agents d'une campagne : pour chaque contrat payé par jour de
 * présence, (transport + prime + extra) × présences (PRÉSENT ou RETARD notées par l'encadrement).
 * Sert au paiement jour par jour et au suivi du coût de la campagne face à son budget prévisionnel.
 * Les congés payés, retenues et ajustements restent dans l'état de paie mensuel.
 */
@Service
public class RemunerationCampagneService {

    /** Un agent payé par jour : taux, présences de la campagne jusqu'à la date, présence du jour. */
    public record Ligne(Contrat contrat, String nom, String matricule, BigDecimal parJour, int presences,
                        BigDecimal cumul, String statutJour, BigDecimal duJour) {
        public boolean venuLeJour() {
            return duJour.signum() > 0;
        }
    }

    /** Totaux par devise (CDF, USD). */
    public record Total(String devise, BigDecimal jour, BigDecimal cumul, long payesJour) {
    }

    /** Un agent payé au mois : salaire, transport, prime et extra mensuels. */
    public record LigneMensuelle(Contrat contrat, String nom, String matricule, BigDecimal parMois) {
    }

    public record Etat(LocalDate jour, LocalDate debut, LocalDate fin, List<Ligne> lignes, List<Total> totaux,
                       long autresContrats, List<LigneMensuelle> mensuels) {
        /** Coût cumulé en CDF (le budget est en francs congolais). */
        public BigDecimal cumulCdf() {
            return totaux.stream().filter(t -> "CDF".equals(t.devise())).map(Total::cumul).findFirst().orElse(BigDecimal.ZERO);
        }

        /** Part du budget (en CDF) consommée par les présences, en pourcentage ; null sans budget. */
        public Integer pourcentBudget(BigDecimal budget) {
            if (budget == null || budget.signum() <= 0) {
                return null;
            }
            return cumulCdf().multiply(BigDecimal.valueOf(100)).divide(budget, 0, java.math.RoundingMode.HALF_UP).intValue();
        }
    }

    /**
     * Ce que l'on doit à une personne dans une devise, pour ses contrats payés par jour de présence :
     * taux journalier (transport + prime + extra) du contrat en cours ou du dernier, présences
     * notées (présent ou en retard) couvertes par ses contrats et leurs campagnes, et cumul dû.
     */
    public record Montant(String devise, BigDecimal parJour, int presences, BigDecimal cumul, String unite) {
        public Montant(String devise, BigDecimal parJour, int presences, BigDecimal cumul) {
            this(devise, parJour, presences, cumul, "jour");
        }
    }

    private final ContratRepository contrats;
    private final AttendanceRepository presences;
    private final ObjectifJournalierService objectifs;

    public RemunerationCampagneService(ContratRepository contrats, AttendanceRepository presences,
                                       ObjectifJournalierService objectifs) {
        this.contrats = contrats;
        this.presences = presences;
        this.objectifs = objectifs;
    }

    @Transactional(readOnly = true)
    public Etat etat(Campagne c, LocalDate jour) {
        LocalDate debut = c.getDateDebut();
        LocalDate fin = c.getDateFin() != null && c.getDateFin().isBefore(jour) ? c.getDateFin() : jour;
        List<Contrat> deCampagne = contrats.findByCampagne_Id(c.getId());
        List<Contrat> journaliers = deCampagne.stream()
                .filter(x -> x.getModeRemuneration() == ModeRemuneration.JOURNALIER && x.getMontant() != null)
                .toList();
        Set<UUID> comptes = new HashSet<>();
        journaliers.forEach(x -> {
            if (x.getDossier().getAgent() != null) {
                comptes.add(x.getDossier().getAgent().getId());
            }
        });
        Map<UUID, Map<LocalDate, Attendance>> parCompte = new HashMap<>();
        if (!comptes.isEmpty() && !fin.isBefore(debut)) {
            presences.findForAgents(comptes, debut, fin.isBefore(jour) ? jour : fin).forEach(a ->
                    parCompte.computeIfAbsent(a.getAgent().getId(), k -> new HashMap<>()).put(a.getJour(), a));
        }
        List<Ligne> lignes = new ArrayList<>();
        Map<String, BigDecimal[]> parDevise = new TreeMap<>();
        Map<String, Long> payesJour = new HashMap<>();
        for (Contrat x : journaliers) {
            UUID compte = x.getDossier().getAgent() == null ? null : x.getDossier().getAgent().getId();
            Map<LocalDate, Attendance> siens = compte == null ? Map.of() : parCompte.getOrDefault(compte, Map.of());
            BigDecimal parJour = x.getTauxJournalier();
            int n = 0;
            for (Map.Entry<LocalDate, Attendance> e : siens.entrySet()) {
                LocalDate j = e.getKey();
                if (!j.isBefore(debut) && !j.isAfter(fin) && x.couvre(j) && e.getValue().getStatus().venu()) {
                    n++;
                }
            }
            Attendance duJour = siens.get(jour);
            boolean paye = duJour != null && duJour.getStatus().venu() && x.couvre(jour) && !jour.isBefore(debut)
                    && (c.getDateFin() == null || !jour.isAfter(c.getDateFin()));
            String statut = !x.couvre(jour) ? "hors contrat" : compte == null ? "sans compte"
                    : duJour == null ? "non noté" : duJour.getStatus().name();
            BigDecimal cumul = parJour.multiply(BigDecimal.valueOf(n));
            BigDecimal du = paye ? parJour : BigDecimal.ZERO;
            lignes.add(new Ligne(x, x.getDossier().getNomComplet(), x.getDossier().getMatricule(), parJour, n, cumul, statut, du));
            BigDecimal[] t = parDevise.computeIfAbsent(Objects.requireNonNullElse(x.getDevise(), "CDF"),
                    k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            t[0] = t[0].add(du);
            t[1] = t[1].add(cumul);
            if (paye) {
                payesJour.merge(x.getDevise(), 1L, Long::sum);
            }
        }
        lignes.sort(Comparator.comparing((Ligne l) -> !l.venuLeJour()).thenComparing(Ligne::nom, String.CASE_INSENSITIVE_ORDER));
        List<Total> totaux = parDevise.entrySet().stream()
                .map(e -> new Total(e.getKey(), e.getValue()[0], e.getValue()[1], payesJour.getOrDefault(e.getKey(), 0L)))
                .toList();
        List<LigneMensuelle> mensuels = deCampagne.stream()
                .filter(x -> x.getModeRemuneration() == ModeRemuneration.FORFAIT && x.getMontant() != null)
                .map(x -> new LigneMensuelle(x, x.getDossier().getNomComplet(), x.getDossier().getMatricule(), x.getTotalMensuel()))
                .sorted(Comparator.comparing(LigneMensuelle::nom, String.CASE_INSENSITIVE_ORDER))
                .toList();
        return new Etat(jour, debut, fin, lignes, totaux, deCampagne.size() - journaliers.size() - mensuels.size(), mensuels);
    }

    /**
     * Montant dû à chacun de ces comptes jusqu'à la date (incluse), par devise : contrats payés par
     * jour de présence ou par jour où le target est atteint. Les autres comptes n'apparaissent pas.
     */
    @Transactional(readOnly = true)
    public Map<UUID, List<Montant>> dusParCompte(java.util.Collection<UUID> comptes, LocalDate jusqua) {
        if (comptes == null || comptes.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<Contrat>> parCompte = new HashMap<>();
        LocalDate depuis = null;
        for (Contrat x : contrats.findByDossier_Agent_IdIn(comptes)) {
            boolean parTarget = x.getModeRemuneration() == ModeRemuneration.OBJECTIF;
            if ((x.getModeRemuneration() != ModeRemuneration.JOURNALIER && !parTarget) || x.getMontant() == null
                    || x.getDossier().getAgent() == null || x.getDateDebut().isAfter(jusqua)) {
                continue;
            }
            parCompte.computeIfAbsent(x.getDossier().getAgent().getId(), k -> new ArrayList<>()).add(x);
            depuis = depuis == null || x.getDateDebut().isBefore(depuis) ? x.getDateDebut() : depuis;
        }
        if (parCompte.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<Attendance>> venues = new HashMap<>();
        presences.findForAgents(parCompte.keySet(), depuis, jusqua).forEach(a -> {
            if (a.getStatus().venu()) {
                venues.computeIfAbsent(a.getAgent().getId(), k -> new ArrayList<>()).add(a);
            }
        });
        Map<UUID, List<Montant>> out = new HashMap<>();
        parCompte.forEach((compte, liste) -> {
            liste.sort(Comparator.comparing(Contrat::getDateDebut));
            Map<String, Montant> parDevise = new TreeMap<>();
            for (Contrat x : liste) {
                String devise = Objects.requireNonNullElse(x.getDevise(), "CDF");
                int n = 0;
                BigDecimal taux;
                if (x.getModeRemuneration() == ModeRemuneration.OBJECTIF) {
                    // Jours où le target journalier de foyers est atteint.
                    LocalDate fin = x.getFinEffective().isBefore(jusqua) ? x.getFinEffective() : jusqua;
                    n = objectifs.jours(x, compte, x.getDateDebut(), fin).atteints();
                    taux = x.getMontant();
                } else {
                    for (Attendance a : venues.getOrDefault(compte, List.of())) {
                        LocalDate j = a.getJour();
                        if (x.couvre(j) && dansCampagne(x, j)) {
                            n++;
                        }
                    }
                    taux = x.getTauxJournalier();
                }
                String unite = x.getModeRemuneration() == ModeRemuneration.OBJECTIF ? "jour atteint" : "jour";
                Montant avant = parDevise.get(devise);
                parDevise.put(devise, new Montant(devise, taux, (avant == null ? 0 : avant.presences()) + n,
                        (avant == null ? BigDecimal.ZERO : avant.cumul()).add(taux.multiply(BigDecimal.valueOf(n))),
                        avant == null || avant.unite().equals(unite) ? unite : "jour"));
            }
            out.put(compte, List.copyOf(parDevise.values()));
        });
        return out;
    }

    private static boolean dansCampagne(Contrat x, LocalDate j) {
        Campagne c = x.getCampagne();
        return c == null || (!j.isBefore(c.getDateDebut()) && (c.getDateFin() == null || !j.isAfter(c.getDateFin())));
    }

    /** Extra d'un agent (0 par défaut), par jour ou par mois selon son contrat, selon notamment son rendement. */
    @Transactional
    public Contrat fixerExtra(UUID campagneId, UUID contratId, BigDecimal extra, String par) {
        Contrat c = contrats.findById(contratId)
                .filter(x -> x.getCampagne() != null && x.getCampagne().getId().equals(campagneId))
                .orElseThrow(() -> new IllegalArgumentException("Contrat introuvable dans cette campagne."));
        if (!c.isAvecExtra()) {
            throw new IllegalArgumentException("L'extra ne concerne que les contrats payés par jour de présence ou au mois.");
        }
        if (!c.getCampagne().isOuverte()) {
            throw new IllegalArgumentException("La campagne est clôturée : l'extra ne change plus.");
        }
        BigDecimal v = extra == null ? BigDecimal.ZERO : extra;
        if (v.signum() < 0 || v.scale() > 2 || v.compareTo(new BigDecimal("1000000000")) > 0) {
            throw new IllegalArgumentException("Extra invalide (0 ou plus).");
        }
        c.fixerExtra(v, par);
        return contrats.save(c);
    }
}
