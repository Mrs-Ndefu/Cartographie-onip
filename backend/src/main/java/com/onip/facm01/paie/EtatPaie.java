package com.onip.facm01.paie;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

/**
 * État de paie d'un mois : une ligne par élément payé (salaire de base d'un agent de l'ONIP, ou
 * contrat). Un seul état par mois, pour tout le personnel — chaque contrat n'est donc payé qu'une
 * fois par mois ; la campagne de chaque ligne permet les totaux par campagne.
 */
@Entity
@Table(name = "etats_paie")
public class EtatPaie {

    @Id
    private UUID id;

    /** Premier jour du mois payé. */
    @Column(nullable = false, unique = true)
    private LocalDate mois;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private StatutPaie statut = StatutPaie.BROUILLON;

    @Column(name = "calcule_at")
    private Instant calculeAt;

    @Column(name = "soumis_at")
    private Instant soumisAt;

    @Column(name = "soumis_par", length = 160)
    private String soumisPar;

    @Column(name = "valide_at")
    private Instant valideAt;

    @Column(name = "valide_par", length = 160)
    private String validePar;

    @Column(name = "paye_at")
    private Instant payeAt;

    @Column(name = "paye_par", length = 160)
    private String payePar;

    /** Commentaire obligatoire du DGA Tech à la soumission. */
    @Column(name = "soumis_commentaire", length = 500)
    private String soumisCommentaire;

    /** Commentaire facultatif de la DGA Finances à la validation. */
    @Column(name = "valide_commentaire", length = 500)
    private String valideCommentaire;

    /** Dernier rejet de la DGA Finances (l'état est revenu en brouillon). */
    @Column(name = "rejet_motif", length = 500)
    private String rejetMotif;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by", length = 160)
    private String createdBy;

    protected EtatPaie() {
    }

    public EtatPaie(LocalDate mois, String par) {
        this.id = UUID.randomUUID();
        this.mois = mois.withDayOfMonth(1);
        this.createdAt = Instant.now();
        this.createdBy = par;
    }

    public LocalDate getFinMois() {
        return mois.withDayOfMonth(mois.lengthOfMonth());
    }

    public String getLibelle() {
        String m = mois.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH));
        return Character.toUpperCase(m.charAt(0)) + m.substring(1);
    }

    public UUID getId() { return id; }
    public LocalDate getMois() { return mois; }
    public StatutPaie getStatut() { return statut; }
    public void setStatut(StatutPaie statut) { this.statut = statut; }
    public Instant getCalculeAt() { return calculeAt; }
    public void setCalculeAt(Instant calculeAt) { this.calculeAt = calculeAt; }
    public Instant getSoumisAt() { return soumisAt; }
    public String getSoumisPar() { return soumisPar; }
    public String getSoumisCommentaire() { return soumisCommentaire; }
    public String getValideCommentaire() { return valideCommentaire; }
    public void soumettre(String par, String commentaire) { this.soumisAt = Instant.now(); this.soumisPar = par; this.soumisCommentaire = commentaire; this.statut = StatutPaie.SOUMIS; }
    public Instant getValideAt() { return valideAt; }
    public String getValidePar() { return validePar; }
    public void valider(String par, String commentaire) { this.valideAt = Instant.now(); this.validePar = par; this.valideCommentaire = commentaire; this.statut = StatutPaie.VALIDE; this.rejetMotif = null; }
    public Instant getPayeAt() { return payeAt; }
    public String getPayePar() { return payePar; }
    public void payer(String par) { this.payeAt = Instant.now(); this.payePar = par; this.statut = StatutPaie.PAYE; }
    public String getRejetMotif() { return rejetMotif; }
    public void rejeter(String motif) { this.rejetMotif = motif; this.statut = StatutPaie.BROUILLON; this.soumisAt = null; this.soumisPar = null; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
}
