package com.onip.facm01.bootstrap;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AvatarImage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

// Au démarrage : réduit les photos de profil enregistrées en grand avant que l'envoi ne les réduise
// (cf. AvatarImage). Sans effet ensuite.
@Component
public class AvatarShrinkMigration implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AvatarShrinkMigration.class);
    private static final int HEAVY_BYTES = 150 * 1024;

    private final AgentRepository agentRepository;

    public AvatarShrinkMigration(AgentRepository agentRepository) {
        this.agentRepository = agentRepository;
    }

    @Override
    @Transactional
    public void run(String... args) {
        for (Agent agent : agentRepository.findAll()) {
            byte[] photo = agent.getPhoto();
            if (photo == null || photo.length <= HEAVY_BYTES) {
                continue;
            }
            AvatarImage.shrink(photo).ifPresentOrElse(small -> {
                agent.setPhoto(small, "image/jpeg");
                agentRepository.save(agent);
                log.info("Photo de profil de {} réduite : {} Ko -> {} Ko", agent.getMatricule(), photo.length / 1024, small.length / 1024);
            }, () -> log.warn("Photo de profil de {} non réduite ({} Ko)", agent.getMatricule(), photo.length / 1024));
        }
    }
}
