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

import java.math.BigDecimal;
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

    // Pointage du chef d'équipe lui-même (cf. AttendanceService.pointer) : position au moment du
    // pointage, si la tablette en avait une. Vide pour une présence notée par le chef.
    private Double latitude;
    private Double longitude;
    @Column(name = "precision_m")
    private Double precisionM;

    // Vrai pour un pointage du chef d'équipe lui-même (pas une présence notée par son chef).
    @Column(name = "pointe", nullable = false, columnDefinition = "boolean default false")
    private boolean pointe = false;

    // Prime spéciale du jour, saisie à la main par le DGA Tech pour cette personne : s'ajoute au
    // transport, à la prime et à l'extra de sa catégorie. Null : pas de prime spéciale.
    @Column(name = "prime_speciale_montant", precision = 14, scale = 2)
    private BigDecimal primeSpecialeMontant;

    @Column(name = "prime_speciale_par", length = 200)
    private String primeSpecialePar;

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
        this.pointe = false;
    }

    /** Pointage : l'heure est celle de l'appui sur la tablette (même hors connexion). */
    public void pointer(AttendanceStatus status, Instant at, Double latitude, Double longitude, Double precisionM, Agent by) {
        mark(status, null, by);
        this.markedAt = at;
        this.latitude = latitude;
        this.longitude = longitude;
        this.precisionM = precisionM;
        this.pointe = true;
    }

    public boolean isPointage() {
        return pointe;
    }

    /** Heure du pointage (HH:mm, Kinshasa), ou null pour une présence notée par le chef. */
    public String getHeurePointage() {
        return isPointage() ? markedAt.atZone(com.onip.facm01.dashboard.DashboardService.ZONE).toLocalTime()
                .withSecond(0).withNano(0).toString() : null;
    }

    public Double getLatitude() {
        return latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public Double getPrecisionM() {
        return precisionM;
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

    public BigDecimal getPrimeSpecialeMontant() { return primeSpecialeMontant; }
    public boolean isPrimeSpeciale() { return primeSpecialeMontant != null && primeSpecialeMontant.signum() > 0; }
    /** Montant de la prime spéciale du jour, zéro sans prime. */
    public BigDecimal primeSpeciale() { return isPrimeSpeciale() ? primeSpecialeMontant : BigDecimal.ZERO; }
    public String getPrimeSpecialePar() { return primeSpecialePar; }

    /** Saisit (ou retire avec null ou 0) la prime spéciale du jour. */
    public void fixerPrimeSpeciale(BigDecimal montant, String par) {
        boolean active = montant != null && montant.signum() > 0;
        this.primeSpecialeMontant = active ? montant : null;
        this.primeSpecialePar = active ? par : null;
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
