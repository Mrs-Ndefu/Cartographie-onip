package com.onip.facm01.accueil;

import com.onip.facm01.agent.AccountGuard;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Menu latéral commun à toutes les pages du tableau de bord (fragments/sidebar.html) : rôle du
 * compte connecté (« menuRole », pour n'afficher que les entrées qu'il peut ouvrir) et adresse de
 * la page (« menuPath », pour surligner l'entrée en cours).
 */
@ControllerAdvice(annotations = Controller.class)
public class MenuModelAdvice {

    private final AgentRepository agentRepository;
    private final AccountGuard accountGuard;

    public MenuModelAdvice(AgentRepository agentRepository, AccountGuard accountGuard) {
        this.agentRepository = agentRepository;
        this.accountGuard = accountGuard;
    }

    /**
     * Super admin autre que le principal (cf. AccountGuard#isSuperAdminRestreint) : le menu et les
     * pages masquent la partie RH, la paie, les rapports et l'historique des superviseurs.
     */
    @ModelAttribute("menuRestreint")
    public boolean menuRestreint(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return authentication.getAuthorities().stream().anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()))
                && !accountGuard.isPrincipalUsername(authentication.getName());
    }

    /**
     * Administrateur ou super admin (hors principal) en lecture seule : les formulaires de saisie et
     * les liens de modification sont masqués (fragments/sidebar.html), sauf sur le registre des
     * agents (comptes), le profil et les notifications. Le serveur refuse de toute façon
     * (LectureSeuleFilter).
     */
    @ModelAttribute("lectureSeule")
    public boolean lectureSeule(Authentication authentication, HttpServletRequest request) {
        String p = request.getRequestURI();
        if (p.startsWith("/dashboard/agents") || p.startsWith("/dashboard/profile") || p.startsWith("/dashboard/notifications")) {
            return false;
        }
        return accountGuard.lectureSeule(authentication);
    }

    @ModelAttribute("menuRole")
    public AgentRole menuRole(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        return agentRepository.findByUsername(authentication.getName()).map(a -> a.getRole()).orElse(null);
    }

    @ModelAttribute("menuPath")
    public String menuPath(HttpServletRequest request) {
        return request.getRequestURI();
    }
}
