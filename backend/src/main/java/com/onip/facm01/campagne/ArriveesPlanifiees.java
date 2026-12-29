package com.onip.facm01.campagne;

import com.onip.facm01.attendance.AttendanceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Change la zone des personnes arrivées dans une campagne après la fin de leur campagne
 * précédente : chaque nuit à 00:05 (heure de Kinshasa), et au démarrage pour rattraper un arrêt.
 */
@Configuration
@EnableScheduling
public class ArriveesPlanifiees {

    private static final Logger log = LoggerFactory.getLogger(ArriveesPlanifiees.class);

    private final CampagneService campagnes;

    public ArriveesPlanifiees(CampagneService campagnes) {
        this.campagnes = campagnes;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void auDemarrage() {
        appliquer();
    }

    @Scheduled(cron = "0 5 0 * * *", zone = "Africa/Kinshasa")
    public void appliquer() {
        try {
            int n = campagnes.appliquerArrivees(AttendanceService.today());
            if (n > 0) {
                log.info("Arrivées en campagne : zone changée pour {} personne(s).", n);
            }
        } catch (RuntimeException e) {
            log.warn("Arrivées en campagne : changement de zone impossible ({}).", e.getMessage());
        }
    }
}
