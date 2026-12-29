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
     * Administrateur ou super admin (hors principal) en lecture seule : les formulaires de saisie et
     * les liens de modification sont masqués (fragments/sidebar.html), sauf sur le registre des
     * agents (comptes), le profil et les notifications. Le serveur refuse de toute façon
     * (LectureSeuleFilter).
     */
    @ModelAttribute("lectureSeule")
    public boolean lectureSeule(Authentication authentication, HttpServletRequest request) {
        String p = request.getRequestURI();
        if (p.startsWith("/dashboard/agents") || p.startsWith("/dashboard/zones") || p.startsWith("/dashboard/personnel")
                || p.startsWith("/dashboard/contrats") || p.startsWith("/dashboard/affectations") || p.startsWith("/dashboard/profile")
                || p.startsWith("/dashboard/notifications")) {
            return false;
        }
        return accountGuard.lectureSeule(authentication);
    }

    /** Menu et pages : paie, rapports et budget des campagnes (cf. AccountGuard#adminSansChiffres). */
    @ModelAttribute("menuChiffres")
    public boolean menuChiffres(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return agentRepository.findByUsername(authentication.getName()).map(a -> !accountGuard.adminSansChiffres(a)).orElse(false);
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
