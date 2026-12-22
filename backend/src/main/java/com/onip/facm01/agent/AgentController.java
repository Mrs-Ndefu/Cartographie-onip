package com.onip.facm01.agent;

import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.agent.dto.ChangeRoleRequest;
import com.onip.facm01.agent.dto.CreateAgentRequest;
import com.onip.facm01.agent.dto.ResetPasswordRequest;
import com.onip.facm01.agent.dto.SetActiveRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/agents")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
public class AgentController {

    private final AgentService agentService;
    private final AgentRepository agentRepository;
    private final AccountGuard accountGuard;

    public AgentController(AgentService agentService, AgentRepository agentRepository, AccountGuard accountGuard) {
        this.agentService = agentService;
        this.agentRepository = agentRepository;
        this.accountGuard = accountGuard;
    }

    // Mêmes règles que le tableau de bord (cf. AccountGuard) : un ADMIN ne gère pas les comptes
    // admin-tier, et seuls le super admin principal gère les comptes super admin.
    private Agent actor(Authentication authentication) {
        return agentRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalArgumentException("Compte introuvable"));
    }

    private void requireTarget(Authentication authentication, UUID id) {
        accountGuard.require(actor(authentication), agentService.getAgent(id));
    }

    @GetMapping
    public List<AgentDto> list(Authentication authentication) {
        Agent viewer = actor(authentication);
        return agentService.listAgents().stream().filter(a -> !accountGuard.hiddenFrom(viewer, a))
                .map(AgentDto::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AgentDto create(@Valid @RequestBody CreateAgentRequest request, Authentication authentication) {
        accountGuard.requireRole(actor(authentication), request.role());
        Agent agent = agentService.createAgentFromStaffList(
                request.username(), request.password(), request.fullName(), request.role());
        return AgentDto.from(agent);
    }

    @PatchMapping("/{id}/active")
    public AgentDto setActive(@PathVariable UUID id, @Valid @RequestBody SetActiveRequest request, Authentication authentication) {
        requireTarget(authentication, id);
        return AgentDto.from(agentService.setActive(id, request.active()));
    }

    @PatchMapping("/{id}/role")
    public AgentDto changeRole(@PathVariable UUID id, @Valid @RequestBody ChangeRoleRequest request, Authentication authentication) {
        requireTarget(authentication, id);
        accountGuard.requireRole(actor(authentication), request.role());
        return AgentDto.from(agentService.changeRole(id, request.role()));
    }

    @PostMapping("/{id}/reset-password")
    public AgentDto resetPassword(@PathVariable UUID id, @Valid @RequestBody ResetPasswordRequest request, Authentication authentication) {
        requireTarget(authentication, id);
        return AgentDto.from(agentService.resetPassword(id, request.newPassword()));
    }
}
