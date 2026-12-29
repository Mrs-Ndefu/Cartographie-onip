package com.onip.facm01.attendance;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.dashboard.DashboardService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Présences des agents : notées chaque jour par le chef d'équipe (app mobile), consultées par
 * le superviseur (son équipe), l'admin, le super-superviseur et la Direction générale (tous).
 */
@Service
@Transactional(readOnly = true)
public class AttendanceService {

    private static final Logger log = LoggerFactory.getLogger(AttendanceService.class);
    private static final Locale FR = Locale.FRENCH;

    // Le chef peut rattraper une journée oubliée (ou notée hors connexion) jusqu'à 7 jours après.
    public static final int JOURS_RATTRAPAGE = 7;

    public record Entry(UUID agentId, AttendanceStatus status, String note) {
    }

    /** Décompte d'une période. taux = jours venus / jours notés hors absences justifiées. */
    public record Stats(int present, int retard, int absent, int excuse) {
        static final Stats EMPTY = new Stats(0, 0, 0, 0);

        public int jours() {
            return present + retard + absent + excuse;
        }

        public int venus() {
            return present + retard;
        }

        public Integer taux() {
            int base = present + retard + absent;
            return base == 0 ? null : Math.round(venus() * 100f / base);
        }

        Stats plus(Stats o) {
            return new Stats(present + o.present, retard + o.retard, absent + o.absent, excuse + o.excuse);
        }

        static Stats of(List<Attendance> list) {
            int p = 0, r = 0, a = 0, e = 0;
            for (Attendance at : list) {
                switch (at.getStatus()) {
                    case PRESENT -> p++;
                    case RETARD -> r++;
                    case ABSENT -> a++;
                    case EXCUSE -> e++;
                }
            }
            return new Stats(p, r, a, e);
        }
    }

    public record Periods(LocalDate today, LocalDate weekStart, LocalDate monthStart, LocalDate yearStart) {
        static Periods of(LocalDate today) {
            return new Periods(today, today.with(DayOfWeek.MONDAY), today.withDayOfMonth(1), today.withDayOfYear(1));
        }

        public String weekLabel() {
            return "depuis le lundi " + weekStart.getDayOfMonth() + " " + weekStart.getMonth().getDisplayName(TextStyle.SHORT, FR);
        }

        public String monthLabel() {
            return capitalize(today.getMonth().getDisplayName(TextStyle.FULL, FR)) + " " + today.getYear();
        }

        public String yearLabel() {
            return "Année " + today.getYear();
        }
    }

    public record Row(Agent agent, String chef, Attendance today, Stats week, Stats month, Stats year) {
    }

    public record Overview(Periods periods, List<Row> rows, Stats today, int nonNotes, Stats week, Stats month, Stats year,
                           List<String> chefs) {
    }

    public record Day(LocalDate date, Attendance entry) {
        public boolean weekend() {
            return date.getDayOfWeek() == DayOfWeek.SUNDAY;
        }

        public String label() {
            return capitalize(date.getDayOfWeek().getDisplayName(TextStyle.SHORT, FR)) + " " + date.getDayOfMonth();
        }
    }

    public record MonthRow(String label, YearMonth month, Stats stats) {
    }

    public record Detail(Agent agent, String chef, Periods periods, Attendance today, Stats week, Stats month, Stats year,
                         YearMonth shown, String shownLabel, List<Day> days, List<MonthRow> months,
                         List<Attendance> recent) {
    }

    private final AttendanceRepository repository;
    private final AgentRepository agentRepository;
    private final com.onip.facm01.agent.AccountGuard accountGuard;

    public AttendanceService(AttendanceRepository repository, AgentRepository agentRepository,
                             com.onip.facm01.agent.AccountGuard accountGuard) {
        this.repository = repository;
        this.agentRepository = agentRepository;
        this.accountGuard = accountGuard;
    }

    public static LocalDate today() {
        return LocalDate.now(DashboardService.ZONE);
    }

    // Pointage du chef d'équipe : après cette heure (Kinshasa), il est noté « En retard ».
    public static final LocalTime HEURE_LIMITE = LocalTime.of(8, 30);

    // ---------------------------------------------------------------- pointage (chef d'équipe)

    /** Pointage du chef d'équipe pour ce jour, ou null. */
    public Attendance pointageDu(Agent chef, LocalDate date) {
        return repository.findByAgent_IdAndJour(chef.getId(), date).orElse(null);
    }

    /**
     * Le chef d'équipe pointe lui-même sa présence depuis la tablette, à l'heure de l'appui (le
     * pointage peut partir plus tard, hors connexion). Présent jusqu'à {@link #HEURE_LIMITE}, en
     * retard ensuite. Le premier pointage du jour fait foi : un second ne change rien.
     */
    /**
     * Saisit, change ou retire (vide ou 0) la prime spéciale d'un jour de présence (présent ou en
     * retard) d'un agent ou d'un chef d'équipe visible par le DGA Tech.
     */
    @Transactional
    public void fixerPrimeSpeciale(Agent par, UUID agentId, LocalDate jour, java.math.BigDecimal montant) {
        if (!accountGuard.peutPrimeSpeciale(par)) {
            throw new IllegalArgumentException("Seuls le DGA Tech, le DGA Finances et RH et le super admin principal saisissent la prime spéciale.");
        }
        if (montant != null && (montant.signum() < 0 || montant.scale() > 2
                || montant.compareTo(new java.math.BigDecimal("1000000000")) > 0)) {
            throw new IllegalArgumentException("Montant de prime spéciale invalide.");
        }
        if (jour == null || visibleAgents(par).stream().noneMatch(x -> x.getId().equals(agentId))) {
            throw new IllegalArgumentException("Agent introuvable dans votre périmètre.");
        }
        Attendance a = repository.findByAgent_IdAndJour(agentId, jour).orElse(null);
        if (a == null || !a.getStatus().venu()) {
            throw new IllegalArgumentException("La prime spéciale se saisit seulement un jour de présence.");
        }
        a.fixerPrimeSpeciale(montant, par.getFullName());
        log.info("Prime spéciale {} pour {} le {} par {}", a.isPrimeSpeciale() ? a.getPrimeSpecialeMontant() : "retirée",
                agentId, jour, par.getUsername());
    }

    @Transactional
    public Attendance pointer(Agent chef, Instant at, Double latitude, Double longitude, Double precisionM) {
        Instant now = Instant.now();
        // Horloge de la tablette en avance : on garde l'heure du serveur.
        Instant moment = at == null || at.isAfter(now.plusSeconds(300)) ? now : at;
        LocalDate jour = moment.atZone(DashboardService.ZONE).toLocalDate();
        if (jour.isBefore(today().minusDays(JOURS_RATTRAPAGE))) {
            throw new IllegalArgumentException("Pointage trop ancien (plus de " + JOURS_RATTRAPAGE + " jours).");
        }
        Attendance existant = pointageDu(chef, jour);
        if (existant != null) {
            return existant;
        }
        boolean retard = moment.atZone(DashboardService.ZONE).toLocalTime().isAfter(HEURE_LIMITE);
        Attendance a = new Attendance(chef, jour);
        a.pointer(retard ? AttendanceStatus.RETARD : AttendanceStatus.PRESENT, moment, latitude, longitude, precisionM, chef);
        log.info("Pointage du chef {} le {} : {}", chef.getUsername(), jour, a.getStatus());
        return repository.save(a);
    }

    // ---------------------------------------------------------------- saisie (chef d'équipe)

    /** Agents du chef d'équipe (actifs ou non), par nom. */
    public List<Agent> agentsOfChef(Agent chef) {
        return agentRepository.findBySuperviseur_Id(chef.getId()).stream()
                .filter(a -> a.getRole() == AgentRole.AGENT)
                .sorted(Comparator.comparing(Agent::getFullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** Présences déjà notées par le chef pour ce jour, par agent. */
    public Map<UUID, Attendance> dayOfChef(Agent chef, LocalDate date) {
        List<UUID> ids = agentsOfChef(chef).stream().map(Agent::getId).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return repository.findForAgents(ids, date, date).stream()
                .collect(Collectors.toMap(a -> a.getAgent().getId(), a -> a));
    }

    @Transactional
    public int mark(Agent chef, LocalDate date, List<Entry> entries) {
        LocalDate today = today();
        if (date == null || date.isAfter(today) || date.isBefore(today.minusDays(JOURS_RATTRAPAGE))) {
            throw new IllegalArgumentException(
                    "Les présences se notent pour aujourd'hui ou l'un des " + JOURS_RATTRAPAGE + " derniers jours.");
        }
        Map<UUID, Agent> team = agentsOfChef(chef).stream().collect(Collectors.toMap(Agent::getId, a -> a));
        int count = 0;
        for (Entry e : entries == null ? List.<Entry>of() : entries) {
            if (e == null || e.status() == null) {
                continue;
            }
            Agent agent = team.get(e.agentId());
            if (agent == null) {
                throw new IllegalArgumentException("Cet agent ne fait pas partie de votre équipe.");
            }
            Attendance a = repository.findByAgent_IdAndJour(agent.getId(), date).orElseGet(() -> new Attendance(agent, date));
            a.mark(e.status(), e.note(), chef);
            repository.save(a);
            count++;
        }
        log.info("Présences du {} notées par {} : {} agent(s)", date, chef.getUsername(), count);
        return count;
    }

    // ---------------------------------------------------------------- consultation (tableau de bord)

    public boolean canView(Agent viewer) {
        return viewer != null && viewer.getRole() != AgentRole.AGENT;
    }

    /** Agents et chefs d'équipe (qui pointent eux-mêmes) que ce compte peut suivre. */
    public List<Agent> visibleAgents(Agent viewer) {
        if (!canView(viewer)) {
            return List.of();
        }
        List<Agent> agents = switch (viewer.getRole()) {
            case SUPERVISEUR -> agentRepository.findAllById(agentRepository.findTeamIds(viewer.getId()));
            case CHEF_EQUIPE -> agentRepository.findBySuperviseur_Id(viewer.getId());
            default -> agentRepository.findAll();
        };
        return agents.stream()
                .filter(a -> a.getRole() == AgentRole.AGENT || a.getRole() == AgentRole.CHEF_EQUIPE)
                .sorted(Comparator.comparing(Agent::getFullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public Overview overview(Agent viewer, String query, String chefFilter) {
        Periods periods = Periods.of(today());
        List<Agent> all = visibleAgents(viewer);
        List<String> chefs = all.stream().map(AttendanceService::chefName).filter(c -> !c.isEmpty())
                .distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
        String q = query == null ? "" : query.strip().toLowerCase(FR);
        List<Agent> agents = all.stream()
                .filter(a -> q.isEmpty() || a.getFullName().toLowerCase(FR).contains(q)
                        || (a.getMatricule() != null && a.getMatricule().toLowerCase(FR).contains(q)))
                .filter(a -> chefFilter == null || chefFilter.isBlank() || chefFilter.equals(chefName(a)))
                .toList();

        Map<UUID, List<Attendance>> byAgent = new HashMap<>();
        if (!agents.isEmpty()) {
            repository.findForAgents(agents.stream().map(Agent::getId).toList(), periods.yearStart(), periods.today())
                    .forEach(a -> byAgent.computeIfAbsent(a.getAgent().getId(), k -> new ArrayList<>()).add(a));
        }
        List<Row> rows = new ArrayList<>();
        Stats tW = Stats.EMPTY, tM = Stats.EMPTY, tY = Stats.EMPTY, tD = Stats.EMPTY;
        int nonNotes = 0;
        for (Agent agent : agents) {
            List<Attendance> list = byAgent.getOrDefault(agent.getId(), List.of());
            Attendance today = list.stream().filter(a -> a.getJour().equals(periods.today())).findFirst().orElse(null);
            Stats w = Stats.of(since(list, periods.weekStart()));
            Stats m = Stats.of(since(list, periods.monthStart()));
            Stats y = Stats.of(list);
            rows.add(new Row(agent, chefName(agent), today, w, m, y));
            tW = tW.plus(w);
            tM = tM.plus(m);
            tY = tY.plus(y);
            if (today != null) {
                tD = tD.plus(Stats.of(List.of(today)));
            } else if (agent.isActive()) {
                nonNotes++;
            }
        }
        return new Overview(periods, rows, tD, nonNotes, tW, tM, tY, chefs);
    }

    /** Fiche d'un agent, ou null s'il n'est pas dans le périmètre du compte. */
    public Detail detail(Agent viewer, UUID agentId, YearMonth shown) {
        Agent agent = visibleAgents(viewer).stream().filter(a -> a.getId().equals(agentId)).findFirst().orElse(null);
        if (agent == null) {
            return null;
        }
        Periods periods = Periods.of(today());
        YearMonth current = YearMonth.from(periods.today());
        YearMonth month = shown == null || shown.isAfter(current) ? current : shown;

        List<Attendance> year = repository.findByAgent_IdAndJourBetweenOrderByJourDesc(
                agentId, periods.yearStart(), periods.today());
        Attendance today = year.stream().filter(a -> a.getJour().equals(periods.today())).findFirst().orElse(null);

        List<Attendance> monthEntries = month.getYear() == periods.today().getYear() ? year
                : repository.findByAgent_IdAndJourBetweenOrderByJourDesc(agentId, month.atDay(1), month.atEndOfMonth());
        Map<LocalDate, Attendance> byDay = monthEntries.stream()
                .collect(Collectors.toMap(Attendance::getJour, a -> a, (a, b) -> a));
        List<Day> days = new ArrayList<>();
        LocalDate last = month.equals(current) ? periods.today() : month.atEndOfMonth();
        for (LocalDate d = month.atDay(1); !d.isAfter(last); d = d.plusDays(1)) {
            days.add(new Day(d, byDay.get(d)));
        }

        List<MonthRow> months = new ArrayList<>();
        for (int m = periods.today().getMonthValue(); m >= 1; m--) {
            YearMonth ym = YearMonth.of(periods.today().getYear(), m);
            List<Attendance> inMonth = year.stream().filter(a -> YearMonth.from(a.getJour()).equals(ym)).toList();
            months.add(new MonthRow(monthLabel(ym), ym, Stats.of(inMonth)));
        }
        return new Detail(agent, chefName(agent), periods, today,
                Stats.of(since(year, periods.weekStart())), Stats.of(since(year, periods.monthStart())), Stats.of(year),
                month, monthLabel(month), days, months,
                year.stream().filter(a -> a.getStatus() != AttendanceStatus.PRESENT || a.getNote() != null).limit(30).toList());
    }

    private static List<Attendance> since(List<Attendance> list, LocalDate from) {
        return list.stream().filter(a -> !a.getJour().isBefore(from)).toList();
    }

    static String chefName(Agent agent) {
        Agent chef = agent.getSuperviseur();
        return chef == null ? "" : chef.getFullName();
    }

    private static String monthLabel(YearMonth ym) {
        return capitalize(ym.getMonth().getDisplayName(TextStyle.FULL, FR)) + " " + ym.getYear();
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
