package com.onip.facm01.team;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.agent.AgentService;
import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.attendance.Attendance;
import com.onip.facm01.attendance.AttendanceService;
import com.onip.facm01.attendance.AttendanceStatus;
import com.onip.facm01.security.JwtAuthFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Équipe du chef d'équipe connecté, gérée depuis l'app mobile : liste de ses agents, communes et
 * quartiers confiés à chacun (pris dans son propre périmètre), blocage / déblocage.
 */
@RestController
@RequestMapping("/api/team")
public class TeamController {

    // zoneId : zone de l'agent, parmi celles du chef (facultatif : déduite des quartiers choisis).
    public record TerritoryRequest(UUID zoneId, List<String> communes, List<String> quartiers) {
    }

    public record ActiveRequest(boolean active) {
    }

    // Présences d'un jour : une ligne par agent (statut null = pas encore noté).
    // heure : HH:mm (Kinshasa) à laquelle la présence a été notée ; ignorée à l'envoi.
    public record AttendanceEntry(UUID agentId, AttendanceStatus status, String note, String heure) {
    }

    public record AttendanceDay(LocalDate date, List<AttendanceEntry> entries) {
    }

    // Pointage du chef lui-même : heure de l'appui sur la tablette et position, si elle en a une.
    public record PointageRequest(java.time.Instant at, Double latitude, Double longitude, Double precision) {
    }

    // Pointage du jour (statut null = pas encore pointé) ; heure au format HH:mm, heure de Kinshasa.
    public record Pointage(LocalDate date, AttendanceStatus status, String heure, String heureLimite) {
    }

    private final AgentService agentService;
    private final AgentRepository agentRepository;

    private final AttendanceService attendanceService;

    public TeamController(AgentService agentService, AgentRepository agentRepository,
                          AttendanceService attendanceService) {
        this.agentService = agentService;
        this.agentRepository = agentRepository;
        this.attendanceService = attendanceService;
    }

    @GetMapping
    public List<AgentDto> list(HttpServletRequest request) {
        Agent chef = currentChef(request);
        return agentRepository.findBySuperviseur_Id(chef.getId()).stream()
                .filter(a -> a.getRole() == AgentRole.AGENT)
                .sorted(Comparator.comparing(Agent::getFullName, String.CASE_INSENSITIVE_ORDER))
                .map(AgentDto::from)
                .toList();
    }

    @PutMapping("/{id}/territory")
    public AgentDto territory(@PathVariable UUID id, @RequestBody TerritoryRequest body, HttpServletRequest request) {
        Agent chef = currentChef(request);
        var zone = body.zoneId() == null ? null
                : chef.getWorkZones().stream().filter(z -> z.getId().equals(body.zoneId())).findFirst().orElse(null);
        return AgentDto.from(agentService.assignTerritory(id, zone, body.communes(), body.quartiers(), chef));
    }

    @PutMapping("/{id}/active")
    public AgentDto active(@PathVariable UUID id, @RequestBody ActiveRequest body, HttpServletRequest request) {
        return AgentDto.from(agentService.setActiveByChef(id, body.active(), currentChef(request)));
    }

    /** Présences du jour (aujourd'hui par défaut) pour les agents du chef. */
    @GetMapping("/attendance")
    public AttendanceDay attendance(@RequestParam(required = false) LocalDate date, HttpServletRequest request) {
        Agent chef = currentChef(request);
        LocalDate day = date == null ? AttendanceService.today() : date;
        Map<UUID, Attendance> marked = attendanceService.dayOfChef(chef, day);
        List<AttendanceEntry> entries = attendanceService.agentsOfChef(chef).stream()
                .map(a -> {
                    Attendance at = marked.get(a.getId());
                    return new AttendanceEntry(a.getId(), at == null ? null : at.getStatus(), at == null ? null : at.getNote(),
                            at == null ? null : at.getMarkedAt().atZone(com.onip.facm01.dashboard.DashboardService.ZONE)
                                    .toLocalTime().withSecond(0).withNano(0).toString());
                })
                .toList();
        return new AttendanceDay(day, entries);
    }

    /** Note (ou corrige) les présences d'un jour : aujourd'hui ou l'un des 7 derniers jours. */
    @PutMapping("/attendance")
    public AttendanceDay markAttendance(@RequestBody AttendanceDay body, HttpServletRequest request) {
        Agent chef = currentChef(request);
        attendanceService.mark(chef, body.date(), body.entries() == null ? List.of() : body.entries().stream()
                .map(e -> new AttendanceService.Entry(e.agentId(), e.status(), e.note()))
                .toList());
        return attendance(body.date(), request);
    }

    /** Pointage du chef connecté pour aujourd'hui. */
    @GetMapping("/me/attendance")
    public Pointage pointage(HttpServletRequest request) {
        return pointageDto(currentChef(request), AttendanceService.today());
    }

    /** Le chef pointe sa présence ; le premier pointage du jour fait foi. */
    @org.springframework.web.bind.annotation.PostMapping("/me/attendance")
    public Pointage pointer(@RequestBody PointageRequest body, HttpServletRequest request) {
        Agent chef = currentChef(request);
        Attendance a = attendanceService.pointer(chef, body.at(), body.latitude(), body.longitude(), body.precision());
        return pointageDto(chef, a.getJour());
    }

    private Pointage pointageDto(Agent chef, LocalDate jour) {
        Attendance a = attendanceService.pointageDu(chef, jour);
        String limite = AttendanceService.HEURE_LIMITE.toString();
        if (a == null) {
            return new Pointage(jour, null, null, limite);
        }
        String heure = a.getMarkedAt().atZone(com.onip.facm01.dashboard.DashboardService.ZONE).toLocalTime()
                .withSecond(0).withNano(0).toString();
        return new Pointage(jour, a.getStatus(), heure, limite);
    }

    private Agent currentChef(HttpServletRequest request) {
        Object agentId = request.getAttribute(JwtAuthFilter.AGENT_ID_ATTRIBUTE);
        if (agentId == null) {
            throw new IllegalStateException("Non authentifié");
        }
        Agent agent = agentRepository.findById(UUID.fromString(agentId.toString()))
                .orElseThrow(() -> new IllegalArgumentException("Compte introuvable"));
        if (agent.getRole() != AgentRole.CHEF_EQUIPE || !agent.isActive()) {
            throw new IllegalArgumentException("Réservé aux chefs d'équipe.");
        }
        return agent;
    }
}
