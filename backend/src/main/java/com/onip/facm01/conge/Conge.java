package com.onip.facm01.conge;

import com.onip.facm01.personnel.Dossier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Congé ou permission d'une personne du personnel, saisi par les RH puis approuvé ou refusé.
 * « payé » : les jours ouvrables (lundi à samedi) d'un congé approuvé et payé comptent comme des
 * jours de présence dans la paie à la journée (cf. PaieService).
 */
@Entity
@Table(name = "conges")
public class Conge {

    @Id
    private UUID id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "dossier_id", nullable = false)
    private Dossier dossier;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TypeConge type;

    @Column(name = "date_debut", nullable = false)
    private LocalDate dateDebut;

    @Column(name = "date_fin", nullable = false)
    private LocalDate dateFin;

    @Column(nullable = false)
    private boolean paye;

    @Column(length = 500)
    private String motif;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private StatutConge statut = StatutConge.DEMANDE;

    @Column(name = "decide_at")
    private Instant decideAt;

    @Column(name = "decide_par", length = 160)
    private String decidePar;

    @Column(name = "motif_decision", length = 300)
    private String motifDecision;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by", length = 160)
    private String createdBy;

    protected Conge() {
    }

    public Conge(Dossier dossier, TypeConge type, LocalDate dateDebut, LocalDate dateFin, boolean paye, String motif, String par) {
        this.id = UUID.randomUUID();
        this.dossier = dossier;
        this.type = type;
        this.dateDebut = dateDebut;
        this.dateFin = dateFin;
        this.paye = paye;
        this.motif = motif;
        this.createdAt = Instant.now();
        this.createdBy = par;
    }

    /** Jours ouvrables (lundi à samedi) du congé. */
    public int getJoursOuvrables() {
        int n = 0;
        for (LocalDate d = dateDebut; !d.isAfter(dateFin); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                n++;
            }
        }
        return n;
    }

    public boolean couvre(LocalDate jour) {
        return !jour.isBefore(dateDebut) && !jour.isAfter(dateFin);
    }

    public void decider(StatutConge s, String par, String motifDecision) {
        this.statut = s;
        this.decideAt = Instant.now();
        this.decidePar = par;
        this.motifDecision = motifDecision;
    }

    public UUID getId() { return id; }
    public Dossier getDossier() { return dossier; }
    public TypeConge getType() { return type; }
    public LocalDate getDateDebut() { return dateDebut; }
    public LocalDate getDateFin() { return dateFin; }
    public boolean isPaye() { return paye; }
    public String getMotif() { return motif; }
    public StatutConge getStatut() { return statut; }
    public Instant getDecideAt() { return decideAt; }
    public String getDecidePar() { return decidePar; }
    public String getMotifDecision() { return motifDecision; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
}
