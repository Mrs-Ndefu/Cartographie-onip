package com.onip.facm01.campagne;

import com.onip.facm01.agent.Agent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

/** Membre de l'équipe d'une campagne (superviseur, chef d'équipe ou agent). */
@Entity
@Table(name = "campagne_membres", uniqueConstraints = @UniqueConstraint(columnNames = {"campagne_id", "agent_id"}))
public class CampagneMembre {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "campagne_id", nullable = false)
    private Campagne campagne;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "agent_id", nullable = false)
    private Agent agent;

    @Column(name = "ajoute_le", nullable = false)
    private Instant ajouteLe;

    @Column(name = "ajoute_par")
    private String ajoutePar;

    /** Objectif journalier propre à cette personne (foyers par jour) ; null = objectif par défaut. */
    @Column(name = "objectif_jour")
    private Integer objectifJour;

    /**
     * Catégorie choisie à l'affectation (ligne de la grille de rémunération de la campagne) : la
     * personne est payée selon cette ligne. Null : pas encore de catégorie, rien n'est payé par la
     * campagne.
     */
    @Column(length = 120)
    private String categorie;

    /**
     * Jour d'arrivée dans la campagne quand la personne finissait encore une autre campagne au
     * début de celle-ci (lendemain de la fin de l'autre). Null : présente dès le début.
     */
    @Column(name = "date_arrivee")
    private java.time.LocalDate dateArrivee;

    /** Zone de la campagne où la personne passe automatiquement le jour de son arrivée (puis remis à null). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "zone_arrivee_id")
    private com.onip.facm01.zone.Zone zoneArrivee;

    protected CampagneMembre() {
    }

    public CampagneMembre(Campagne campagne, Agent agent, String ajoutePar) {
        this.id = UUID.randomUUID();
        this.campagne = campagne;
        this.agent = agent;
        this.ajoutePar = ajoutePar;
        this.ajouteLe = Instant.now();
    }

    public UUID getId() { return id; }
    public Campagne getCampagne() { return campagne; }
    public Agent getAgent() { return agent; }
    public Instant getAjouteLe() { return ajouteLe; }
    public String getAjoutePar() { return ajoutePar; }
    public Integer getObjectifJour() { return objectifJour; }
    public void setObjectifJour(Integer objectifJour) { this.objectifJour = objectifJour; }
    public String getCategorie() { return categorie; }
    public void setCategorie(String categorie) { this.categorie = categorie; }
    public java.time.LocalDate getDateArrivee() { return dateArrivee; }
    public void setDateArrivee(java.time.LocalDate dateArrivee) { this.dateArrivee = dateArrivee; }
    public com.onip.facm01.zone.Zone getZoneArrivee() { return zoneArrivee; }
    public void setZoneArrivee(com.onip.facm01.zone.Zone zoneArrivee) { this.zoneArrivee = zoneArrivee; }

    /** Premier jour où la personne compte dans la campagne : son arrivée, sinon le début de la campagne. */
    public java.time.LocalDate debutPourLui() {
        java.time.LocalDate d = campagne.getDateDebut();
        return dateArrivee != null && dateArrivee.isAfter(d) ? dateArrivee : d;
    }

    /** Le jour compte pour cette personne dans la campagne (entre son arrivée et la fin). */
    public boolean couvre(java.time.LocalDate j) {
        return !j.isBefore(debutPourLui()) && (campagne.getDateFin() == null || !j.isAfter(campagne.getDateFin()));
    }

    /**
     * Objectif journalier retenu (target) : celui saisi pour la personne, sinon l'objectif par
     * défaut de la campagne — le même pour tout le monde, encadrement compris.
     */
    public int objectifEffectif(int parDefaut) {
        if (objectifJour != null) {
            return objectifJour;
        }
        return parDefaut;
    }
}
