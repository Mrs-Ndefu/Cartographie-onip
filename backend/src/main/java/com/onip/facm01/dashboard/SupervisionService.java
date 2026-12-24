package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.campagne.CampagneService;
import com.onip.facm01.campagne.CampagneStatut;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Vue « supervision » de la page Statistiques, propre au super-superviseur : suivi des opérations
 * (rythme des 7 derniers jours face à l'objectif, qualité des fiches, classement des superviseurs,
 * campagnes en cours, alertes). Lecture seule, toutes zones.
 */
@Service
public class SupervisionService {

    /** Une alerte : niveau (bad, warn) et texte. */
    public record Alerte(String niveau, String texte) {
    }

    public record Supervision(SupervisorHistoryService.AdminHistory equipes, List<CampagneService.Resume> campagnes,
                              List<Alerte> alertes) {
        public SupervisorHistoryService.Performance total() {
            return equipes.total();
        }

        /** Superviseurs actifs sur les 7 derniers jours. */
        public long superviseursActifs() {
            return equipes.supervisors().stream().filter(b -> b.total().joursActifs() > 0).count();
        }

        /** Hauteur de référence du graphique des 7 jours (objectif ou foyers, +15 %). */
        public int maxGraphique() {
            int m = total().jours().stream().mapToInt(j -> Math.max(j.foyers(), j.objectif())).max().orElse(1);
            return Math.max(1, Math.round(m * 1.15f));
        }
    }

    private final SupervisorHistoryService historique;
    private final CampagneService campagnes;

    public SupervisionService(SupervisorHistoryService historique, CampagneService campagnes) {
        this.historique = historique;
        this.campagnes = campagnes;
    }

    @Transactional(readOnly = true)
    public Supervision supervision(Agent viewer) {
        SupervisorHistoryService.AdminHistory h = historique.adminHistory();
        List<CampagneService.Resume> enCours = campagnes.visibles(viewer).stream()
                .filter(c -> c.getStatut() == CampagneStatut.EN_COURS)
                .map(campagnes::resume)
                .toList();
        List<Alerte> alertes = new ArrayList<>();
        for (SupervisorHistoryService.SupervisorBlock b : h.supervisors()) {
            SupervisorHistoryService.Performance p = b.total();
            String nom = b.superviseur().getFullName();
            if (p.foyers() > 0 && p.joursActifs() == 0) {
                alertes.add(new Alerte("bad", "Équipe de " + nom + " : aucun foyer enregistré depuis 7 jours"));
            } else if (p.aujourdHui().objectif() > 0 && p.aujourdHui().foyers() * 2 < p.aujourdHui().objectif()) {
                alertes.add(new Alerte("warn", "Équipe de " + nom + " : " + p.aujourdHui().foyers() + " foyer(s) aujourd'hui pour un objectif de "
                        + p.aujourdHui().objectif()));
            }
            if (p.score() != null && p.score() < 50) {
                alertes.add(new Alerte("bad", "Équipe de " + nom + " : qualité médiocre (note " + p.score() + "/100, "
                        + p.aCompleter() + " fiche(s) à compléter)"));
            }
            if (p.horsZone() > 0) {
                alertes.add(new Alerte("warn", "Équipe de " + nom + " : " + p.horsZone() + " foyer(s) enregistré(s) hors de la zone"));
            }
        }
        for (CampagneService.Resume r : enCours) {
            if (r.joursPrevus() != null && r.joursPrevus() > 0 && r.objectifTotal() > 0) {
                int attenduALaDate = Math.round(r.objectifTotal() * Math.min(1f, (float) r.jourCourant() / r.joursPrevus()));
                if (r.foyers() * 10 < attenduALaDate * 7) {
                    alertes.add(new Alerte("warn", "Campagne « " + r.campagne().getNom() + " » en retard : "
                            + r.foyers() + " foyers pour " + attenduALaDate + " attendus à ce jour"));
                }
            }
        }
        if (h.unassigned().total().foyers() > 0 || !h.unassigned().teams().isEmpty()) {
            alertes.add(new Alerte("warn", h.unassigned().teams().size() + " équipe(s) sans superviseur"));
        }
        return new Supervision(h, enCours, alertes);
    }
}
