package com.onip.facm01.attendance;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.dto.AgentDto;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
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
    private final com.onip.facm01.agent.AccountGuard accountGuard;
    private final com.onip.facm01.paie.RemunerationCampagneService remunerations;

    public AttendanceController(AttendanceService attendanceService, AgentRepository agentRepository,
                                com.onip.facm01.agent.AccountGuard accountGuard,
                                com.onip.facm01.paie.RemunerationCampagneService remunerations) {
        this.attendanceService = attendanceService;
        this.agentRepository = agentRepository;
        this.accountGuard = accountGuard;
        this.remunerations = remunerations;
    }

    @GetMapping("/dashboard/presences")
    public String overview(@RequestParam(required = false) String q, @RequestParam(required = false) String chef,
                           Authentication authentication, Model model) {
        Agent viewer = viewer(authentication);
        model.addAttribute("currentAgent", AgentDto.from(viewer));
        AttendanceService.Overview overview = attendanceService.overview(viewer, q, chef);
        model.addAttribute("overview", overview);
        // Colonne « Montant dû » : direction (DG, DGA Tech, DGA Finances et RH) et super admin principal.
        if (accountGuard.voitMontantsPresences(viewer)) {
            java.util.Map<UUID, java.util.List<com.onip.facm01.paie.RemunerationCampagneService.Montant>> montants =
                    remunerations.dusParCompte(overview.rows().stream().map(r -> r.agent().getId()).toList(),
                            overview.periods().today());
            java.util.Map<String, java.math.BigDecimal> totaux = new java.util.TreeMap<>();
            montants.values().forEach(l -> l.forEach(m -> totaux.merge(m.devise(), m.cumul(), java.math.BigDecimal::add)));
            model.addAttribute("montants", montants);
            model.addAttribute("totauxMontants", totaux);
        }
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
        model.addAttribute("peutPrimeSpeciale", accountGuard.peutPrimeSpeciale(viewer));
        // Carte « Cumul dû » : mêmes personnes que la colonne « Montant dû » de la liste.
        if (accountGuard.voitMontantsPresences(viewer)) {
            model.addAttribute("montants", remunerations.dusParCompte(java.util.List.of(agentId), detail.periods().today())
                    .getOrDefault(agentId, java.util.List.of()));
        }
        model.addAttribute("prevMonth", detail.shown().minusMonths(1).toString());
        model.addAttribute("nextMonth", detail.shown().isBefore(YearMonth.from(detail.periods().today()))
                ? detail.shown().plusMonths(1).toString() : null);
        return "presence-detail";
    }

    @PostMapping("/dashboard/presences/{agentId}/prime-speciale")
    public String primeSpeciale(@PathVariable UUID agentId, @RequestParam String jour,
                                @RequestParam(required = false) String montant,
                                Authentication authentication, RedirectAttributes ra) {
        Agent viewer = viewer(authentication);
        java.time.LocalDate date;
        try {
            date = java.time.LocalDate.parse(jour);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Date invalide.");
        }
        try {
            java.math.BigDecimal m = null;
            if (montant != null && !montant.isBlank()) {
                try {
                    m = new java.math.BigDecimal(montant.trim().replace(" ", "").replace(',', '.'));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Montant de prime spéciale invalide.");
                }
            }
            attendanceService.fixerPrimeSpeciale(viewer, agentId, date, m);
            String le = date.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            ra.addFlashAttribute("success", m != null && m.signum() > 0
                    ? "Prime spéciale du " + le + " : " + com.onip.facm01.paie.PaieService.montant(m) + "."
                    : "Prime spéciale du " + le + " retirée.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/presences/" + agentId + "?mois=" + YearMonth.from(date);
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
