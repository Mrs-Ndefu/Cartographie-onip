package com.onip.facm01.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Notification adressée à un compte (ex. état de paie soumis à la validation) : affichée dans la
 * cloche du tableau de bord jusqu'à ce qu'elle soit lue.
 */
@Entity
@Table(name = "notifications", indexes = @Index(name = "idx_notifications_destinataire", columnList = "destinataire_id, lu_le"))
public class Notification {

    @Id
    private UUID id;

    @Column(name = "destinataire_id", nullable = false)
    private UUID destinataireId;

    @Column(nullable = false, length = 200)
    private String titre;

    @Column(length = 500)
    private String message;

    /** Page à ouvrir (adresse interne du tableau de bord). */
    @Column(length = 300)
    private String lien;

    @Column(name = "cree_le", nullable = false)
    private Instant creeLe;

    @Column(name = "lu_le")
    private Instant luLe;

    protected Notification() {
    }

    public Notification(UUID destinataireId, String titre, String message, String lien) {
        this.id = UUID.randomUUID();
        this.destinataireId = destinataireId;
        this.titre = titre;
        this.message = message;
        this.lien = lien;
        this.creeLe = Instant.now();
    }

    public void marquerLue() {
        if (luLe == null) {
            luLe = Instant.now();
        }
    }

    public UUID getId() { return id; }
    public UUID getDestinataireId() { return destinataireId; }
    public String getTitre() { return titre; }
    public String getMessage() { return message; }
    public String getLien() { return lien; }
    public Instant getCreeLe() { return creeLe; }
    public Instant getLuLe() { return luLe; }
    public boolean isLue() { return luLe != null; }
}
