package com.onip.facm01.acces;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Demande d'accès aux montants (paie, rapports, budget, rémunérations, salaires) d'un administrateur
 * ou d'un super admin non principal, avec son commentaire. Le DGA Tech ou la DGA Finances et RH
 * l'approuve (le compte voit alors les chiffres et peut saisir les montants) ou la rejette ; un accès
 * approuvé peut être retiré.
 */
@Entity
@Table(name = "demandes_acces_chiffres", indexes = @Index(name = "idx_acces_chiffres_agent", columnList = "agent_id, statut"))
public class DemandeAccesChiffres {

    public enum Statut {
        EN_ATTENTE("En attente"), APPROUVEE("Approuvée"), REJETEE("Rejetée"), RETIREE("Accès retiré");

        private final String label;

        Statut(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    @Id
    private UUID id;

    @Column(name = "agent_id", nullable = false)
    private UUID agentId;

    @Column(name = "agent_nom", length = 255)
    private String agentNom;

    @Column(name = "agent_login", length = 255)
    private String agentLogin;

    @Column(nullable = false, length = 500)
    private String commentaire;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Statut statut = Statut.EN_ATTENTE;

    @Column(name = "demande_le", nullable = false)
    private Instant demandeLe;

    @Column(name = "decide_par", length = 255)
    private String decidePar;

    @Column(name = "decide_le")
    private Instant decideLe;

    @Column(length = 500)
    private String reponse;

    protected DemandeAccesChiffres() {
    }

    public DemandeAccesChiffres(UUID agentId, String agentNom, String agentLogin, String commentaire) {
        this.id = UUID.randomUUID();
        this.agentId = agentId;
        this.agentNom = agentNom;
        this.agentLogin = agentLogin;
        this.commentaire = commentaire;
        this.demandeLe = Instant.now();
    }

    void decider(Statut s, String par, String reponse) {
        this.statut = s;
        this.decidePar = par;
        this.decideLe = Instant.now();
        this.reponse = reponse;
    }

    public UUID getId() { return id; }
    public UUID getAgentId() { return agentId; }
    public String getAgentNom() { return agentNom; }
    public String getAgentLogin() { return agentLogin; }
    public String getCommentaire() { return commentaire; }
    public Statut getStatut() { return statut; }
    public Instant getDemandeLe() { return demandeLe; }
    public String getDecidePar() { return decidePar; }
    public Instant getDecideLe() { return decideLe; }
    public String getReponse() { return reponse; }
}
