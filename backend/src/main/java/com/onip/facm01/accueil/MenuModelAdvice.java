package com.onip.facm01.accueil;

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

    public MenuModelAdvice(AgentRepository agentRepository) {
        this.agentRepository = agentRepository;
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
