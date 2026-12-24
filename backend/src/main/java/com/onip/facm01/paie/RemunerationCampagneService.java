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

    public record Etat(LocalDate jour, LocalDate debut, LocalDate fin, List<Ligne> lignes, List<Total> totaux,
                       long autresContrats) {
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

    private final ContratRepository contrats;
    private final AttendanceRepository presences;

    public RemunerationCampagneService(ContratRepository contrats, AttendanceRepository presences) {
        this.contrats = contrats;
        this.presences = presences;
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
        return new Etat(jour, debut, fin, lignes, totaux, deCampagne.size() - journaliers.size());
    }

    /** Extra journalier d'un agent (0 par défaut), selon notamment son rendement. */
    @Transactional
    public Contrat fixerExtra(UUID campagneId, UUID contratId, BigDecimal extra, String par) {
        Contrat c = contrats.findById(contratId)
                .filter(x -> x.getCampagne() != null && x.getCampagne().getId().equals(campagneId))
                .orElseThrow(() -> new IllegalArgumentException("Contrat introuvable dans cette campagne."));
        if (c.getModeRemuneration() != ModeRemuneration.JOURNALIER || c.getMontant() == null) {
            throw new IllegalArgumentException("L'extra journalier ne concerne que les contrats payés par jour de présence.");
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
