package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.dto.AgentDto;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;


// Page "Historique" réservée au SUPERVISEUR (cf. SecurityConfig) : performances de ses équipes.
@Controller
public class SupervisorHistoryController {

    private final SupervisorHistoryService historyService;
    private final AgentRepository agentRepository;

    public SupervisorHistoryController(SupervisorHistoryService historyService, AgentRepository agentRepository) {
        this.historyService = historyService;
        this.agentRepository = agentRepository;
    }

    @GetMapping("/dashboard/historique")
    public String history(Authentication authentication, Model model) {
        Agent superviseur = agentRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalArgumentException("Compte introuvable"));
        SupervisorHistoryService.History history = historyService.history(superviseur);

        model.addAttribute("currentAgent", AgentDto.from(superviseur));
        model.addAttribute("agents", history.agents().stream().map(AgentDto::from).toList());
        model.addAttribute("teams", history.teams());
        model.addAttribute("total", history.total());
        model.addAttribute("chefCount", history.teams().stream().filter(t -> t.chef() != null).count());
        model.addAttribute("inZone", history.inZone());
        model.addAttribute("outOfZone", history.outOfZone());
        model.addAttribute("noZone", history.noZone());
        return "historique";
    }

    // Historique de l'ADMIN : performances de chaque superviseur et de ses équipes. Page
    // volontairement cachée — aucun lien dans le tableau de bord, accès par l'adresse
    // /dashboard/historique/superviseurs uniquement (ADMIN / SUPER_ADMIN / DIRECTION_GENERALE,
    // cf. SecurityConfig).
    @GetMapping("/dashboard/historique/superviseurs")
    public String adminHistory(Authentication authentication, Model model) {
        Agent admin = agentRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalArgumentException("Compte introuvable"));
        SupervisorHistoryService.AdminHistory history = historyService.adminHistory();
        model.addAttribute("currentAgent", AgentDto.from(admin));
        model.addAttribute("history", history);
        return "historique-admin";
    }
}
