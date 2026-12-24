package com.onip.facm01.personnel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Traçabilité : qui a fait quoi sur un dossier, et quand (création, modification, import, pièces, liaison au compte). */
@Entity
@Table(name = "dossier_journal")
public class JournalDossier {

    @Id
    private UUID id;

    @Column(name = "dossier_id", nullable = false)
    private UUID dossierId;

    @Column(nullable = false)
    private Instant at;

    @Column(length = 160)
    private String par;

    @Column(nullable = false, length = 500)
    private String action;

    protected JournalDossier() {
    }

    public JournalDossier(UUID dossierId, String par, String action) {
        this.id = UUID.randomUUID();
        this.dossierId = dossierId;
        this.at = Instant.now();
        this.par = par;
        this.action = action.length() > 500 ? action.substring(0, 497) + "..." : action;
    }

    public UUID getId() { return id; }
    public UUID getDossierId() { return dossierId; }
    public Instant getAt() { return at; }
    public String getPar() { return par; }
    public String getAction() { return action; }
}
