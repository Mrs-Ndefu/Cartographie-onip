package com.onip.facm01.paie;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Retenue appliquée au brut de chaque ligne de paie (cotisation, impôt...) : un pourcentage, pour
 * les agents de l'ONIP, les recrutés ou tout le monde. Les taux sont fixés par la DGA Finances
 * (aucun n'est prérempli : ils dépendent de la réglementation en vigueur et des conventions).
 */
@Entity
@Table(name = "retenues_paie")
public class Retenue {

    public enum Cible {
        TOUS("Tout le personnel"), AGENT_ONIP("Agents ONIP"), RECRUE_CAMPAGNE("Recrutés");

        private final String label;

        Cible(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    @Id
    private UUID id;

    @Column(nullable = false, length = 80)
    private String libelle;

    /** Pourcentage du brut (ex. 5 pour 5 %). */
    @Column(nullable = false, precision = 6, scale = 3)
    private BigDecimal taux;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Cible cible = Cible.TOUS;

    @Column(nullable = false)
    private boolean actif = true;

    protected Retenue() {
    }

    public Retenue(String libelle, BigDecimal taux, Cible cible) {
        this.id = UUID.randomUUID();
        this.libelle = libelle;
        this.taux = taux;
        this.cible = cible;
    }

    public UUID getId() { return id; }
    public String getLibelle() { return libelle; }
    public void setLibelle(String libelle) { this.libelle = libelle; }
    public BigDecimal getTaux() { return taux; }
    public void setTaux(BigDecimal taux) { this.taux = taux; }
    public Cible getCible() { return cible; }
    public void setCible(Cible cible) { this.cible = cible; }
    public boolean isActif() { return actif; }
    public void setActif(boolean actif) { this.actif = actif; }
}
