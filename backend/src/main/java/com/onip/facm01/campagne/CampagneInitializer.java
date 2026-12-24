package com.onip.facm01.campagne;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Au démarrage : rattache les foyers d'avant les campagnes à une première campagne (cf. CampagneService#initialiserExistant). */
@Component
@Order(100)
public class CampagneInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CampagneInitializer.class);

    private final CampagneService service;
    private final boolean actif;

    public CampagneInitializer(CampagneService service, @Value("${app.campagnes.init-existant:true}") boolean actif) {
        this.service = service;
        this.actif = actif;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!actif) {
            return;
        }
        Campagne c = service.initialiserExistant();
        if (c != null) {
            log.info("Première campagne créée à partir des foyers existants : {} (depuis le {})", c.getNom(), c.getDateDebut());
        }
    }
}
