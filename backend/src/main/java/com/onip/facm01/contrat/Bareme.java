package com.onip.facm01.contrat;

import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.paie.PaieService;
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
import java.util.UUID;

/**
 * Ligne de la grille de rémunération d'une campagne : pour une catégorie (fonction), le mode et le
 * montant appliqués à tous les contrats de cette catégorie dans la campagne. Le contrat en garde une
 * copie à sa signature : changer la grille ne modifie pas les contrats déjà enregistrés.
 */
@Entity
@Table(name = "baremes_campagne")
public class Bareme {

    @Id
    private UUID id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "campagne_id", nullable = false)
    private Campagne campagne;

    @Column(nullable = false, length = 120)
    private String fonction;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode_remuneration", nullable = false, length = 12)
    private ModeRemuneration mode;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal montant;

    @Column(nullable = false, length = 3)
    private String devise;

    // Modes journalier et mensuel : le montant (par jour ou par mois) est la somme du transport et
    // de la prime. Null pour les autres modes et les lignes saisies avant cette décomposition.
    @Column(precision = 14, scale = 2)
    private BigDecimal transport;

    @Column(precision = 14, scale = 2)
    private BigDecimal prime;

    // Extra de la catégorie (par jour ou par mois selon le mode), le même pour tous ses membres ;
    // compris dans le montant.
    @Column(precision = 14, scale = 2)
    private BigDecimal extra;

    // Prime spéciale par jour de présence coché par le DGA Tech (en plus du montant) ; null = aucune.
    @Column(name = "prime_speciale", precision = 14, scale = 2)
    private BigDecimal primeSpeciale;

    @Column(name = "maj_le", nullable = false)
    private Instant majLe;

    @Column(name = "maj_par", length = 200)
    private String majPar;

    protected Bareme() {
    }

    public Bareme(Campagne campagne) {
        this.id = UUID.randomUUID();
        this.campagne = campagne;
    }

    /** Ex. « 500 CDF par foyer enregistré ». */
    public String getLisible() {
        return PaieService.montant(montant) + " " + devise + " " + mode.unite();
    }

    /** « transport 5 000 + prime 10 000 + extra 2 000 » ; null sans décomposition. */
    public String getDecomposition() {
        String base = decomposition(transport, prime);
        if (base == null || extra == null || extra.signum() == 0) {
            return base;
        }
        return base + " + extra " + PaieService.montant(extra);
    }

    /** « prime spéciale 5 000 CDF par jour coché » ; null sans prime spéciale. */
    public String getPrimeSpecialeTexte() {
        return isAvecPrimeSpeciale() ? "prime spéciale " + PaieService.montant(primeSpeciale) + " " + devise + " par jour coché" : null;
    }

    public static String decomposition(BigDecimal transport, BigDecimal prime) {
        if (transport == null && prime == null) {
            return null;
        }
        return "transport " + PaieService.montant(transport == null ? BigDecimal.ZERO : transport)
                + " + prime " + PaieService.montant(prime == null ? BigDecimal.ZERO : prime);
    }

    public BigDecimal getTransport() { return transport; }
    public void setTransport(BigDecimal transport) { this.transport = transport; }
    public BigDecimal getPrime() { return prime; }
    public void setPrime(BigDecimal prime) { this.prime = prime; }
    public BigDecimal getExtra() { return extra; }
    public BigDecimal getPrimeSpeciale() { return primeSpeciale; }
    public void setPrimeSpeciale(BigDecimal primeSpeciale) { this.primeSpeciale = primeSpeciale; }
    public boolean isAvecPrimeSpeciale() { return primeSpeciale != null && primeSpeciale.signum() > 0; }
    public void setExtra(BigDecimal extra) { this.extra = extra; }

    public UUID getId() { return id; }
    public Campagne getCampagne() { return campagne; }
    public String getFonction() { return fonction; }
    public void setFonction(String fonction) { this.fonction = fonction; }
    public ModeRemuneration getMode() { return mode; }
    public void setMode(ModeRemuneration mode) { this.mode = mode; }
    public BigDecimal getMontant() { return montant; }
    public void setMontant(BigDecimal montant) { this.montant = montant; }
    public String getDevise() { return devise; }
    public void setDevise(String devise) { this.devise = devise; }
    public Instant getMajLe() { return majLe; }
    public void setMajLe(Instant majLe) { this.majLe = majLe; }
    public String getMajPar() { return majPar; }
    public void setMajPar(String majPar) { this.majPar = majPar; }
}
