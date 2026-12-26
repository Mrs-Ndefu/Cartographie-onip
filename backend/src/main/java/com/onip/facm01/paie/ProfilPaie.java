package com.onip.facm01.paie;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Données de paie d'une personne (même identifiant que son dossier) : salaire de base mensuel des
 * agents de l'ONIP, et moyen de paiement (Mobile Money, banque ou espèces). Tenu à part du dossier
 * pour ne charger ces informations que là où la paie en a besoin.
 */
@Entity
@Table(name = "dossier_paie")
public class ProfilPaie {

    /** Moyens de paiement acceptés : virement bancaire ou Mobile Money. */
    public static final java.util.List<String> MODES = java.util.List.of("Banque", "Mobile Money");
    /** Opérateurs Mobile Money acceptés. */
    public static final java.util.List<String> OPERATEURS_MOBILE = java.util.List.of("M-Pesa", "Orange Money", "Afrimoney", "Airtel Money");

    @Id
    @Column(name = "dossier_id")
    private UUID dossierId;

    /** Salaire de base mensuel (agents de l'ONIP). */
    @Column(name = "salaire_base", precision = 14, scale = 2)
    private BigDecimal salaireBase;

    @Column(name = "devise_salaire", length = 3)
    private String deviseSalaire;

    @Column(name = "mode_paiement", length = 20)
    private String modePaiement;

    /** Opérateur Mobile Money (M-Pesa, Orange Money, Afrimoney, Airtel Money) ou nom de la banque. */
    @Column(length = 60)
    private String operateur;

    /** Numéro de téléphone Mobile Money ou numéro de compte. */
    @Column(name = "numero_paiement", length = 40)
    private String numeroPaiement;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "updated_by", length = 160)
    private String updatedBy;

    protected ProfilPaie() {
    }

    public ProfilPaie(UUID dossierId) {
        this.dossierId = dossierId;
    }

    public String getPaiementLisible() {
        if (modePaiement == null) {
            return null;
        }
        return modePaiement + (operateur != null ? " · " + operateur : "") + (numeroPaiement != null ? " · " + numeroPaiement : "");
    }

    public String getSalaireLisible() {
        return salaireBase == null ? null : PaieService.montant(salaireBase) + " " + deviseSalaire + " par mois";
    }

    public UUID getDossierId() { return dossierId; }
    public BigDecimal getSalaireBase() { return salaireBase; }
    public void setSalaireBase(BigDecimal salaireBase) { this.salaireBase = salaireBase; }
    public String getDeviseSalaire() { return deviseSalaire; }
    public void setDeviseSalaire(String deviseSalaire) { this.deviseSalaire = deviseSalaire; }
    public String getModePaiement() { return modePaiement; }
    public void setModePaiement(String modePaiement) { this.modePaiement = modePaiement; }
    public String getOperateur() { return operateur; }
    public void setOperateur(String operateur) { this.operateur = operateur; }
    public String getNumeroPaiement() { return numeroPaiement; }
    public void setNumeroPaiement(String numeroPaiement) { this.numeroPaiement = numeroPaiement; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getUpdatedBy() { return updatedBy; }

    public void touch(String par) {
        this.updatedAt = Instant.now();
        this.updatedBy = par;
    }
}
