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

    // Mode journalier : le montant par jour est la somme du transport et de la prime journaliers.
    // Mode mensuel : transport et prime du mois, en plus du salaire (le montant). Null pour les
    // autres modes et les lignes saisies avant cette décomposition.
    @Column(precision = 14, scale = 2)
    private BigDecimal transport;

    @Column(precision = 14, scale = 2)
    private BigDecimal prime;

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

    /** « transport 5 000 + prime 10 000 » ; au mois, « salaire … + transport … + prime … = … » ; null sans décomposition. */
    public String getDecomposition() {
        if (mode == ModeRemuneration.FORFAIT) {
            return decompositionMensuelle(montant, transport, prime, null);
        }
        return decomposition(transport, prime);
    }

    /** « salaire 300 000 + transport 50 000 + prime 30 000 (+ extra) = 400 000 » ; null sans complément. */
    public static String decompositionMensuelle(BigDecimal salaire, BigDecimal transport, BigDecimal prime, BigDecimal extra) {
        BigDecimal t = transport == null ? BigDecimal.ZERO : transport;
        BigDecimal p = prime == null ? BigDecimal.ZERO : prime;
        BigDecimal x = extra == null ? BigDecimal.ZERO : extra;
        if (salaire == null || t.signum() == 0 && p.signum() == 0 && x.signum() == 0) {
            return null;
        }
        StringBuilder s = new StringBuilder("salaire ").append(PaieService.montant(salaire));
        if (t.signum() > 0) {
            s.append(" + transport ").append(PaieService.montant(t));
        }
        if (p.signum() > 0) {
            s.append(" + prime ").append(PaieService.montant(p));
        }
        if (x.signum() > 0) {
            s.append(" + extra ").append(PaieService.montant(x));
        }
        return s.append(" = ").append(PaieService.montant(salaire.add(t).add(p).add(x))).toString();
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
