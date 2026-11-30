package com.onip.facm01.agent;

import com.onip.facm01.zone.Zone;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "agents")
public class Agent {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    // Dernier mot de passe généré automatiquement pour ce compte, en clair — choix délibéré
    // (déjà le cas pour les mots de passe de démarrage, cf. DataSeeder) pour qu'un ADMIN puisse
    // le retrouver depuis "Gérer" (cf. agents.html) sans avoir à le redonner lui-même ni à le
    // réinitialiser. Remis à jour à chaque (re)génération automatique (création, réinitialisation
    // par un ADMIN) ; remis à null si la personne change elle-même son mot de passe (cf.
    // AgentService.changeOwnPassword) — on ne le connaît alors plus, inutile d'afficher une
    // valeur devenue fausse.
    @Column(name = "generated_password")
    private String generatedPassword;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AgentRole role;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Lob
    @Column(name = "photo")
    private byte[] photo;

    @Column(name = "photo_content_type")
    private String photoContentType;

    // Zone d'affectation (pertinente pour le rôle AGENT) — définie par l'ADMIN, attribuée par un
    // SUPERVISEUR/ADMIN depuis la gestion des agents. Chargée d'office : une seule petite ligne.
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "zone_id")
    private Zone zone;

    // Superviseur responsable (pour un compte AGENT) — affecté par l'ADMIN. Le superviseur ne
    // voit et ne gère que les agents qui lui sont affectés.
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "superviseur_id")
    private Agent superviseur;

    protected Agent() {
    }

    public Agent(UUID id, String username, String passwordHash, String fullName, AgentRole role) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
        this.fullName = fullName;
        this.role = role;
        this.active = true;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getGeneratedPassword() {
        return generatedPassword;
    }

    public void setGeneratedPassword(String generatedPassword) {
        this.generatedPassword = generatedPassword;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public AgentRole getRole() {
        return role;
    }

    public void setRole(AgentRole role) {
        this.role = role;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public byte[] getPhoto() {
        return photo;
    }

    public String getPhotoContentType() {
        return photoContentType;
    }

    public void setPhoto(byte[] photo, String photoContentType) {
        this.photo = photo;
        this.photoContentType = photoContentType;
    }

    public Zone getZone() {
        return zone;
    }

    public void setZone(Zone zone) {
        this.zone = zone;
    }

    // Agent ou chef d'équipe sans zone d'affectation : il ne peut rien enregistrer (ménages,
    // fiches de repérage) tant qu'un ADMIN/superviseur ne lui a pas attribué une zone.
    public static final String NO_ZONE_MESSAGE =
            "Vous n'êtes affecté à aucune zone : l'enregistrement est bloqué. Contactez votre superviseur.";

    public boolean isFieldAgentWithoutZone() {
        return (role == AgentRole.AGENT || role == AgentRole.CHEF_EQUIPE) && zone == null;
    }

    public Agent getSuperviseur() {
        return superviseur;
    }

    public void setSuperviseur(Agent superviseur) {
        this.superviseur = superviseur;
    }
}
