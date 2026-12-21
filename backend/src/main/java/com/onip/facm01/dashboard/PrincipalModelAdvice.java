package com.onip.facm01.dashboard;

import com.onip.facm01.agent.AccountGuard;
import com.onip.facm01.agent.AgentRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Pages du tableau de bord : « estPrincipal » vaut true pour le super admin principal, seul à voir
 * les boutons de suppression définitive (foyers, fiches de repérage).
 */
@ControllerAdvice(annotations = Controller.class)
public class PrincipalModelAdvice {

    private final AgentRepository agentRepository;
    private final AccountGuard accountGuard;

    public PrincipalModelAdvice(AgentRepository agentRepository, AccountGuard accountGuard) {
        this.agentRepository = agentRepository;
        this.accountGuard = accountGuard;
    }

    @ModelAttribute("estPrincipal")
    public boolean estPrincipal(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || !accountGuard.hasPrincipal()) {
            return false;
        }
        return agentRepository.findByUsername(authentication.getName()).map(accountGuard::isPrincipal).orElse(false);
    }
}
