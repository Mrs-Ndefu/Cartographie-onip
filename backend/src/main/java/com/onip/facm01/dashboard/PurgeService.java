package com.onip.facm01.dashboard;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Suppression définitive (réservée au super admin principal, cf. AccountGuard.isPrincipal) d'un
 * foyer — membres, historique des modifications et photos compris — ou d'une fiche de repérage.
 * Sans retour possible, hors restauration d'une sauvegarde. Chaque suppression est inscrite dans
 * le journal du serveur (qui, quoi).
 */
@Service
public class PurgeService {

    private static final Logger log = LoggerFactory.getLogger(PurgeService.class);

    private final JdbcTemplate jdbc;

    public PurgeService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Efface le foyer et tout ce qui en dépend ; renvoie son code. */
    @Transactional
    public String deleteHousehold(UUID id, String actor) {
        List<String> codes = jdbc.queryForList("SELECT code_menage FROM households WHERE id = ?", String.class, id);
        if (codes.isEmpty()) {
            throw new IllegalArgumentException("Foyer introuvable.");
        }
        // Premier foyer d'une parcelle : le plus ancien des autres foyers de la parcelle devient
        // le premier, et les autres s'y rattachent (cf. Household.parcelleId).
        List<UUID> autres = jdbc.queryForList(
                "SELECT id FROM households WHERE parcelle_id = ? ORDER BY created_at, id", UUID.class, id);
        if (!autres.isEmpty()) {
            UUID nouveau = autres.get(0);
            jdbc.update("UPDATE households SET parcelle_id = NULL WHERE id = ?", nouveau);
            jdbc.update("UPDATE households SET parcelle_id = ? WHERE parcelle_id = ?", nouveau, id);
        }
        // Les photos sont des « gros objets » PostgreSQL : supprimer la ligne ne les efface pas
        // (les tests tournent sur H2, qui les stocke dans la ligne).
        if (postgres()) {
            jdbc.query("SELECT lo_unlink(photo) FROM household_photos WHERE household_id = ?", rs -> { }, id);
        }
        jdbc.update("DELETE FROM household_photos WHERE household_id = ?", id);
        jdbc.update("DELETE FROM household_members WHERE household_id = ?", id);
        jdbc.update("DELETE FROM household_modifications WHERE household_id = ?", id);
        jdbc.update("DELETE FROM households WHERE id = ?", id);
        String code = codes.get(0) == null ? id.toString() : codes.get(0);
        log.warn("Suppression définitive du foyer {} ({}) par {}", code, id, actor);
        return code;
    }

    private Boolean postgres;

    private boolean postgres() {
        if (postgres == null) {
            postgres = Boolean.TRUE.equals(jdbc.execute((java.sql.Connection c) ->
                    c.getMetaData().getDatabaseProductName().toLowerCase(java.util.Locale.ROOT).contains("postgres")));
        }
        return postgres;
    }

    /** Efface la fiche de repérage ; renvoie son nom. */
    @Transactional
    public String deleteSite(UUID id, String actor) {
        List<String> noms = jdbc.queryForList("SELECT COALESCE(NULLIF(TRIM(nom_site), ''), '(sans nom)') FROM sites WHERE id = ?",
                String.class, id);
        if (noms.isEmpty()) {
            throw new IllegalArgumentException("Fiche de repérage introuvable.");
        }
        jdbc.update("DELETE FROM sites WHERE id = ?", id);
        log.warn("Suppression définitive de la fiche de repérage {} ({}) par {}", noms.get(0), id, actor);
        return noms.get(0);
    }
}
