package com.onip.facm01.campagne;

import com.onip.facm01.zone.Zone;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Campagne d'adressage : une opération sur un territoire (zones), pendant une période, avec une
 * équipe (CampagneMembre). Les foyers et les présences d'une campagne sont ceux de ses membres
 * pendant sa période — un agent n'est membre que d'une campagne non clôturée à la fois, donc
 * chaque foyer appartient à une seule campagne. Les campagnes, elles, peuvent se dérouler en même temps.
 */
@Entity
@Table(name = "campagnes")
public class Campagne {

    @Id
    private UUID id;

    @Column(nullable = false, length = 120)
    private String nom;

    @Column(length = 2000)
    private String description;

    @Column(name = "date_debut", nullable = false)
    private LocalDate dateDebut;

    /** Fin prévue (facultative tant que la campagne est en préparation). */
    @Column(name = "date_fin")
    private LocalDate dateFin;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CampagneStatut statut = CampagneStatut.PREPARATION;

    /** Budget prévu, en francs congolais. */
    @Column(precision = 18, scale = 2)
    private BigDecimal budget;

    /** Objectif journalier par défaut d'un agent (foyers par jour), repris par chaque membre sans objectif propre. */
    @Column(name = "objectif_jour", nullable = false)
    private int objectifJour = 30;

    /** Objectif total de foyers saisi pour la campagne ; null = calculé à partir des objectifs de l'équipe. */
    @Column(name = "objectif_total")
    private Integer objectifTotal;

    // Target d'un chef d'équipe : ses propres foyers (défaut, aussi pour une base sans la colonne)
    // ou ceux de toute son équipe.
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(name = "target_chef", length = 10)
    private TargetChef targetChef;

    /** Nombre estimatif de ménages à couvrir (prévision de l'ONIP). */
    @Column(name = "menages_estimes")
    private Integer menagesEstimes;

    /** Estimation communiquée par une autre structure (INS…), pour comparaison. */
    @Column(name = "estimation_externe")
    private Integer estimationExterne;

    @Column(name = "source_estimation", length = 120)
    private String sourceEstimation;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "campagne_zones", joinColumns = @JoinColumn(name = "campagne_id"),
            inverseJoinColumns = @JoinColumn(name = "zone_id"))
    private Set<Zone> zones = new LinkedHashSet<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by")
    private String createdBy;

    @Column(name = "cloturee_at")
    private Instant clotureeAt;

    @Column(name = "cloturee_par")
    private String clotureePar;

    protected Campagne() {
    }

    public Campagne(UUID id, String nom, LocalDate dateDebut, String createdBy) {
        this.id = id;
        this.nom = nom;
        this.dateDebut = dateDebut;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
    }

    /** Dernier jour pris en compte dans les chiffres : la fin prévue, ou aujourd'hui si elle n'est pas passée. */
    public LocalDate finEffective(LocalDate today) {
        LocalDate end = dateFin == null || dateFin.isAfter(today) ? today : dateFin;
        return end.isBefore(dateDebut) ? dateDebut : end;
    }

    public boolean isOuverte() {
        return statut != CampagneStatut.CLOTUREE;
    }

    public UUID getId() { return id; }
    public String getNom() { return nom; }
    public void setNom(String nom) { this.nom = nom; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public LocalDate getDateDebut() { return dateDebut; }
    public void setDateDebut(LocalDate dateDebut) { this.dateDebut = dateDebut; }
    public LocalDate getDateFin() { return dateFin; }
    public void setDateFin(LocalDate dateFin) { this.dateFin = dateFin; }
    public CampagneStatut getStatut() { return statut; }
    public void setStatut(CampagneStatut statut) { this.statut = statut; }
    public BigDecimal getBudget() { return budget; }
    public void setBudget(BigDecimal budget) { this.budget = budget; }
    public Integer getMenagesEstimes() { return menagesEstimes; }
    public void setMenagesEstimes(Integer menagesEstimes) { this.menagesEstimes = menagesEstimes; }
    public Integer getEstimationExterne() { return estimationExterne; }
    public void setEstimationExterne(Integer estimationExterne) { this.estimationExterne = estimationExterne; }
    public String getSourceEstimation() { return sourceEstimation; }
    public void setSourceEstimation(String sourceEstimation) { this.sourceEstimation = sourceEstimation; }
    public int getObjectifJour() { return objectifJour; }
    public void setObjectifJour(int objectifJour) { this.objectifJour = objectifJour; }
    public Integer getObjectifTotal() { return objectifTotal; }
    public void setObjectifTotal(Integer objectifTotal) { this.objectifTotal = objectifTotal; }
    public TargetChef getTargetChef() { return targetChef == null ? TargetChef.PROPRES : targetChef; }
    public void setTargetChef(TargetChef targetChef) { this.targetChef = targetChef; }
    public Set<Zone> getZones() { return zones; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getClotureeAt() { return clotureeAt; }
    public String getClotureePar() { return clotureePar; }

    public void cloturer(String par) {
        this.statut = CampagneStatut.CLOTUREE;
        this.clotureeAt = Instant.now();
        this.clotureePar = par;
    }
}
