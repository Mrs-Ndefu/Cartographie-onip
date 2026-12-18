package com.onip.facm01.agent;


import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.agent.dto.ChangePasswordRequest;
import com.onip.facm01.security.JwtAuthFilter;
import com.onip.facm01.zone.ZoneSiteService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;

/**
 * Endpoints en libre-service pour l'agent connecté (tout rôle), à distinguer de
 * AgentController qui est réservé aux ADMIN pour gérer les AUTRES agents.
 */
@RestController
@RequestMapping("/api/me")
public class AgentSelfController {

    private final AgentService agentService;
    private final AgentRepository agentRepository;
    private final ZoneSiteService zoneSiteService;
    private final MobileAppTracker mobileAppTracker;

    public AgentSelfController(AgentService agentService, AgentRepository agentRepository, ZoneSiteService zoneSiteService,
                               MobileAppTracker mobileAppTracker) {
        this.agentService = agentService;
        this.agentRepository = agentRepository;
        this.zoneSiteService = zoneSiteService;
        this.mobileAppTracker = mobileAppTracker;
    }

    // Compte bloqué (par son chef d'équipe ou un ADMIN) : 401, l'app ferme alors la session
    // (les fiches restent sur l'appareil) et la reconnexion est refusée tant qu'il est bloqué.
    @GetMapping
    public ResponseEntity<AgentDto> me(HttpServletRequest request) {
        Agent agent = currentAgent(request);
        if (!agent.isActive()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        // Version et adresse de l'app relevées à chaque ouverture de l'accueil.
        mobileAppTracker.record(agent.getId(), request);
        return ResponseEntity.ok(AgentDto.from(agent));
    }

    // Sites importés de la zone de l'agent connecté (page Zones > Sites du tableau de bord) :
    // l'app mobile ne propose que ces noms dans la fiche de repérage du chef d'équipe.
    @GetMapping("/zone-sites")
    public List<ZoneSiteService.ZoneSiteOption> zoneSites(HttpServletRequest request) {
        // Toutes les zones d'un chef d'équipe à plusieurs zones.
        return currentAgent(request).getWorkZones().stream()
                .flatMap(z -> zoneSiteService.optionsForZone(z).stream())
                .toList();
    }

    @PutMapping("/password")
    public AgentDto changePassword(@Valid @RequestBody ChangePasswordRequest req, HttpServletRequest request) {
        Agent agent = currentAgent(request);
        return AgentDto.from(agentService.changeOwnPassword(agent.getId(), req.currentPassword(), req.newPassword()));
    }

    @PostMapping("/photo")
    public AgentDto uploadPhoto(@RequestParam("file") MultipartFile file, HttpServletRequest request) {
        Agent agent = currentAgent(request);
        try {
            agentService.updatePhoto(agent.getId(), file.getBytes(), file.getContentType());
        } catch (IOException e) {
            throw new UncheckedIOException("Impossible de lire le fichier envoyé", e);
        }
        return AgentDto.from(agentService.getAgent(agent.getId()));
    }

    private Agent currentAgent(HttpServletRequest request) {
        Object agentId = request.getAttribute(JwtAuthFilter.AGENT_ID_ATTRIBUTE);
        if (agentId == null) {
            throw new IllegalStateException("Non authentifié");
        }
        return agentRepository.findById(UUID.fromString(agentId.toString()))
                .orElseThrow(() -> new IllegalArgumentException("Agent introuvable"));
    }
}
