package com.onip.facm01.acces;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.dto.AgentDto;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/** Demandes d'accès aux montants : page de suivi (décideurs et demandeurs), demande, réponse. */
@Controller
public class AccesChiffresController {

    private final AccesChiffresService service;
    private final AgentRepository agents;

    public AccesChiffresController(AccesChiffresService service, AgentRepository agents) {
        this.service = service;
        this.agents = agents;
    }

    private Agent moi(Authentication auth) {
        return agents.findByUsername(auth.getName()).orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    @GetMapping("/dashboard/acces-chiffres")
    public String page(Authentication auth, Model model) {
        Agent a = moi(auth);
        boolean decideur = AccesChiffresService.decideur(a);
        if (!decideur && !a.getRole().isAdminTier()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        model.addAttribute("currentAgent", AgentDto.from(a));
        model.addAttribute("decideur", decideur);
        model.addAttribute("peutDemander", service.peutDemander(a));
        model.addAttribute("maDemande", service.derniere(a.getId()).orElse(null));
        if (decideur) {
            model.addAttribute("demandes", service.toutes());
        }
        return "acces-chiffres";
    }

    @PostMapping("/dashboard/acces-chiffres/demande")
    public String demander(@RequestParam(required = false) String commentaire, @RequestParam(required = false) String retour,
                           Authentication auth, RedirectAttributes ra) {
        try {
            service.demander(moi(auth), commentaire);
            ra.addFlashAttribute("success", "Demande envoyée au DGA Tech et à la DGA Finances et RH. Vous serez notifié de leur réponse.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        // Retour sur la page d'où vient la demande (page interne seulement).
        return "redirect:" + (retour != null && retour.startsWith("/dashboard/") && !retour.startsWith("//") ? retour : "/dashboard/acces-chiffres");
    }

    @PostMapping("/dashboard/acces-chiffres/{id}/{decision}")
    public String decider(@PathVariable UUID id, @PathVariable String decision, @RequestParam(required = false) String reponse,
                          Authentication auth, RedirectAttributes ra) {
        Agent a = moi(auth);
        if (!AccesChiffresService.decideur(a)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        try {
            DemandeAccesChiffres d = switch (decision) {
                case "approuver" -> service.approuver(id, a, reponse);
                case "rejeter" -> service.rejeter(id, a, reponse);
                case "retirer" -> service.retirer(id, a);
                default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            };
            ra.addFlashAttribute("success", d.getAgentNom() + " : " + d.getStatut().label().toLowerCase() + ". Le demandeur est notifié.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/acces-chiffres";
    }
}
