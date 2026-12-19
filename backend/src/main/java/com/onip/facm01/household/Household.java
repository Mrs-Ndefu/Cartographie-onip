package com.onip.facm01.household;

import com.onip.facm01.agent.Agent;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "households")
public class Household {

    @Id
    private UUID id;

    // Les clients (app Android, app React) génèrent désormais des codes de 6 caractères, mais la
    // colonne garde 18 pour ne pas tronquer les codes déjà synchronisés avant ce changement.
    @Column(name = "code_menage", length = 18)
    private String codeMenage;

    @Column(name = "nombre_membres_declare")
    private Integer nombreMembresDeclare;

    @Embedded
    private AddressEmbeddable address;

    @Embedded
    private GeoLocationEmbeddable location;

    @Embedded
    private FormMetaEmbeddable meta;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private HouseholdStatus status;

    @OneToMany(mappedBy = "household", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("position ASC")
    private List<HouseholdMember> members = new ArrayList<>();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "agent_id")
    private Agent agent;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "synced_at")
    private Instant syncedAt;

    // Juste un compteur bon marché (0 à 4 photos), toujours chargé avec le reste de la ligne sans
    // coût. Les octets eux-mêmes vivent dans HouseholdPhoto (table à part, une ligne par photo)
    // pour ne jamais alourdir les requêtes de liste/recherche avec des BLOB — ils ne sont chargés
    // que sur demande explicite (endpoint dédié par position).
    // columnDefinition avec DEFAULT : sans ça, la migration auto (ddl-auto=update) d'une colonne
    // NOT NULL sur une table qui a déjà des lignes échoue (rejeté silencieusement par H2 — juste
    // un WARN dans les logs, la colonne n'est alors jamais créée).
    @Column(name = "photo_count", nullable = false, columnDefinition = "integer default 0")
    private int photoCount = 0;

    // Un ménage ne peut jamais être supprimé depuis le tableau de bord (perte de données de
    // recensement irréversible) — seulement archivé. Colonne à part plutôt qu'une valeur
    // supplémentaire dans HouseholdStatus : le statut décrit l'avancement de la saisie côté
    // agent (brouillon/complet/à vérifier) et est synchronisé tel quel par les apps terrain ;
    // l'archivage est une notion purement côté admin, indépendante de ce cycle.
    @Column(name = "archived", nullable = false, columnDefinition = "boolean default false")
    private boolean archived = false;

    @Column(name = "archived_at")
    private Instant archivedAt;

    // Empreinte (SHA-256) du texte d'adresse (quartier/rue/numéro/immeuble) au moment de la
    // dernière vérification de plausibilité (IA si une clé Anthropic est configurée, sinon une
    // heuristique locale — cf. AddressAiCheckService) — null si jamais vérifié. Évite de refaire
    // la vérification, et surtout de re-signaler le ménage en "à vérifier", à chaque
    // resynchronisation d'un texte déjà vérifié (y compris après qu'un ADMIN/SUPERVISEUR l'a
    // validé malgré l'alerte : tant que le texte n'a pas changé, on respecte cette décision).
    @Column(name = "address_checked_signature", length = 64)
    private String addressCheckedSignature;

    // Parcelle partagée par plusieurs foyers (immeuble, plusieurs logements) : identifiant du
    // premier foyer enregistré sur la parcelle, dont celui-ci reprend le GPS et l'adresse. Null
    // pour un premier foyer. Clé de la parcelle : COALESCE(parcelle_id, id). Pas de clé étrangère :
    // les foyers peuvent arriver dans n'importe quel ordre.
    @Column(name = "parcelle_id")
    private UUID parcelleId;

    protected Household() {
    }

    public Household(UUID id) {
        this.id = id;
    }

    public UUID getId() {
        return id;
    }

    public UUID getParcelleId() {
        return parcelleId;
    }

    public void setParcelleId(UUID parcelleId) {
        this.parcelleId = parcelleId;
    }

    /** Identifiant commun à tous les foyers de la même parcelle. */
    public UUID getParcelleKey() {
        return parcelleId != null ? parcelleId : id;
    }

    public String getCodeMenage() {
        return codeMenage;
    }

    public void setCodeMenage(String codeMenage) {
        this.codeMenage = codeMenage;
    }

    public Integer getNombreMembresDeclare() {
        return nombreMembresDeclare;
    }

    public void setNombreMembresDeclare(Integer nombreMembresDeclare) {
        this.nombreMembresDeclare = nombreMembresDeclare;
    }

    public AddressEmbeddable getAddress() {
        return address;
    }

    public void setAddress(AddressEmbeddable address) {
        this.address = address;
    }

    public GeoLocationEmbeddable getLocation() {
        return location;
    }

    public void setLocation(GeoLocationEmbeddable location) {
        this.location = location;
    }

    public FormMetaEmbeddable getMeta() {
        return meta;
    }

    public void setMeta(FormMetaEmbeddable meta) {
        this.meta = meta;
    }

    public HouseholdStatus getStatus() {
        return status;
    }

    public void setStatus(HouseholdStatus status) {
        this.status = status;
    }

    public List<HouseholdMember> getMembers() {
        return members;
    }

    public void replaceMembers(List<HouseholdMember> newMembers) {
        this.members.clear();
        for (HouseholdMember member : newMembers) {
            member.setHousehold(this);
            this.members.add(member);
        }
    }

    public Agent getAgent() {
        return agent;
    }

    public void setAgent(Agent agent) {
        this.agent = agent;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Instant getSyncedAt() {
        return syncedAt;
    }

    public void setSyncedAt(Instant syncedAt) {
        this.syncedAt = syncedAt;
    }

    public int getPhotoCount() {
        return photoCount;
    }

    public void setPhotoCount(int photoCount) {
        this.photoCount = photoCount;
    }

    public boolean isArchived() {
        return archived;
    }

    public void setArchived(boolean archived) {
        this.archived = archived;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public void setArchivedAt(Instant archivedAt) {
        this.archivedAt = archivedAt;
    }

    public String getAddressCheckedSignature() {
        return addressCheckedSignature;
    }

    public void setAddressCheckedSignature(String addressCheckedSignature) {
        this.addressCheckedSignature = addressCheckedSignature;
    }
}
