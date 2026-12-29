package com.onip.facm01.contrat;

import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.campagne.CampagneRepository;
import com.onip.facm01.campagne.CampagneStatut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Au démarrage, rattrape les membres des campagnes non clôturées restés sans catégorie
 * (affectés avant la catégorie automatique) : chacun prend celle de son rôle.
 */
@Component
public class CategoriesAuDemarrage {

    private static final Logger log = LoggerFactory.getLogger(CategoriesAuDemarrage.class);

    private final CampagneRepository campagnes;
    private final GrilleService grilles;

    public CategoriesAuDemarrage(CampagneRepository campagnes, GrilleService grilles) {
        this.campagnes = campagnes;
        this.grilles = grilles;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void rattraper() {
        try {
            int n = 0;
            for (Campagne c : campagnes.findAll()) {
                if (c.getStatut() != CampagneStatut.CLOTUREE) {
                    n += grilles.remplirSelonRole(c.getId());
                }
            }
            if (n > 0) {
                log.info("Catégories de campagne : {} membre(s) ont reçu la catégorie de leur rôle.", n);
            }
        } catch (RuntimeException e) {
            log.warn("Rattrapage des catégories de campagne impossible : {}", e.getMessage());
        }
    }
}
