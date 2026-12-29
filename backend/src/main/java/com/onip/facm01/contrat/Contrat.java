package com.onip.facm01.contrat;

import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.personnel.Dossier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Contrat (ou ordre de mission) d'une personne du personnel : période, affectation (campagne,
 * fonction, lieu) et rémunération selon l'un des trois modèles (par jour de présence, au
 * rendement, forfait mensuel). Une personne n'a qu'un contrat à la fois : les périodes de ses
 * contrats non résiliés ne se chevauchent pas (cf. ContratService). Un contrat résilié s'arrête
 * à sa date de résiliation.
 */
@Entity
@Table(name = "contrats")
public class Contrat {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 20)
    private String numero;

    @ManyToOne(optional = false)
    @JoinColumn(name = "dossier_id", nullable = false)
    private Dossier dossier;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TypeContrat type;

    @ManyToOne
    @JoinColumn(name = "campagne_id")
    private Campagne campagne;

    @Column(nullable = false, length = 120)
    private String fonction;

    /** Lieu d'affectation en clair (commune, quartier, zone) — la zone précise reste celle du compte. */
    @Column(name = "lieu_affectation", length = 200)
    private String lieuAffectation;

    @Column(name = "date_debut", nullable = false)
    private LocalDate dateDebut;

    @Column(name = "date_fin", nullable = false)
    private LocalDate dateFin;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode_remuneration", length = 12)
    private ModeRemuneration modeRemuneration;

    /** Montant selon le mode : par jour, par foyer, ou par mois. */
    @Column(precision = 14, scale = 2)
    private BigDecimal montant;

    @Column(length = 3)
    private String devise;

    /** Grade de l'agent ONIP (ordre de mission) : DG, DGA, Directeur… ou saisi. Null pour un recruté. */
    @Column(length = 80)
    private String grade;

    @Column(length = 2000)
    private String conditions;

    // Par jour de présence : décomposition du montant reprise de la grille (transport + prime), et
    // extra journalier propre à l'agent (0 par défaut, fixé selon son rendement par le RH ou la DGA
    // Finances). Montant payé par jour = montant + extra.
    // Au mois : le montant est le salaire ; transport et prime mensuels (de la grille) et extra
    // mensuel de l'agent s'y ajoutent.
    @Column(precision = 14, scale = 2)
    private BigDecimal transport;

    @Column(precision = 14, scale = 2)
    private BigDecimal prime;

    @Column(nullable = false, precision = 14, scale = 2, columnDefinition = "numeric(14,2) default 0 not null")
    private BigDecimal extra = BigDecimal.ZERO;

    @Column(name = "extra_maj_le")
    private Instant extraMajLe;

    @Column(name = "extra_maj_par", length = 160)
    private String extraMajPar;

    public BigDecimal getTransport() { return transport; }
    public void setTransport(BigDecimal transport) { this.transport = transport; }
    public BigDecimal getPrime() { return prime; }
    public void setPrime(BigDecimal prime) { this.prime = prime; }
    public BigDecimal getExtra() { return extra == null ? BigDecimal.ZERO : extra; }
    public Instant getExtraMajLe() { return extraMajLe; }
    public String getExtraMajPar() { return extraMajPar; }

    public void fixerExtra(BigDecimal extra, String par) {
        this.extra = extra;
        this.extraMajLe = Instant.now();
        this.extraMajPar = par;
        touch(par);
    }

    /** Au mois : salaire + transport + prime + extra ; null sans montant. */
    public BigDecimal getTotalMensuel() {
        if (montant == null) {
            return null;
        }
        return montant.add(transport == null ? BigDecimal.ZERO : transport).add(prime == null ? BigDecimal.ZERO : prime).add(getExtra());
    }

    /** Extra propre à l'agent possible : contrats payés par jour de présence ou au mois. */
    public boolean isAvecExtra() {
        return montant != null && (modeRemuneration == ModeRemuneration.JOURNALIER || modeRemuneration == ModeRemuneration.FORFAIT);
    }

    /** Par jour de présence : montant + extra ; sinon le montant. */
    public BigDecimal getTauxJournalier() {
        if (montant == null) {
            return null;
        }
        return modeRemuneration == ModeRemuneration.JOURNALIER ? montant.add(getExtra()) : montant;
    }

    /** Motif quand le montant s'écarte de la grille de rémunération de la campagne (null sinon). */
    @Column(length = 500)
    private String derogation;

    public String getDerogation() { return derogation; }
    public void setDerogation(String derogation) { this.derogation = derogation; }

    @Column(name = "resilie_le")
    private LocalDate resilieLe;

    @Column(name = "motif_resiliation", length = 300)
    private String motifResiliation;

    /** Contrat renouvelé : celui qu'il prolonge. */
    @Column(name = "renouvelle_id")
    private UUID renouvelleId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by", length = 160)
    private String createdBy;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "updated_by", length = 160)
    private String updatedBy;

    protected Contrat() {
    }

    public Contrat(UUID id, String numero, Dossier dossier, String createdBy) {
        this.id = id;
        this.numero = numero;
        this.dossier = dossier;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
    }

    /** Dernier jour réellement couvert : la résiliation l'avance. */
    public LocalDate getFinEffective() {
        return resilieLe != null && resilieLe.isBefore(dateFin) ? resilieLe : dateFin;
    }

    public StatutContrat statut(LocalDate today) {
        if (resilieLe != null) {
            return StatutContrat.RESILIE;
        }
        if (today.isBefore(dateDebut)) {
            return StatutContrat.A_VENIR;
        }
        return today.isAfter(dateFin) ? StatutContrat.TERMINE : StatutContrat.EN_COURS;
    }

    public boolean couvre(LocalDate jour) {
        return !jour.isBefore(dateDebut) && !jour.isAfter(getFinEffective());
    }

    public long dureeJours() {
        return java.time.temporal.ChronoUnit.DAYS.between(dateDebut, dateFin) + 1;
    }

    /** « 15 000 CDF par jour de présence » ; null sans rémunération. */
    public String getRemuneration() {
        if (modeRemuneration == null || montant == null) {
            return null;
        }
        java.text.NumberFormat nf = java.text.NumberFormat.getNumberInstance(java.util.Locale.FRANCE);
        nf.setMaximumFractionDigits(2);
        return nf.format(montant).replace('\u202f', ' ').replace('\u00a0', ' ') + " " + devise + " " + modeRemuneration.unite();
    }

    public void touch(String par) {
        this.updatedAt = Instant.now();
        this.updatedBy = par;
    }

    public UUID getId() { return id; }
    public String getNumero() { return numero; }
    public Dossier getDossier() { return dossier; }
    public TypeContrat getType() { return type; }
    public void setType(TypeContrat type) { this.type = type; }
    public Campagne getCampagne() { return campagne; }
    public void setCampagne(Campagne campagne) { this.campagne = campagne; }
    public String getFonction() { return fonction; }
    public void setFonction(String fonction) { this.fonction = fonction; }
    public String getLieuAffectation() { return lieuAffectation; }
    public void setLieuAffectation(String lieuAffectation) { this.lieuAffectation = lieuAffectation; }
    public LocalDate getDateDebut() { return dateDebut; }
    public void setDateDebut(LocalDate dateDebut) { this.dateDebut = dateDebut; }
    public LocalDate getDateFin() { return dateFin; }
    public void setDateFin(LocalDate dateFin) { this.dateFin = dateFin; }
    public ModeRemuneration getModeRemuneration() { return modeRemuneration; }
    public void setModeRemuneration(ModeRemuneration modeRemuneration) { this.modeRemuneration = modeRemuneration; }
    public BigDecimal getMontant() { return montant; }
    public void setMontant(BigDecimal montant) { this.montant = montant; }
    public String getDevise() { return devise; }
    public void setDevise(String devise) { this.devise = devise; }
    public String getGrade() { return grade; }
    public void setGrade(String grade) { this.grade = grade; }
    public String getConditions() { return conditions; }
    public void setConditions(String conditions) { this.conditions = conditions; }
    public LocalDate getResilieLe() { return resilieLe; }
    public void setResilieLe(LocalDate resilieLe) { this.resilieLe = resilieLe; }
    public String getMotifResiliation() { return motifResiliation; }
    public void setMotifResiliation(String motifResiliation) { this.motifResiliation = motifResiliation; }
    public UUID getRenouvelleId() { return renouvelleId; }
    public void setRenouvelleId(UUID renouvelleId) { this.renouvelleId = renouvelleId; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
}
