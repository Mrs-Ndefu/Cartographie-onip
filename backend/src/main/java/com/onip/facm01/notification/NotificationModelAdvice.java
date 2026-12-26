package com.onip.facm01.notification;

import com.onip.facm01.agent.AgentRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.List;

/** Notifications non lues du compte connecté, pour la cloche (fragments/notif-bell.html). */
@ControllerAdvice(annotations = Controller.class)
public class NotificationModelAdvice {

    private final NotificationService service;
    private final AgentRepository agents;

    public NotificationModelAdvice(NotificationService service, AgentRepository agents) {
        this.service = service;
        this.agents = agents;
    }

    @ModelAttribute
    public void notifications(Authentication auth, Model model, jakarta.servlet.http.HttpServletRequest request) {
        // Pages du tableau de bord seulement (pas l'API de l'application mobile).
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null || !request.getRequestURI().startsWith("/dashboard")) {
            return;
        }
        agents.findByUsername(auth.getName()).ifPresent(a -> {
            long n = service.nombreNonLues(a.getId());
            model.addAttribute("nbNotifications", n);
            model.addAttribute("mesNotifications", n == 0 ? List.of() : service.nonLues(a.getId()));
        });
    }
}
