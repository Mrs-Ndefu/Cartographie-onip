package com.onip.facm01.notification;

import com.onip.facm01.agent.AgentRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

import java.util.UUID;

/** Ouvrir une notification (la marque lue) ou tout marquer comme lu. */
@Controller
public class NotificationController {

    private final NotificationService service;
    private final AgentRepository agents;

    public NotificationController(NotificationService service, AgentRepository agents) {
        this.service = service;
        this.agents = agents;
    }

    @GetMapping("/dashboard/notifications/{id}")
    public String ouvrir(@PathVariable UUID id, Authentication auth) {
        UUID moi = agents.findByUsername(auth.getName()).orElseThrow().getId();
        String lien = service.ouvrir(id, moi).orElse("");
        // Seulement une page interne du tableau de bord (pas de redirection vers un autre site).
        return "redirect:" + (lien.startsWith("/dashboard/") && !lien.startsWith("//") ? lien : "/dashboard/accueil");
    }

    @PostMapping("/dashboard/notifications/lues")
    public String toutLire(Authentication auth, HttpServletRequest request) {
        agents.findByUsername(auth.getName()).ifPresent(a -> service.toutLire(a.getId()));
        String retour = request.getHeader("Referer");
        String chemin = retour == null ? null : java.net.URI.create(retour).getPath();
        return "redirect:" + (chemin != null && chemin.startsWith("/dashboard/") ? chemin : "/dashboard/accueil");
    }
}
