package com.onip.facm01.agent;

import com.onip.facm01.zone.Zone;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "agents")
public class Agent {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String username;

    // Matricule ONIP (ONIP-00012) attribué automatiquement à la création : identifiant stable de
    // la personne (même si elle change de numéro ou d'e-mail), utilisable aussi pour se connecter.
    @Column(unique = true, length = 20)
    private String matricule;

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

    /**
     * Super admin désigné principal par un autre principal (en plus de celui de la variable
     * PRINCIPAL_SUPER_ADMIN). Sans effet si le rôle n'est pas SUPER_ADMIN.
     */
    @Column(name = "super_admin_principal", nullable = false, columnDefinition = "boolean not null default false")
    private boolean superAdminPrincipal = false;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Lob
    // Auteur du compte (cf. AgentService.createAgent) : identifiant et libellé affiché.
    @Column(name = "created_by_id")
    private UUID createdById;

    @Column(name = "created_by_label", length = 200)
    private String createdByLabel;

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

    // Zones encadrées par un SUPERVISEUR (plusieurs possibles), attribuées par l'ADMIN : il ne voit
    // qu'elles et y répartit son équipe. Sert aussi aux zones d'un CHEF_EQUIPE (plusieurs possibles,
    // attribuées par son superviseur), dont la première est aussi sa zone principale (Agent.zone). Chargées par requêtes séparées (FetchMode.SELECT) pour ne
    // pas joindre deux fois la liste des communes d'une zone (MultipleBagFetchException).
    @ManyToMany(fetch = FetchType.EAGER)
    @Fetch(FetchMode.SELECT)
    @JoinTable(name = "agent_supervised_zones",
            joinColumns = @JoinColumn(name = "agent_id"),
            inverseJoinColumns = @JoinColumn(name = "zone_id"))
    private Set<Zone> supervisedZones = new LinkedHashSet<>();

    // Communes et quartiers de la zone confiés à un CHEF_EQUIPE ou un AGENT (par son superviseur,
    // ou par son chef d'équipe depuis l'app) : vides = toute la zone. L'app ne propose qu'eux.
    @ElementCollection(fetch = FetchType.EAGER)
    @Fetch(FetchMode.SELECT)
    @CollectionTable(name = "agent_communes", joinColumns = @JoinColumn(name = "agent_id"))
    @Column(name = "commune", nullable = false)
    private Set<String> assignedCommunes = new LinkedHashSet<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @Fetch(FetchMode.SELECT)
    @CollectionTable(name = "agent_quartiers", joinColumns = @JoinColumn(name = "agent_id"))
    @Column(name = "quartier", nullable = false)
    private Set<String> assignedQuartiers = new LinkedHashSet<>();

    // Dernier usage de l'app mobile (version, adresse du serveur, date), écrit uniquement par
    // MobileAppTracker : jamais réécrit par l'entité (insertable/updatable = false).
    @Column(name = "app_version_code", insertable = false, updatable = false)
    private Integer appVersionCode;

    @Column(name = "app_version_name", insertable = false, updatable = false)
    private String appVersionName;

    @Column(name = "app_host", insertable = false, updatable = false)
    private String appHost;

    @Column(name = "app_seen_at", insertable = false, updatable = false)
    private Instant appSeenAt;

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

    public String getMatricule() {
        return matricule;
    }

    public void setMatricule(String matricule) {
        this.matricule = matricule;
    }

    // Identifiant de connexion (e-mail ou téléphone, déjà normalisé — cf. AgentService.changeUsername).
    public void setUsername(String username) {
        this.username = username;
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

    public Integer getAppVersionCode() {
        return appVersionCode;
    }

    public String getAppVersionName() {
        return appVersionName;
    }

    public String getAppHost() {
        return appHost;
    }

    public Instant getAppSeenAt() {
        return appSeenAt;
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
        if (role != AgentRole.SUPER_ADMIN) {
            this.superAdminPrincipal = false;
        }
    }

    public boolean isSuperAdminPrincipal() {
        return superAdminPrincipal;
    }

    public void setSuperAdminPrincipal(boolean superAdminPrincipal) {
        this.superAdminPrincipal = superAdminPrincipal && role == AgentRole.SUPER_ADMIN;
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

    public UUID getCreatedById() {
        return createdById;
    }

    /** « NOM (Profil) » de l'auteur du compte, figé à la création ; null pour les anciens comptes. */
    public String getCreatedByLabel() {
        return createdByLabel;
    }

    public void setCreatedBy(UUID id, String label) {
        this.createdById = id;
        this.createdByLabel = label;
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

    // Changer de zone efface les communes/quartiers confiés : ils appartenaient à l'ancienne zone.
    public void setZone(Zone zone) {
        boolean changed = zone == null ? this.zone != null
                : this.zone == null || !this.zone.getId().equals(zone.getId());
        this.zone = zone;
        if (changed) {
            assignedCommunes.clear();
            assignedQuartiers.clear();
        }
    }

    /** Zones où travaille ce compte : toutes celles d'un chef d'équipe, sinon sa zone unique. */
    public List<Zone> getWorkZones() {
        if (role == AgentRole.CHEF_EQUIPE && !supervisedZones.isEmpty()) {
            return getSupervisedZones();
        }
        return zone == null ? List.of() : List.of(zone);
    }

    public boolean worksInZone(UUID zoneId) {
        return zoneId != null && getWorkZones().stream().anyMatch(z -> z.getId().equals(zoneId));
    }

    // Zone principale sans effacer les communes / quartiers confiés (zones d'un chef d'équipe).
    public void setPrimaryZone(Zone zone) {
        this.zone = zone;
    }

    public List<Zone> getSupervisedZones() {
        return supervisedZones.stream()
                .sorted(Comparator.comparing(z -> z.getCode() == null ? "~" : z.getCode()))
                .toList();
    }

    public void setSupervisedZones(Collection<Zone> zones) {
        supervisedZones.clear();
        supervisedZones.addAll(zones);
    }

    public boolean supervisesZone(UUID zoneId) {
        return zoneId != null && supervisedZones.stream().anyMatch(z -> z.getId().equals(zoneId));
    }

    public List<String> getAssignedCommunes() {
        return assignedCommunes.stream().sorted().toList();
    }

    public List<String> getAssignedQuartiers() {
        return assignedQuartiers.stream().sorted().toList();
    }

    public void setAssignedTerritory(Collection<String> communes, Collection<String> quartiers) {
        assignedCommunes.clear();
        assignedQuartiers.clear();
        communes.forEach(c -> assignedCommunes.add(c.trim().toUpperCase(Locale.ROOT)));
        quartiers.forEach(q -> assignedQuartiers.add(q.trim().toUpperCase(Locale.ROOT)));
    }

    // Communes / quartiers où il travaille : ceux qui lui sont confiés, sinon toute sa zone.
    // (Chef d'équipe à plusieurs zones : celles de toutes ses zones.)
    public List<String> getEffectiveCommunes() {
        if (zone == null) {
            return List.of();
        }
        return assignedCommunes.isEmpty()
                ? getWorkZones().stream().flatMap(z -> z.getCommunes().stream()).distinct().toList()
                : getAssignedCommunes();
    }

    public List<String> getEffectiveQuartiers() {
        if (zone == null) {
            return List.of();
        }
        return assignedQuartiers.isEmpty()
                ? getWorkZones().stream().flatMap(z -> z.getQuartiers().stream()).distinct().sorted().toList()
                : getAssignedQuartiers();
    }

    // Agent ou chef d'équipe sans zone d'affectation : il ne peut rien enregistrer (ménages,
    // fiches de repérage) tant qu'un ADMIN/superviseur ne lui a pas attribué une zone.
    public static final String NO_ZONE_MESSAGE =
            "Vous n'êtes affecté à aucune zone : l'enregistrement est bloqué. Contactez votre superviseur.";

    public static final String BLOCKED_MESSAGE =
            "Votre compte est bloqué : l'envoi est refusé. Contactez votre chef d'équipe.";

    // Raison de refuser les fiches envoyées par ce compte (bloqué, ou sans zone), ou null.
    public String syncRefusal() {
        if (!active) {
            return BLOCKED_MESSAGE;
        }
        return isFieldAgentWithoutZone() ? NO_ZONE_MESSAGE : null;
    }

    public boolean isFieldAgentWithoutZone() {
        return (role == AgentRole.AGENT || role == AgentRole.CHEF_EQUIPE) && zone == null;
    }

    public Agent getSuperviseur() {
        return superviseur;
    }

    /** Nom affiché dans la colonne « Agent » des tableaux : le nom complet, sinon l'identifiant. */
    public String displayName() {
        return fullName == null || fullName.isBlank() ? username : fullName;
    }

    /** E-mail affiché sous le nom ; null si l'identifiant n'en est pas un, ou sert déjà de nom. */
    public String displayEmail() {
        return username != null && username.contains("@") && !username.equals(displayName()) ? username : null;
    }

    public void setSuperviseur(Agent superviseur) {
        this.superviseur = superviseur;
    }
}
