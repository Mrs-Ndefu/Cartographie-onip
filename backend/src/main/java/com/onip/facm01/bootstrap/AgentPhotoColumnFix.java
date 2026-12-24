package com.onip.facm01.bootstrap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Au démarrage, avant tout autre traitement : sur PostgreSQL, la colonne agents.photo doit être
 * de type bytea (Agent.photo est un byte[] sans @Lob). Certaines bases l'ont en oid (objet large),
 * ce qui fait échouer toute modification d'un compte (« column "photo" is of type oid but
 * expression is of type bytea »), et Hibernate ne sait pas la convertir seul. On la convertit
 * une fois, en gardant les photos, puis on libère les anciens objets larges. Sans effet si la
 * colonne est déjà en bytea (cf. aussi deploy/migrations, même conversion).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AgentPhotoColumnFix implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentPhotoColumnFix.class);

    private final JdbcTemplate jdbc;
    private final DataSource dataSource;

    public AgentPhotoColumnFix(JdbcTemplate jdbc, DataSource dataSource) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) throws Exception {
        try (Connection c = dataSource.getConnection()) {
            if (!c.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres")) {
                return;
            }
        }
        Integer oid = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = current_schema() "
                + "AND table_name = 'agents' AND column_name = 'photo' AND data_type = 'oid'", Integer.class);
        if (oid == null || oid == 0) {
            return;
        }
        jdbc.execute("""
                DO $$
                BEGIN
                  CREATE TEMP TABLE agents_photo_lo ON COMMIT DROP AS SELECT photo AS lo FROM agents WHERE photo IS NOT NULL;
                  ALTER TABLE agents ALTER COLUMN photo TYPE bytea USING CASE WHEN photo IS NULL THEN NULL ELSE lo_get(photo) END;
                  PERFORM lo_unlink(lo) FROM agents_photo_lo;
                END $$""");
        log.info("Colonne agents.photo convertie de oid en bytea (photos de profil conservées)");
    }
}
