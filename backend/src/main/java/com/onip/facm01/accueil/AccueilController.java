package com.onip.facm01.accueil;

import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.campagne.CampagneService;
import com.onip.facm01.campagne.CampagneStatut;
import com.onip.facm01.personnel.PersonnelService;
import com.onip.facm01.contrat.ContratService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

// Tableau de bord d'accueil (SIRH de l'opération) : première page après la connexion, pour tous
// les rôles du tableau de bord web (cf. SecurityConfig).
@Controller
public class AccueilController {

    private final AccueilService accueilService;
    private final AgentRepository agentRepository;
    private final CampagneService campagneService;
    private final PersonnelService personnelService;
    private final ContratService contratService;

    public AccueilController(AccueilService accueilService, AgentRepository agentRepository, CampagneService campagneService,
                             PersonnelService personnelService, ContratService contratService) {
        this.contratService = contratService;
        this.accueilService = accueilService;
        this.agentRepository = agentRepository;
        this.campagneService = campagneService;
        this.personnelService = personnelService;
    }

    @GetMapping("/dashboard/accueil")
    public String accueil(Authentication authentication, Model model) {
        var agent = agentRepository.findByUsername(authentication.getName()).orElseThrow();
        model.addAttribute("currentAgent", AgentDto.from(agent));
        model.addAttribute("a", accueilService.accueil(agent));
        model.addAttribute("objectifJour", AccueilService.OBJECTIF_JOUR);
        model.addAttribute("effectifs", agent.getRole().canViewPersonnel() ? personnelService.effectifs() : null);
        model.addAttribute("contratsFinProche", agent.getRole().canViewPersonnel() ? contratService.nombreFinProche() : null);
        // Campagnes en cours que ce compte peut voir (le superviseur et le chef d'équipe : les leurs).
        model.addAttribute("campagnesEnCours", campagneService.visibles(agent).stream()
                .filter(c -> c.getStatut() == CampagneStatut.EN_COURS).map(campagneService::resume).toList());
        return "accueil";
    }
}
