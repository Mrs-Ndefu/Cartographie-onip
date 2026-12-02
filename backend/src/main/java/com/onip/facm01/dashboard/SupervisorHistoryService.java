package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.household.DrcProvinces;
import com.onip.facm01.household.Household;
import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdStatus;
import com.onip.facm01.household.dto.HouseholdDto;
import com.onip.facm01.site.SiteRepository;
import com.onip.facm01.zone.Zone;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Historique du SUPERVISEUR : les performances de chacune de ses équipes (le chef d'équipe d'abord,
// puis ses agents), avec une appréciation (Excellent / Bon / Moyen / Médiocre) ; chaque ménage
// compte comme enregistré dans la zone de son auteur ou en dehors.
// Hiérarchie (cf. AgentRole.CHEF_EQUIPE) : superviseur -> chefs d'équipe -> agents, via
// Agent.superviseur aux deux niveaux. Un agent encore rattaché directement au superviseur (ancien
// lien) est rangé dans un groupe « Agents sans chef d'équipe ».
@Service
public class SupervisorHistoryService {

    public enum ZoneStatus { IN_ZONE, OUT_OF_ZONE, NO_ZONE }

    private record HistoryRow(HouseholdDto household, Agent agent, ZoneStatus zoneStatus) {
    }

    /** Performances d'un membre (ou total d'une équipe quand agent == null). */
    public record Performance(Agent agent, boolean chef, int foyers, int complets, int aCompleter,
                              int horsZone, int sites, int septJours, Instant derniereActivite) {
        // Part des foyers complets, en % entier (0 sans foyer).
        public int tauxComplet() {
            return foyers == 0 ? 0 : Math.round(complets * 100f / foyers);
        }

        // Note de qualité : % de foyers complets, moins la part de foyers enregistrés hors de la
        // zone (0 à 100). Null sans foyer (rien à apprécier).
        public Integer score() {
            if (foyers == 0) return null;
            return Math.max(0, Math.round((complets - horsZone) * 100f / foyers));
        }

        // Appréciation : Excellent (85 et plus), Bon (70 à 84), Moyen (50 à 69), Médiocre (moins de 50).
        public String appreciation() {
            Integer s = score();
            if (s == null) return null;
            if (s >= 85) return "Excellent";
            if (s >= 70) return "Bon";
            if (s >= 50) return "Moyen";
            return "Médiocre";
        }

        public boolean actifRecemment() {
            return derniereActivite != null && derniereActivite.isAfter(Instant.now().minus(Duration.ofDays(7)));
        }
    }

    /** Une équipe : chef (null pour les agents sans chef d'équipe), membres chef en tête, total. */
    public record Team(Agent chef, List<Performance> members, Performance total) {
        public int agentCount() {
            return (int) members.stream().filter(m -> !m.chef()).count();
        }
    }

    public record History(List<Agent> agents, List<Team> teams, Performance total,
                          long inZone, long outOfZone, long noZone) {
    }

    private final AgentRepository agentRepository;
    private final HouseholdRepository householdRepository;
    private final SiteRepository siteRepository;

    public SupervisorHistoryService(AgentRepository agentRepository, HouseholdRepository householdRepository,
                                    SiteRepository siteRepository) {
        this.agentRepository = agentRepository;
        this.householdRepository = householdRepository;
        this.siteRepository = siteRepository;
    }

    // Performances calculées sur tous les enregistrements (non retirés) des équipes du superviseur.
    @Transactional(readOnly = true)
    public History history(Agent superviseur) {
        return build(agentRepository.findBySuperviseur_Id(superviseur.getId()));
    }

    /** Un superviseur et les performances de ses équipes (page cachée de l'ADMIN). */
    public record SupervisorBlock(Agent superviseur, History history) {
        public Performance total() {
            return history.total();
        }
    }

    /** Historique de l'ADMIN : tous les superviseurs actifs, puis les équipes sans superviseur. */
    public record AdminHistory(List<SupervisorBlock> supervisors, History unassigned, Performance total,
                               long outOfZone, int teamCount, int agentCount) {
    }

    @Transactional(readOnly = true)
    public AdminHistory adminHistory() {
        List<SupervisorBlock> blocks = new ArrayList<>();
        for (Agent sup : agentRepository.findByRoleAndActiveTrueOrderByFullNameAsc(AgentRole.SUPERVISEUR)) {
            blocks.add(new SupervisorBlock(sup, history(sup)));
        }
        // Classement : meilleure note d'abord, puis le plus de foyers ; sans foyer en dernier.
        blocks.sort(Comparator.<SupervisorBlock>comparingInt(b -> b.total().score() == null ? -1 : b.total().score())
                .thenComparingInt(b -> b.total().foyers())
                .reversed());
        // Chefs d'équipe (avec leurs agents) qui ne sont encore rattachés à aucun superviseur.
        History unassigned = build(agentRepository.findBySuperviseurIsNullAndRoleAndActiveTrueOrderByFullNameAsc(AgentRole.CHEF_EQUIPE));
        List<History> all = new ArrayList<>(blocks.stream().map(SupervisorBlock::history).toList());
        all.add(unassigned);
        long outOfZone = all.stream().mapToLong(History::outOfZone).sum();
        int teams = (int) all.stream().flatMap(h -> h.teams().stream()).filter(t -> t.chef() != null).count();
        int agents = all.stream().flatMap(h -> h.teams().stream()).mapToInt(Team::agentCount).sum();
        return new AdminHistory(blocks, unassigned, sum(all.stream().map(History::total).toList()),
                outOfZone, teams, agents);
    }

    // Performances des comptes donnés (chefs d'équipe et/ou agents) et de leurs agents.
    private History build(List<Agent> directAccounts) {
        // Équipes : chaque chef d'équipe suivi de ses agents ; les agents rattachés directement
        // (sans chef d'équipe) forment un dernier groupe.
        Map<Agent, List<Agent>> teamsByChef = new LinkedHashMap<>();
        List<Agent> withoutChef = new ArrayList<>();
        List<Agent> direct = directAccounts.stream()
                .sorted(Comparator.comparing(Agent::getFullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
        for (Agent a : direct) {
            if (a.getRole() == AgentRole.CHEF_EQUIPE) {
                teamsByChef.put(a, agentRepository.findBySuperviseur_Id(a.getId()).stream()
                        .sorted(Comparator.comparing(Agent::getFullName, String.CASE_INSENSITIVE_ORDER))
                        .toList());
            } else {
                withoutChef.add(a);
            }
        }
        List<Agent> agents = new ArrayList<>();
        teamsByChef.forEach((chef, members) -> {
            agents.add(chef);
            agents.addAll(members);
        });
        agents.addAll(withoutChef);
        Map<UUID, Agent> byId = new HashMap<>();
        agents.forEach(a -> byId.put(a.getId(), a));
        if (byId.isEmpty()) {
            return new History(agents, List.of(), empty(), 0, 0, 0);
        }

        List<HistoryRow> all = householdRepository.findByAgent_IdInAndArchivedFalseOrderByCreatedAtDesc(byId.keySet())
                .stream()
                .map(h -> {
                    Agent agent = byId.get(h.getAgent().getId());
                    return new HistoryRow(HouseholdDto.from(h), agent, zoneStatus(h, agent.getZone()));
                })
                .toList();

        // Performances par agent.
        Map<UUID, int[]> counts = new HashMap<>(); // foyers, complets, horsZone, septJours
        Map<UUID, Instant> lastActivity = new HashMap<>();
        Instant weekAgo = Instant.now().minus(Duration.ofDays(7));
        for (HistoryRow r : all) {
            UUID id = r.agent().getId();
            int[] c = counts.computeIfAbsent(id, k -> new int[4]);
            c[0]++;
            if (r.household().status() == HouseholdStatus.COMPLET) c[1]++;
            if (r.zoneStatus() == ZoneStatus.OUT_OF_ZONE) c[2]++;
            Instant created = r.household().createdAt();
            if (created != null) {
                if (created.isAfter(weekAgo)) c[3]++;
                lastActivity.merge(id, created, (x, y) -> x.isAfter(y) ? x : y);
            }
        }
        Map<UUID, Integer> sites = new HashMap<>();
        for (Object[] r : siteRepository.countActiveByAgent(byId.keySet())) {
            UUID id = (UUID) r[0];
            sites.put(id, ((Number) r[1]).intValue());
            if (r[2] instanceof Instant last) lastActivity.merge(id, last, (x, y) -> x.isAfter(y) ? x : y);
        }

        List<Team> teams = new ArrayList<>();
        teamsByChef.forEach((chef, members) -> {
            List<Performance> perf = new ArrayList<>();
            perf.add(performance(chef, true, counts, sites, lastActivity));
            members.stream()
                    .map(a -> performance(a, false, counts, sites, lastActivity))
                    .sorted(Comparator.comparingInt(Performance::foyers).reversed())
                    .forEach(perf::add);
            teams.add(new Team(chef, perf, sum(perf)));
        });
        if (!withoutChef.isEmpty()) {
            List<Performance> perf = withoutChef.stream()
                    .map(a -> performance(a, false, counts, sites, lastActivity))
                    .sorted(Comparator.comparingInt(Performance::foyers).reversed())
                    .toList();
            teams.add(new Team(null, perf, sum(perf)));
        }

        long inZone = all.stream().filter(r -> r.zoneStatus() == ZoneStatus.IN_ZONE).count();
        long outOfZone = all.stream().filter(r -> r.zoneStatus() == ZoneStatus.OUT_OF_ZONE).count();
        long noZone = all.size() - inZone - outOfZone;

        return new History(agents, teams, sum(teams.stream().map(Team::total).toList()),
                inZone, outOfZone, noZone);
    }

    private static Performance performance(Agent agent, boolean chef, Map<UUID, int[]> counts,
                                           Map<UUID, Integer> sites, Map<UUID, Instant> lastActivity) {
        int[] c = counts.getOrDefault(agent.getId(), new int[4]);
        return new Performance(agent, chef, c[0], c[1], c[0] - c[1], c[2],
                sites.getOrDefault(agent.getId(), 0), c[3], lastActivity.get(agent.getId()));
    }

    private static Performance sum(List<Performance> list) {
        int foyers = 0, complets = 0, horsZone = 0, sites = 0, septJours = 0;
        Instant last = null;
        for (Performance p : list) {
            foyers += p.foyers();
            complets += p.complets();
            horsZone += p.horsZone();
            sites += p.sites();
            septJours += p.septJours();
            if (p.derniereActivite() != null && (last == null || p.derniereActivite().isAfter(last))) {
                last = p.derniereActivite();
            }
        }
        return new Performance(null, false, foyers, complets, foyers - complets, horsZone, sites, septJours, last);
    }

    private static Performance empty() {
        return new Performance(null, false, 0, 0, 0, 0, 0, 0, null);
    }

    // Dans la zone : même province, même ville, et commune parmi celles de la zone (sans tenir
    // compte des majuscules ni des accents). La province du ménage est déduite de sa ville si elle
    // n'a pas été saisie.
    static ZoneStatus zoneStatus(Household household, Zone zone) {
        if (zone == null) {
            return ZoneStatus.NO_ZONE;
        }
        var address = household.getAddress();
        if (address == null) {
            return ZoneStatus.OUT_OF_ZONE;
        }
        String province = DrcProvinces.resolve(address.getProvince(), address.getVille());
        boolean inZone = key(province).equals(key(zone.getProvince()))
                && key(address.getVille()).equals(key(zone.getVille()))
                && zone.getCommunes().stream().anyMatch(c -> key(c).equals(key(address.getCommune())))
                && (zone.getQuartiers().isEmpty()
                    || zone.getQuartiers().stream().anyMatch(q -> key(q).equals(key(address.getQuartier()))));
        return inZone ? ZoneStatus.IN_ZONE : ZoneStatus.OUT_OF_ZONE;
    }

    private static String key(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toUpperCase();
    }
}
