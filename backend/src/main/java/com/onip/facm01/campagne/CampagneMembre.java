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
}
