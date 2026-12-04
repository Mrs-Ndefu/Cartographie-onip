package com.onip.facm01.team;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.agent.AgentService;
import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.security.JwtAuthFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Équipe du chef d'équipe connecté, gérée depuis l'app mobile : liste de ses agents, communes et
 * quartiers confiés à chacun (pris dans son propre périmètre), blocage / déblocage.
 */
@RestController
@RequestMapping("/api/team")
public class TeamController {

    // zoneId : zone de l'agent, parmi celles du chef (facultatif : déduite des quartiers choisis).
    public record TerritoryRequest(UUID zoneId, List<String> communes, List<String> quartiers) {
    }

    public record ActiveRequest(boolean active) {
    }

    private final AgentService agentService;
    private final AgentRepository agentRepository;

    public TeamController(AgentService agentService, AgentRepository agentRepository) {
        this.agentService = agentService;
        this.agentRepository = agentRepository;
    }

    @GetMapping
    public List<AgentDto> list(HttpServletRequest request) {
        Agent chef = currentChef(request);
        return agentRepository.findBySuperviseur_Id(chef.getId()).stream()
                .filter(a -> a.getRole() == AgentRole.AGENT)
                .sorted(Comparator.comparing(Agent::getFullName, String.CASE_INSENSITIVE_ORDER))
                .map(AgentDto::from)
                .toList();
    }

    @PutMapping("/{id}/territory")
    public AgentDto territory(@PathVariable UUID id, @RequestBody TerritoryRequest body, HttpServletRequest request) {
        Agent chef = currentChef(request);
        var zone = body.zoneId() == null ? null
                : chef.getWorkZones().stream().filter(z -> z.getId().equals(body.zoneId())).findFirst().orElse(null);
        return AgentDto.from(agentService.assignTerritory(id, zone, body.communes(), body.quartiers(), chef));
    }

    @PutMapping("/{id}/active")
    public AgentDto active(@PathVariable UUID id, @RequestBody ActiveRequest body, HttpServletRequest request) {
        return AgentDto.from(agentService.setActiveByChef(id, body.active(), currentChef(request)));
    }

    private Agent currentChef(HttpServletRequest request) {
        Object agentId = request.getAttribute(JwtAuthFilter.AGENT_ID_ATTRIBUTE);
        if (agentId == null) {
            throw new IllegalStateException("Non authentifié");
        }
        Agent agent = agentRepository.findById(UUID.fromString(agentId.toString()))
                .orElseThrow(() -> new IllegalArgumentException("Compte introuvable"));
        if (agent.getRole() != AgentRole.CHEF_EQUIPE || !agent.isActive()) {
            throw new IllegalArgumentException("Réservé aux chefs d'équipe.");
        }
        return agent;
    }
}
