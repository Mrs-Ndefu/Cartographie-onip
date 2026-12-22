package com.onip.facm01.accueil;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.attendance.AttendanceService;
import com.onip.facm01.dashboard.DashboardService;
import com.onip.facm01.dashboard.SupervisorHistoryService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Page d'accueil du tableau de bord (SIRH de l'opération d'adressage) : chiffres du jour, rendement
 * par rapport à l'objectif de 30 foyers par jour et par agent, évolution sur 14 jours et alertes.
 * Le périmètre est celui des présences (AttendanceService.visibleAgents) : l'équipe du superviseur
 * ou du chef d'équipe, tous les agents pour les autres rôles.
 */
@Service
public class AccueilService {

    public static final int OBJECTIF_JOUR = SupervisorHistoryService.OBJECTIF_JOUR;
    public static final int JOURS_GRAPHIQUE = 14;
    private static final DateTimeFormatter LABEL = DateTimeFormatter.ofPattern("EEE dd/MM", Locale.FRENCH);

    /** Un jour du graphique : foyers enregistrés et objectif (30 par agent qui a enregistré ce jour-là). */
    public record Jour(String label, int foyers, int objectif) {
        public boolean atteint() {
            return objectif > 0 && foyers >= objectif;
        }
    }

    /** Agent sous l'objectif sur son dernier jour de travail. */
    public record Alerte(String nom, String chef, int foyers, String jour) {
    }

    public record Accueil(
            int agentsSuivis, int agentsActifs,
            int presents, int retards, int absents, int excuses, int nonNotes,
            int foyersJour, int objectifJour, Integer rendementJour,
            int foyersTotal, int foyersIncomplets,
            int agentsAuTravail,
            List<Jour> jours, List<Alerte> sousObjectif, List<String> absentsNonJustifies) {

        /** Part de l'objectif du jour atteinte, de 0 à 100. */
        public int progression() {
            return objectifJour == 0 ? 0 : Math.min(100, Math.round(foyersJour * 100f / objectifJour));
        }

        public int maxGraphique() {
            // 15 % de marge au-dessus du plus haut point, pour que le trait d'objectif reste visible.
            return Math.max(1, Math.round(jours.stream().mapToInt(j -> Math.max(j.foyers(), j.objectif())).max().orElse(1) * 1.15f));
        }
    }

    private final AttendanceService attendanceService;
    private final NamedParameterJdbcTemplate jdbc;

    public AccueilService(AttendanceService attendanceService, NamedParameterJdbcTemplate jdbc) {
        this.attendanceService = attendanceService;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Accueil accueil(Agent viewer) {
        List<Agent> agents = attendanceService.visibleAgents(viewer);
        AttendanceService.Overview presences = attendanceService.overview(viewer, null, null);
        LocalDate today = AttendanceService.today();
        LocalDate first = today.minusDays(JOURS_GRAPHIQUE - 1L);

        Map<UUID, Agent> byId = new HashMap<>();
        agents.forEach(a -> byId.put(a.getId(), a));

        // Foyers non retirés de ces agents, par agent et par jour (heure de Kinshasa).
        Map<UUID, int[]> parAgent = new HashMap<>();
        int foyersTotal = 0;
        int incomplets = 0;
        if (!agents.isEmpty()) {
            MapSqlParameterSource p = new MapSqlParameterSource()
                    .addValue("ids", byId.keySet())
                    .addValue("from", Timestamp.from(first.atStartOfDay(DashboardService.ZONE).toInstant()));
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select agent_id, created_at from households where archived = false and agent_id in (:ids) and created_at >= :from", p);
            for (Map<String, Object> r : rows) {
                UUID id = (UUID) r.get("agent_id");
                LocalDate d = ((Timestamp) r.get("created_at")).toInstant().atZone(DashboardService.ZONE).toLocalDate();
                int i = (int) (d.toEpochDay() - first.toEpochDay());
                if (i >= 0 && i < JOURS_GRAPHIQUE) {
                    parAgent.computeIfAbsent(id, k -> new int[JOURS_GRAPHIQUE])[i]++;
                }
            }
            Map<String, Object> totals = jdbc.queryForMap(
                    "select count(*) as total, count(*) filter (where status <> 'COMPLET') as incomplets "
                            + "from households where archived = false and agent_id in (:ids)",
                    new MapSqlParameterSource("ids", byId.keySet()));
            foyersTotal = ((Number) totals.get("total")).intValue();
            incomplets = ((Number) totals.get("incomplets")).intValue();
        }

        List<Jour> jours = new ArrayList<>();
        for (int i = 0; i < JOURS_GRAPHIQUE; i++) {
            int foyers = 0;
            int actifs = 0;
            for (int[] d : parAgent.values()) {
                foyers += d[i];
                if (d[i] > 0) actifs++;
            }
            jours.add(new Jour(LABEL.format(first.plusDays(i)), foyers, actifs * OBJECTIF_JOUR));
        }

        int t = JOURS_GRAPHIQUE - 1;
        int foyersJour = jours.get(t).foyers();
        int auTravail = (int) parAgent.values().stream().filter(d -> d[t] > 0).count();
        // Objectif du jour : 30 par agent venu (présent ou en retard) si les présences sont notées,
        // sinon 30 par agent qui a enregistré au moins un foyer aujourd'hui.
        int venus = presences.today().venus();
        int objectifJour = (venus > 0 ? venus : auTravail) * OBJECTIF_JOUR;
        Integer rendement = auTravail == 0 ? null : Math.round((float) foyersJour / auTravail);

        // Sous l'objectif : dernier jour où l'agent a enregistré (sur les 14 jours), s'il est sous 30.
        List<Alerte> sous = new ArrayList<>();
        parAgent.forEach((id, d) -> {
            for (int i = t; i >= 0; i--) {
                if (d[i] > 0) {
                    if (d[i] < OBJECTIF_JOUR) {
                        Agent a = byId.get(id);
                        sous.add(new Alerte(a.getFullName(), chef(a), d[i], jours.get(i).label()));
                    }
                    break;
                }
            }
        });
        sous.sort(Comparator.comparingInt(Alerte::foyers));

        List<String> absents = presences.rows().stream()
                .filter(r -> r.today() != null && r.today().getStatus() == com.onip.facm01.attendance.AttendanceStatus.ABSENT)
                .map(r -> r.agent().getFullName()).toList();

        AttendanceService.Stats s = presences.today();
        return new Accueil(agents.size(), (int) agents.stream().filter(Agent::isActive).count(),
                s.present(), s.retard(), s.absent(), s.excuse(), presences.nonNotes(),
                foyersJour, objectifJour, rendement, foyersTotal, incomplets, auTravail,
                jours, sous, absents);
    }

    private static String chef(Agent a) {
        return a.getSuperviseur() == null ? "" : a.getSuperviseur().getFullName();
    }
}
