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
    private final com.onip.facm01.paie.PaieService paieService;
    private final com.onip.facm01.conge.CongeService congeService;
    private final com.onip.facm01.agent.AccountGuard accountGuard;

    public AccueilController(AccueilService accueilService, AgentRepository agentRepository, CampagneService campagneService,
                             PersonnelService personnelService, ContratService contratService,
                             com.onip.facm01.paie.PaieService paieService, com.onip.facm01.conge.CongeService congeService,
                             com.onip.facm01.agent.AccountGuard accountGuard) {
        this.contratService = contratService;
        this.paieService = paieService;
        this.congeService = congeService;
        this.accountGuard = accountGuard;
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
        model.addAttribute("effectifs", accountGuard.voitPersonnel(agent) ? personnelService.effectifs() : null);
        model.addAttribute("contratsFinProche", accountGuard.voitPersonnel(agent) ? contratService.nombreFinProche() : null);
        model.addAttribute("enConge", agent.getRole().canViewConges() ? congeService.enCongeAujourdhui() : null);
        model.addAttribute("congesEnAttente", agent.getRole().canViewConges() ? congeService.enAttente() : null);
        boolean paie = accountGuard.voitPaie(agent);
        model.addAttribute("paieAValider", paie ? paieService.aValider() : null);
        model.addAttribute("dernierePaie", paie ? paieService.dernierePaie() : null);
        // Campagnes en cours que ce compte peut voir (le superviseur et le chef d'équipe : les leurs).
        model.addAttribute("campagnesEnCours", campagneService.visibles(agent).stream()
                .filter(c -> c.getStatut() == CampagneStatut.EN_COURS).map(campagneService::resume).toList());
        return "accueil";
    }
}
