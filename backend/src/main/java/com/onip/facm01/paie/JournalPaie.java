package com.onip.facm01.paie;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Traçabilité de la paie : calculs, ajustements, soumission, validation, rejet, paiement, retenues. */
@Entity
@Table(name = "paie_journal")
public class JournalPaie {

    @Id
    private UUID id;

    /** État concerné ; null pour un changement des retenues. */
    @Column(name = "etat_id")
    private UUID etatId;

    @Column(nullable = false)
    private Instant at;

    @Column(length = 160)
    private String par;

    @Column(nullable = false, length = 500)
    private String action;

    protected JournalPaie() {
    }

    public JournalPaie(UUID etatId, String par, String action) {
        this.id = UUID.randomUUID();
        this.etatId = etatId;
        this.at = Instant.now();
        this.par = par;
        this.action = action.length() > 500 ? action.substring(0, 497) + "..." : action;
    }

    public UUID getId() { return id; }
    public UUID getEtatId() { return etatId; }
    public Instant getAt() { return at; }
    public String getPar() { return par; }
    public String getAction() { return action; }
}
