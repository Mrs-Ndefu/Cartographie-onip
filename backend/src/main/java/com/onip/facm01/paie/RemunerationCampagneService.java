package com.onip.facm01.paie;

import com.onip.facm01.attendance.Attendance;
import com.onip.facm01.attendance.AttendanceRepository;
import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.campagne.CampagneMembre;
import com.onip.facm01.campagne.CampagneMembreRepository;
import com.onip.facm01.contrat.Bareme;
import com.onip.facm01.contrat.BaremeRepository;
import com.onip.facm01.contrat.GrilleService;
import com.onip.facm01.contrat.ModeRemuneration;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Rémunération des membres d'une campagne selon la catégorie choisie à leur affectation (ligne de
 * la grille) : par jour de présence, (transport + prime + extra) × présences (PRÉSENT ou RETARD
 * notées par l'encadrement) ; au mois, (transport + prime + extra) par mois. Sert au paiement jour
 * par jour et au suivi du coût de la campagne face à son budget prévisionnel. Les congés payés,
 * retenues et ajustements restent dans l'état de paie mensuel.
 */
@Service
public class RemunerationCampagneService {

    /** Un membre payé par jour : taux, présences de la campagne jusqu'à la date, présence du jour. */
    public record Ligne(CampagneMembre membre, Bareme bareme, String nom, String matricule, BigDecimal parJour, int presences,
                        BigDecimal cumul, String statutJour, BigDecimal duJour, int primesSpeciales) {
        public boolean venuLeJour() {
            return duJour.signum() > 0;
        }
    }

    /** Un membre payé au mois : transport, prime et extra mensuels de sa catégorie. */
    public record LigneMensuelle(CampagneMembre membre, Bareme bareme, String nom, String matricule, BigDecimal parMois) {
    }

    /** Totaux par devise (CDF, USD). */
    public record Total(String devise, BigDecimal jour, BigDecimal cumul, long payesJour) {
    }

    /**
     * État à une date : membres payés par jour, membres payés au mois, membres payés autrement (target,
     * rendement) et membres sans catégorie (non payés par la campagne).
     */
    public record Etat(LocalDate jour, LocalDate debut, LocalDate fin, List<Ligne> lignes, List<Total> totaux,
                       long autresContrats, List<LigneMensuelle> mensuels, List<String> sansCategorie) {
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
     * Ce que l'on doit à une personne dans une devise, pour ses catégories payées par jour de
     * présence ou par jour où le target est atteint : taux, jours comptés et cumul dû.
     */
    public record Montant(String devise, BigDecimal parJour, int presences, BigDecimal cumul, String unite) {
        public Montant(String devise, BigDecimal parJour, int presences, BigDecimal cumul) {
            this(devise, parJour, presences, cumul, "jour");
        }
    }

    private final CampagneMembreRepository membres;
    private final BaremeRepository baremes;
    private final AttendanceRepository presences;
    private final ObjectifJournalierService objectifs;

    public RemunerationCampagneService(CampagneMembreRepository membres, BaremeRepository baremes,
                                       AttendanceRepository presences, ObjectifJournalierService objectifs) {
        this.membres = membres;
        this.baremes = baremes;
        this.presences = presences;
        this.objectifs = objectifs;
    }

    /** Ligne de la grille correspondant à la catégorie du membre (null sans catégorie ou si elle a disparu). */
    private static Bareme bareme(CampagneMembre m, List<Bareme> grille) {
        if (m.getCategorie() == null) {
            return null;
        }
        String k = GrilleService.cle(m.getCategorie());
        return grille.stream().filter(b -> GrilleService.cle(b.getFonction()).equals(k)).findFirst().orElse(null);
    }

    private static boolean dansCampagne(Campagne c, LocalDate j) {
        return !j.isBefore(c.getDateDebut()) && (c.getDateFin() == null || !j.isAfter(c.getDateFin()));
    }

    @Transactional(readOnly = true)
    public Etat etat(Campagne c, LocalDate jour) {
        LocalDate debut = c.getDateDebut();
        LocalDate fin = c.getDateFin() != null && c.getDateFin().isBefore(jour) ? c.getDateFin() : jour;
        List<Bareme> grille = baremes.findByCampagne_IdOrderByFonctionAsc(c.getId());
        List<CampagneMembre> equipe = membres.findByCampagne_Id(c.getId());
        List<CampagneMembre> journaliers = new ArrayList<>();
        List<LigneMensuelle> mensuels = new ArrayList<>();
        List<String> sansCategorie = new ArrayList<>();
        long autres = 0;
        Map<UUID, Bareme> parMembre = new HashMap<>();
        for (CampagneMembre m : equipe) {
            Bareme b = bareme(m, grille);
            if (b == null) {
                sansCategorie.add(m.getAgent().getFullName());
            } else if (b.getMode() == ModeRemuneration.JOURNALIER) {
                journaliers.add(m);
                parMembre.put(m.getId(), b);
            } else if (b.getMode() == ModeRemuneration.FORFAIT) {
                mensuels.add(new LigneMensuelle(m, b, m.getAgent().getFullName(), m.getAgent().getMatricule(), b.getMontant()));
            } else {
                autres++;
            }
        }
        Map<UUID, Map<LocalDate, Attendance>> parCompte = new HashMap<>();
        if (!journaliers.isEmpty() && !fin.isBefore(debut)) {
            presences.findForAgents(journaliers.stream().map(m -> m.getAgent().getId()).toList(), debut, fin.isBefore(jour) ? jour : fin)
                    .forEach(a -> parCompte.computeIfAbsent(a.getAgent().getId(), k -> new HashMap<>()).put(a.getJour(), a));
        }
        List<Ligne> lignes = new ArrayList<>();
        Map<String, BigDecimal[]> parDevise = new TreeMap<>();
        Map<String, Long> payesJour = new HashMap<>();
        for (CampagneMembre m : journaliers) {
            Bareme b = parMembre.get(m.getId());
            Map<LocalDate, Attendance> siens = parCompte.getOrDefault(m.getAgent().getId(), Map.of());
            BigDecimal parJour = b.getMontant();
            int n = 0, ps = 0;
            for (Map.Entry<LocalDate, Attendance> e : siens.entrySet()) {
                LocalDate j = e.getKey();
                if (!j.isBefore(debut) && !j.isAfter(fin) && e.getValue().getStatus().venu()) {
                    n++;
                    if (e.getValue().isPrimeSpeciale()) {
                        ps++;
                    }
                }
            }
            Attendance duJour = siens.get(jour);
            boolean dedans = dansCampagne(c, jour);
            boolean paye = duJour != null && duJour.getStatus().venu() && dedans;
            String statut = !dedans ? "hors campagne" : duJour == null ? "non noté" : duJour.getStatus().name();
            BigDecimal prime = b.isAvecPrimeSpeciale() ? b.getPrimeSpeciale() : BigDecimal.ZERO;
            if (prime.signum() == 0) {
                ps = 0;
            }
            BigDecimal cumul = parJour.multiply(BigDecimal.valueOf(n)).add(prime.multiply(BigDecimal.valueOf(ps)));
            BigDecimal du = paye ? (duJour.isPrimeSpeciale() ? parJour.add(prime) : parJour) : BigDecimal.ZERO;
            lignes.add(new Ligne(m, b, m.getAgent().getFullName(), m.getAgent().getMatricule(), parJour, n, cumul, statut, du, ps));
            BigDecimal[] t = parDevise.computeIfAbsent(Objects.requireNonNullElse(b.getDevise(), "CDF"),
                    k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            t[0] = t[0].add(du);
            t[1] = t[1].add(cumul);
            if (paye) {
                payesJour.merge(b.getDevise(), 1L, Long::sum);
            }
        }
        lignes.sort(Comparator.comparing((Ligne l) -> !l.venuLeJour()).thenComparing(Ligne::nom, String.CASE_INSENSITIVE_ORDER));
        mensuels.sort(Comparator.comparing(LigneMensuelle::nom, String.CASE_INSENSITIVE_ORDER));
        sansCategorie.sort(String.CASE_INSENSITIVE_ORDER);
        List<Total> totaux = parDevise.entrySet().stream()
                .map(e -> new Total(e.getKey(), e.getValue()[0], e.getValue()[1], payesJour.getOrDefault(e.getKey(), 0L)))
                .toList();
        return new Etat(jour, debut, fin, lignes, totaux, autres, mensuels, sansCategorie);
    }

    /**
     * Montant dû à chacun de ces comptes jusqu'à la date (incluse), par devise : catégories payées par
     * jour de présence ou par jour où le target est atteint. Les autres comptes n'apparaissent pas.
     */
    @Transactional(readOnly = true)
    public Map<UUID, List<Montant>> dusParCompte(Collection<UUID> comptes, LocalDate jusqua) {
        if (comptes == null || comptes.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<Bareme>> grilles = new HashMap<>();
        Map<UUID, List<Object[]>> parCompte = new HashMap<>();
        LocalDate depuis = null;
        for (CampagneMembre m : membres.findAll()) {
            if (m.getCategorie() == null || !comptes.contains(m.getAgent().getId())) {
                continue;
            }
            Campagne c = m.getCampagne();
            if (c.getDateDebut().isAfter(jusqua)) {
                continue;
            }
            Bareme b = bareme(m, grilles.computeIfAbsent(c.getId(), baremes::findByCampagne_IdOrderByFonctionAsc));
            if (b == null || (b.getMode() != ModeRemuneration.JOURNALIER && b.getMode() != ModeRemuneration.OBJECTIF)) {
                continue;
            }
            parCompte.computeIfAbsent(m.getAgent().getId(), k -> new ArrayList<>()).add(new Object[]{m, b});
            depuis = depuis == null || c.getDateDebut().isBefore(depuis) ? c.getDateDebut() : depuis;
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
            Map<String, Montant> parDevise = new TreeMap<>();
            for (Object[] x : liste) {
                CampagneMembre m = (CampagneMembre) x[0];
                Bareme b = (Bareme) x[1];
                Campagne c = m.getCampagne();
                String devise = Objects.requireNonNullElse(b.getDevise(), "CDF");
                LocalDate fin = c.getDateFin() != null && c.getDateFin().isBefore(jusqua) ? c.getDateFin() : jusqua;
                int n = 0;
                BigDecimal speciale = BigDecimal.ZERO;
                if (b.getMode() == ModeRemuneration.OBJECTIF) {
                    int objectif = m.objectifEffectif(c.getObjectifJour());
                    for (Integer f : objectifs.foyersParJour(compte, c.getDateDebut(), fin).values()) {
                        if (objectif > 0 && f >= objectif) {
                            n++;
                        }
                    }
                } else {
                    for (Attendance a : venues.getOrDefault(compte, List.of())) {
                        if (dansCampagne(c, a.getJour()) && !a.getJour().isAfter(fin)) {
                            n++;
                            if (a.isPrimeSpeciale() && b.isAvecPrimeSpeciale()) {
                                speciale = speciale.add(b.getPrimeSpeciale());
                            }
                        }
                    }
                }
                String unite = b.getMode() == ModeRemuneration.OBJECTIF ? "jour atteint" : "jour";
                Montant avant = parDevise.get(devise);
                parDevise.put(devise, new Montant(devise, b.getMontant(), (avant == null ? 0 : avant.presences()) + n,
                        (avant == null ? BigDecimal.ZERO : avant.cumul()).add(b.getMontant().multiply(BigDecimal.valueOf(n))).add(speciale),
                        avant == null || avant.unite().equals(unite) ? unite : "jour"));
            }
            out.put(compte, List.copyOf(parDevise.values()));
        });
        return out;
    }
}
