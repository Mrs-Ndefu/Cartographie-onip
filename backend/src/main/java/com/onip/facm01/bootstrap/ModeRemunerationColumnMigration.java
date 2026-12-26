package com.onip.facm01.bootstrap;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

// Comme pour les rôles (RoleColumnMigration) : sur PostgreSQL, Hibernate a créé les colonnes
// mode_remuneration avec une contrainte CHECK figée sur les modes de l'époque (JOURNALIER,
// RENDEMENT, FORFAIT) ; ddl-auto=update ne la met jamais à jour et un contrat ou une grille « selon
// le target » (OBJECTIF) serait refusé. On retire ces contraintes au démarrage.
@Component
@Order(0)
public class ModeRemunerationColumnMigration implements CommandLineRunner {

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    public ModeRemunerationColumnMigration(DataSource dataSource, JdbcTemplate jdbcTemplate) {
        this.dataSource = dataSource;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) throws SQLException {
        String product;
        try (Connection connection = dataSource.getConnection()) {
            product = connection.getMetaData().getDatabaseProductName();
        }
        if ("PostgreSQL".equalsIgnoreCase(product)) {
            jdbcTemplate.execute("ALTER TABLE contrats DROP CONSTRAINT IF EXISTS contrats_mode_remuneration_check");
            jdbcTemplate.execute("ALTER TABLE baremes_campagne DROP CONSTRAINT IF EXISTS baremes_campagne_mode_remuneration_check");
        }
    }
}
