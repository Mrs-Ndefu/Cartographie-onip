package com.onip.facm01.attendance;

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
import java.time.LocalDate;
import java.util.UUID;

// Présence d'un agent pour un jour (une seule ligne par agent et par jour : la dernière saisie du
// chef d'équipe remplace la précédente). L'auteur est recopié (identifiant, nom) pour rester
// lisible même si son compte change plus tard.
@Entity
@Table(name = "attendances", uniqueConstraints = @UniqueConstraint(columnNames = {"agent_id", "jour"}))
public class Attendance {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "agent_id", nullable = false)
    private Agent agent;

    @Column(nullable = false)
    private LocalDate jour;

    // Chaîne plutôt qu'@Enumerated : sur H2, Hibernate fige sinon les valeurs dans un type ENUM.
    @Column(nullable = false, length = 16)
    private String status;

    @Column(length = 255)
    private String note;

    @Column(name = "marked_by", nullable = false)
    private String markedBy;

    @Column(name = "marked_by_name")
    private String markedByName;

    @Column(name = "marked_at", nullable = false)
    private Instant markedAt;

    protected Attendance() {
    }

    public Attendance(Agent agent, LocalDate jour) {
        this.id = UUID.randomUUID();
        this.agent = agent;
        this.jour = jour;
    }

    public void mark(AttendanceStatus status, String note, Agent by) {
        this.status = status.name();
        this.note = note == null || note.isBlank() ? null : note.strip();
        this.markedBy = by.getUsername();
        this.markedByName = by.getFullName();
        this.markedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public Agent getAgent() {
        return agent;
    }

    public LocalDate getJour() {
        return jour;
    }

    public AttendanceStatus getStatus() {
        return AttendanceStatus.valueOf(status);
    }

    public String getNote() {
        return note;
    }

    public String getMarkedBy() {
        return markedBy;
    }

    public String getMarkedByName() {
        return markedByName;
    }

    public Instant getMarkedAt() {
        return markedAt;
    }
}
