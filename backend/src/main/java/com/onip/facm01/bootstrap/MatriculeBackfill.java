package com.onip.facm01.bootstrap;

import com.onip.facm01.agent.AgentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

// Au démarrage : les comptes créés avant les matricules reçoivent le leur (ONIP-00001...), dans
// l'ordre de création. Après DataSeeder (Order), pour que les comptes de démarrage en aient aussi.
@Component
@Order(100)
public class MatriculeBackfill implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(MatriculeBackfill.class);

    private final AgentService agentService;

    public MatriculeBackfill(AgentService agentService) {
        this.agentService = agentService;
    }

    @Override
    public void run(String... args) {
        int done = agentService.backfillMatricules();
        if (done > 0) {
            log.info("Matricule attribué à {} compte(s) existant(s)", done);
        }
    }
}
