package com.onip.facm01.attendance;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.dto.AgentDto;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.UUID;

// Rubrique « Présences » de la gestion des agents : vue d'ensemble (aujourd'hui, semaine, mois,
// année) et fiche détaillée de chaque agent. Accès : cf. SecurityConfig (/dashboard/presences).
@Controller
public class AttendanceController {

    private final AttendanceService attendanceService;
    private final AgentRepository agentRepository;

    public AttendanceController(AttendanceService attendanceService, AgentRepository agentRepository) {
        this.attendanceService = attendanceService;
        this.agentRepository = agentRepository;
    }

    @GetMapping("/dashboard/presences")
    public String overview(@RequestParam(required = false) String q, @RequestParam(required = false) String chef,
                           Authentication authentication, Model model) {
        Agent viewer = viewer(authentication);
        model.addAttribute("currentAgent", AgentDto.from(viewer));
        model.addAttribute("overview", attendanceService.overview(viewer, q, chef));
        model.addAttribute("q", q == null ? "" : q);
        model.addAttribute("chef", chef == null ? "" : chef);
        return "presences";
    }

    @GetMapping("/dashboard/presences/{agentId}")
    public String detail(@PathVariable UUID agentId, @RequestParam(required = false) String mois,
                         Authentication authentication, Model model) {
        Agent viewer = viewer(authentication);
        YearMonth shown = null;
        if (mois != null && !mois.isBlank()) {
            try {
                shown = YearMonth.parse(mois);
            } catch (DateTimeParseException ignored) {
                // Mois mal écrit dans l'adresse : on montre le mois en cours.
            }
        }
        AttendanceService.Detail detail = attendanceService.detail(viewer, agentId, shown);
        if (detail == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent introuvable dans votre périmètre.");
        }
        model.addAttribute("currentAgent", AgentDto.from(viewer));
        model.addAttribute("d", detail);
        model.addAttribute("prevMonth", detail.shown().minusMonths(1).toString());
        model.addAttribute("nextMonth", detail.shown().isBefore(YearMonth.from(detail.periods().today()))
                ? detail.shown().plusMonths(1).toString() : null);
        return "presence-detail";
    }

    private Agent viewer(Authentication authentication) {
        Agent viewer = agentRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalArgumentException("Compte introuvable"));
        if (!attendanceService.canView(viewer)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return viewer;
    }
}
