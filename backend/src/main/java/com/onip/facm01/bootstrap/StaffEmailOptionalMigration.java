package com.onip.facm01.bootstrap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

// Au démarrage : l'e-mail du personnel importé devient facultatif (personnes sans e-mail, qui se
// connectent avec leur matricule). ddl-auto=update ne retire pas un NOT NULL existant. Sans effet
// ensuite. « ALTER COLUMN ... DROP NOT NULL » est accepté par PostgreSQL et H2.
@Component
public class StaffEmailOptionalMigration implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(StaffEmailOptionalMigration.class);

    private final JdbcTemplate jdbc;

    public StaffEmailOptionalMigration(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        try {
            String nullable = jdbc.query(
                    "SELECT is_nullable FROM information_schema.columns "
                            + "WHERE LOWER(table_name) = 'staff_members' AND LOWER(column_name) = 'email'",
                    rs -> rs.next() ? rs.getString(1) : null);
            if ("NO".equalsIgnoreCase(nullable)) {
                jdbc.execute("ALTER TABLE staff_members ALTER COLUMN email DROP NOT NULL");
                log.info("Colonne staff_members.email rendue facultative (personnel sans e-mail)");
            }
        } catch (RuntimeException e) {
            log.warn("Impossible de rendre staff_members.email facultative : {}", e.getMessage());
        }
    }
}
