package com.onip.facm01.dashboard;

import com.onip.facm01.agent.AccountGuard;
import com.onip.facm01.agent.AgentRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Set;
import java.util.UUID;

/** Suppression définitive d'un foyer ou d'une fiche de repérage : super admin principal seul. */
@Controller
public class PurgeController {

    // Pages où revenir après la suppression (la fiche supprimée n'existe plus).
    private static final Set<String> RETOURS = Set.of(
            "/dashboard", "/dashboard/archives", "/dashboard/sites", "/dashboard/sites?retirees=true");

    private final PurgeService purgeService;
    private final AgentRepository agentRepository;
    private final AccountGuard accountGuard;

    public PurgeController(PurgeService purgeService, AgentRepository agentRepository, AccountGuard accountGuard) {
        this.purgeService = purgeService;
        this.agentRepository = agentRepository;
        this.accountGuard = accountGuard;
    }

    @PostMapping("/dashboard/households/{id}/delete")
    public String deleteHousehold(@PathVariable UUID id, @RequestParam(required = false) String returnTo,
                                  Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            requirePrincipal(authentication);
            String code = purgeService.deleteHousehold(id, authentication.getName());
            redirectAttributes.addFlashAttribute("success", "Foyer supprimé définitivement : " + code);
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + retour(returnTo, "/dashboard");
    }

    @PostMapping("/dashboard/sites/{id}/delete")
    public String deleteSite(@PathVariable UUID id, @RequestParam(required = false) String returnTo,
                             Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            requirePrincipal(authentication);
            String nom = purgeService.deleteSite(id, authentication.getName());
            redirectAttributes.addFlashAttribute("success", "Fiche de repérage supprimée définitivement : " + nom);
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + retour(returnTo, "/dashboard/sites");
    }

    private void requirePrincipal(Authentication authentication) {
        boolean principal = agentRepository.findByUsername(authentication.getName())
                .map(accountGuard::isPrincipal).orElse(false);
        if (!principal) {
            throw new IllegalArgumentException("Seul le super admin principal peut supprimer définitivement.");
        }
    }

    private static String retour(String returnTo, String parDefaut) {
        return returnTo != null && RETOURS.contains(returnTo) ? returnTo : parDefaut;
    }
}
