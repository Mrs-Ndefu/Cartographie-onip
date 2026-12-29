package com.onip.facm01.notification;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class NotificationService {

    private final NotificationRepository repository;
    private final AgentRepository agents;

    public NotificationService(NotificationRepository repository, AgentRepository agents) {
        this.repository = repository;
        this.agents = agents;
    }

    /** Notifie chaque compte actif ayant l'un de ces rôles ; rend le nombre de destinataires. */
    @Transactional
    public int notifierRoles(Collection<AgentRole> roles, String titre, String message, String lien) {
        Set<UUID> destinataires = new LinkedHashSet<>();
        for (AgentRole r : roles) {
            agents.findByRoleAndActiveTrueOrderByFullNameAsc(r).stream().map(Agent::getId).forEach(destinataires::add);
        }
        destinataires.forEach(id -> repository.save(new Notification(id, court(titre, 200), court(message, 500), lien)));
        return destinataires.size();
    }

    /** Notifie un compte précis. */
    @Transactional
    public void notifierAgent(UUID agentId, String titre, String message, String lien) {
        repository.save(new Notification(agentId, court(titre, 200), court(message, 500), lien));
    }

    @Transactional(readOnly = true)
    public List<Notification> nonLues(UUID agentId) {
        return repository.findTop10ByDestinataireIdAndLuLeIsNullOrderByCreeLeDesc(agentId);
    }

    @Transactional(readOnly = true)
    public long nombreNonLues(UUID agentId) {
        return repository.countByDestinataireIdAndLuLeIsNull(agentId);
    }

    /** Marque lue une notification de ce compte et rend son lien (vide si elle n'est pas à lui). */
    @Transactional
    public Optional<String> ouvrir(UUID id, UUID agentId) {
        return repository.findByIdAndDestinataireId(id, agentId).map(n -> {
            n.marquerLue();
            return n.getLien() == null ? "" : n.getLien();
        });
    }

    @Transactional
    public void toutLire(UUID agentId) {
        repository.findByDestinataireIdAndLuLeIsNull(agentId).forEach(Notification::marquerLue);
    }

    private static String court(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
