package com.onip.facm01.bootstrap;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.zone.Zone;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

// Au démarrage : un superviseur affecté à une zone (ancien modèle, une seule zone par compte)
// la retrouve comme zone encadrée (Agent.supervisedZones, plusieurs possibles). Sans effet ensuite.
@Component
public class SupervisorZonesMigration implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(SupervisorZonesMigration.class);

    private final AgentRepository agentRepository;

    public SupervisorZonesMigration(AgentRepository agentRepository) {
        this.agentRepository = agentRepository;
    }

    @Override
    @Transactional
    public void run(String... args) {
        List<Agent> migrated = agentRepository.findAll().stream()
                .filter(a -> a.getRole() == AgentRole.SUPERVISEUR && a.getZone() != null)
                .toList();
        for (Agent supervisor : migrated) {
            if (!supervisor.supervisesZone(supervisor.getZone().getId())) {
                List<Zone> zones = new ArrayList<>(supervisor.getSupervisedZones());
                zones.add(supervisor.getZone());
                supervisor.setSupervisedZones(zones);
            }
            supervisor.setZone(null);
            agentRepository.save(supervisor);
        }
        if (!migrated.isEmpty()) {
            log.info("Zone de {} superviseur(s) reprise comme zone encadrée", migrated.size());
        }
    }
}
