package com.onip.facm01.paie;

import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.campagne.CampagneMembre;
import com.onip.facm01.campagne.CampagneMembreRepository;
import com.onip.facm01.campagne.CampagneService;
import com.onip.facm01.campagne.TargetChef;
import com.onip.facm01.contrat.Contrat;
import com.onip.facm01.dashboard.DashboardService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Rémunération « selon le target » : un jour compte quand la personne a enregistré elle-même au
 * moins son target journalier de foyers (target propre saisi dans l'équipe de la campagne, sinon
 * celui de la campagne, le même pour tout le monde). Pour un chef d'équipe, la campagne peut
 * compter les foyers de toute son équipe (ses agents et lui) : son target est alors son target
 * propre s'il en a un, sinon la somme des targets de l'équipe.
 */
@Service
public class ObjectifJournalierService {

    /** Target retenu, jours où il est atteint, et foyers enregistrés sur la période. */
    public record Jours(int objectif, int atteints, int foyers) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final CampagneMembreRepository membres;

    public ObjectifJournalierService(NamedParameterJdbcTemplate jdbc, CampagneMembreRepository membres) {
        this.jdbc = jdbc;
        this.membres = membres;
    }

    /** Target journalier de ce compte dans la campagne du contrat (0 sans campagne). */
    @Transactional(readOnly = true)
    public int objectif(Contrat c, UUID compte) {
        Campagne camp = c.getCampagne();
        if (camp == null) {
            return 0;
        }
        return membres.findByCampagne_IdAndAgent_Id(camp.getId(), compte)
                .map(m -> m.objectifEffectif(camp.getObjectifJour()))
                .orElse(camp.getObjectifJour());
    }

    /** Foyers enregistrés par ce compte, jour par jour, du premier au dernier jour inclus. */
    public Map<LocalDate, Integer> foyersParJour(UUID compte, LocalDate du, LocalDate au) {
        Map<LocalDate, Integer> out = new HashMap<>();
        if (au.isBefore(du)) {
            return out;
        }
        MapSqlParameterSource p = new MapSqlParameterSource("id", compte)
                .addValue("du", Timestamp.from(du.atStartOfDay(DashboardService.ZONE).toInstant()))
                .addValue("au", Timestamp.from(au.plusDays(1).atStartOfDay(DashboardService.ZONE).toInstant()));
        jdbc.queryForList("select created_at from households where archived = false and agent_id = :id "
                + "and created_at >= :du and created_at < :au", p)
                .forEach(r -> out.merge(DashboardService.jour(r.get("created_at")), 1, Integer::sum));
        return out;
    }

    /** Jours de la période couverts par le contrat (et sa campagne) où le target est atteint. */
    @Transactional(readOnly = true)
    public Jours jours(Contrat c, UUID compte, LocalDate du, LocalDate au) {
        int objectif = objectif(c, compte);
        Map<LocalDate, Integer> parJour = foyersParJour(compte, du, au);
        Campagne camp = c.getCampagne();
        if (camp != null && camp.getTargetChef() == TargetChef.EQUIPE) {
            List<CampagneMembre> equipe = membres.findByCampagne_Id(camp.getId());
            Optional<CampagneMembre> moi = equipe.stream().filter(m -> m.getAgent().getId().equals(compte)).findFirst();
            if (moi.isPresent() && moi.get().getAgent().getRole() == AgentRole.CHEF_EQUIPE) {
                int somme = objectif;
                for (CampagneMembre m : equipe) {
                    if (CampagneService.estDeLEquipe(m.getAgent(), moi.get().getAgent())) {
                        foyersParJour(m.getAgent().getId(), du, au).forEach((j, n) -> parJour.merge(j, n, Integer::sum));
                        somme += m.objectifEffectif(camp.getObjectifJour());
                    }
                }
                objectif = moi.get().getObjectifJour() != null ? moi.get().getObjectifJour() : somme;
            }
        }
        int atteints = 0, foyers = 0;
        for (Map.Entry<LocalDate, Integer> e : parJour.entrySet()) {
            LocalDate j = e.getKey();
            if (!c.couvre(j) || !dansCampagne(c, j)) {
                continue;
            }
            foyers += e.getValue();
            if (objectif > 0 && e.getValue() >= objectif) {
                atteints++;
            }
        }
        return new Jours(objectif, atteints, foyers);
    }

    static boolean dansCampagne(Contrat x, LocalDate j) {
        Campagne c = x.getCampagne();
        return c == null || (!j.isBefore(c.getDateDebut()) && (c.getDateFin() == null || !j.isAfter(c.getDateFin())));
    }
}
