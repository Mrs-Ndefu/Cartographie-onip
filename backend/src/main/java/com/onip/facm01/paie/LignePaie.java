package com.onip.facm01.paie;

import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.contrat.Contrat;
import com.onip.facm01.personnel.Dossier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * Ligne d'un état de paie. Base calculée (quantité × taux : jours de présence, foyers enregistrés,
 * prorata d'un forfait ou d'un salaire), primes et retenues saisies par les RH (avec leur motif),
 * retenues configurées (cf. Retenue), net à payer. Le moyen de paiement est recopié au calcul.
 */
@Entity
@Table(name = "lignes_paie")
public class LignePaie {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "etat_id", nullable = false)
    private EtatPaie etat;

    @ManyToOne(optional = false)
    @JoinColumn(name = "dossier_id", nullable = false)
    private Dossier dossier;

    /** Contrat payé ; null pour le salaire de base d'un agent de l'ONIP. */
    @ManyToOne
    @JoinColumn(name = "contrat_id")
    private Contrat contrat;

    @ManyToOne
    @JoinColumn(name = "campagne_id")
    private Campagne campagne;

    @Column(nullable = false, length = 200)
    private String libelle;

    /** Détail du calcul : « 18 jours de présence × 10 000 ». */
    @Column(name = "detail_calcul", length = 300)
    private String detailCalcul;

    @Column(precision = 12, scale = 4)
    private BigDecimal quantite;

    @Column(precision = 14, scale = 2)
    private BigDecimal taux;

    @Column(name = "montant_base", nullable = false, precision = 14, scale = 2)
    private BigDecimal montantBase = BigDecimal.ZERO;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal primes = BigDecimal.ZERO;

    @Column(name = "retenues_manuelles", nullable = false, precision = 14, scale = 2)
    private BigDecimal retenuesManuelles = BigDecimal.ZERO;

    @Column(name = "motif_ajustement", length = 300)
    private String motifAjustement;

    @Column(name = "retenues_legales", nullable = false, precision = 14, scale = 2)
    private BigDecimal retenuesLegales = BigDecimal.ZERO;

    @Column(name = "detail_retenues", length = 500)
    private String detailRetenues;

    @Column(nullable = false, length = 3)
    private String devise;

    @Column(length = 200)
    private String paiement;

    /** Point à vérifier signalé par le calcul (ex. pas de compte : présences inconnues). */
    @Column(length = 300)
    private String alerte;

    protected LignePaie() {
    }

    public LignePaie(EtatPaie etat, Dossier dossier, Contrat contrat, Campagne campagne, String libelle, String devise) {
        this.id = UUID.randomUUID();
        this.etat = etat;
        this.dossier = dossier;
        this.contrat = contrat;
        this.campagne = campagne;
        this.libelle = libelle;
        this.devise = devise;
    }

    /** Clé qui retrouve la même ligne d'un calcul à l'autre (pour garder primes et retenues saisies). */
    public String cle() {
        return dossier.getId() + "|" + (contrat != null ? contrat.getId().toString()
                : campagne != null ? "campagne:" + campagne.getId() : "base");
    }

    public BigDecimal getBrut() {
        return montantBase.add(primes);
    }

    public BigDecimal getNet() {
        return getBrut().subtract(retenuesLegales).subtract(retenuesManuelles).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal getRetenuesTotales() {
        return retenuesLegales.add(retenuesManuelles);
    }

    // Montants mis en forme pour les pages (« 12 500 CDF »).
    public String getMontantBaseLisible() { return PaieService.montant(montantBase) + " " + devise; }
    public String getPrimesLisible() { return PaieService.montant(primes) + " " + devise; }
    public String getBrutLisible() { return PaieService.montant(getBrut()) + " " + devise; }
    public String getRetenuesLisible() { return PaieService.montant(getRetenuesTotales()) + " " + devise; }
    public String getNetLisible() { return PaieService.montant(getNet()) + " " + devise; }

    public UUID getId() { return id; }
    public EtatPaie getEtat() { return etat; }
    public Dossier getDossier() { return dossier; }
    public Contrat getContrat() { return contrat; }
    public Campagne getCampagne() { return campagne; }
    public String getLibelle() { return libelle; }
    public String getDetailCalcul() { return detailCalcul; }
    public void setDetailCalcul(String detailCalcul) { this.detailCalcul = detailCalcul; }
    public BigDecimal getQuantite() { return quantite; }
    public void setQuantite(BigDecimal quantite) { this.quantite = quantite; }
    public BigDecimal getTaux() { return taux; }
    public void setTaux(BigDecimal taux) { this.taux = taux; }
    public BigDecimal getMontantBase() { return montantBase; }
    public void setMontantBase(BigDecimal montantBase) { this.montantBase = montantBase; }
    public BigDecimal getPrimes() { return primes; }
    public void setPrimes(BigDecimal primes) { this.primes = primes; }
    public BigDecimal getRetenuesManuelles() { return retenuesManuelles; }
    public void setRetenuesManuelles(BigDecimal retenuesManuelles) { this.retenuesManuelles = retenuesManuelles; }
    public String getMotifAjustement() { return motifAjustement; }
    public void setMotifAjustement(String motifAjustement) { this.motifAjustement = motifAjustement; }
    public BigDecimal getRetenuesLegales() { return retenuesLegales; }
    public void setRetenuesLegales(BigDecimal retenuesLegales) { this.retenuesLegales = retenuesLegales; }
    public String getDetailRetenues() { return detailRetenues; }
    public void setDetailRetenues(String detailRetenues) { this.detailRetenues = detailRetenues; }
    public String getDevise() { return devise; }
    public String getPaiement() { return paiement; }
    public void setPaiement(String paiement) { this.paiement = paiement; }
    public String getAlerte() { return alerte; }
    public void setAlerte(String alerte) { this.alerte = alerte; }
}
