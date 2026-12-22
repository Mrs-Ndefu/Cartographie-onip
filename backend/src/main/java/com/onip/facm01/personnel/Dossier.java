package com.onip.facm01.personnel;

import com.onip.facm01.agent.Agent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Dossier du personnel (SIRH) : identité, emploi et contacts d'une personne qui travaille pour
 * l'opération — agent de l'ONIP ou recruté pour une campagne. Existe indépendamment d'un compte
 * de l'application : la personne peut n'avoir aucun compte (ex. personnel administratif payé par
 * l'opération), ou être liée à un compte (Agent) — un compte au plus par dossier et inversement.
 * Le matricule identifie le dossier (et sert à la mise à jour par import Excel).
 */
@Entity
@Table(name = "dossiers_personnel")
public class Dossier {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 40)
    private String matricule;

    @Column(nullable = false, length = 80)
    private String nom;

    @Column(length = 80)
    private String postnom;

    @Column(length = 80)
    private String prenom;

    /** « M » ou « F ». */
    @Column(length = 1)
    private String sexe;

    @Column(name = "date_naissance")
    private LocalDate dateNaissance;

    @Column(name = "lieu_naissance", length = 120)
    private String lieuNaissance;

    @Column(name = "etat_civil", length = 30)
    private String etatCivil;

    @Column(name = "nombre_enfants")
    private Integer nombreEnfants;

    @Column(length = 60)
    private String nationalite;

    @Column(name = "piece_type", length = 60)
    private String pieceType;

    @Column(name = "piece_numero", length = 60)
    private String pieceNumero;

    @Column(length = 30)
    private String telephone;

    @Column(length = 160)
    private String email;

    @Column(length = 300)
    private String adresse;

    @Column(name = "niveau_etudes", length = 80)
    private String niveauEtudes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TypePersonnel type = TypePersonnel.RECRUE_CAMPAGNE;

    @Column(length = 120)
    private String fonction;

    @Column(length = 80)
    private String grade;

    @Column(name = "date_entree")
    private LocalDate dateEntree;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private StatutPersonnel statut = StatutPersonnel.ACTIF;

    @Column(name = "date_sortie")
    private LocalDate dateSortie;

    @Column(name = "motif_sortie", length = 300)
    private String motifSortie;

    @Column(name = "urgence_nom", length = 120)
    private String urgenceNom;

    @Column(name = "urgence_telephone", length = 30)
    private String urgenceTelephone;

    @Column(length = 2000)
    private String observations;

    /** Compte de l'application lié à ce dossier (facultatif). */
    @ManyToOne
    @JoinColumn(name = "agent_id", unique = true)
    private Agent agent;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by", length = 160)
    private String createdBy;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "updated_by", length = 160)
    private String updatedBy;

    protected Dossier() {
    }

    public Dossier(UUID id, String matricule, String nom, String createdBy) {
        this.id = id;
        this.matricule = matricule;
        this.nom = nom;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
    }

    /** « NOM Postnom Prénom », comme sur les documents administratifs en RDC. */
    public String getNomComplet() {
        StringBuilder sb = new StringBuilder(nom == null ? "" : nom.toUpperCase());
        if (postnom != null && !postnom.isBlank()) {
            sb.append(' ').append(postnom.toUpperCase());
        }
        if (prenom != null && !prenom.isBlank()) {
            sb.append(' ').append(prenom);
        }
        return sb.toString();
    }

    public Integer getAge(LocalDate today) {
        return dateNaissance == null ? null : java.time.Period.between(dateNaissance, today).getYears();
    }

    public void touch(String par) {
        this.updatedAt = Instant.now();
        this.updatedBy = par;
    }

    public UUID getId() { return id; }
    public String getMatricule() { return matricule; }
    public void setMatricule(String matricule) { this.matricule = matricule; }
    public String getNom() { return nom; }
    public void setNom(String nom) { this.nom = nom; }
    public String getPostnom() { return postnom; }
    public void setPostnom(String postnom) { this.postnom = postnom; }
    public String getPrenom() { return prenom; }
    public void setPrenom(String prenom) { this.prenom = prenom; }
    public String getSexe() { return sexe; }
    public void setSexe(String sexe) { this.sexe = sexe; }
    public LocalDate getDateNaissance() { return dateNaissance; }
    public void setDateNaissance(LocalDate dateNaissance) { this.dateNaissance = dateNaissance; }
    public String getLieuNaissance() { return lieuNaissance; }
    public void setLieuNaissance(String lieuNaissance) { this.lieuNaissance = lieuNaissance; }
    public String getEtatCivil() { return etatCivil; }
    public void setEtatCivil(String etatCivil) { this.etatCivil = etatCivil; }
    public Integer getNombreEnfants() { return nombreEnfants; }
    public void setNombreEnfants(Integer nombreEnfants) { this.nombreEnfants = nombreEnfants; }
    public String getNationalite() { return nationalite; }
    public void setNationalite(String nationalite) { this.nationalite = nationalite; }
    public String getPieceType() { return pieceType; }
    public void setPieceType(String pieceType) { this.pieceType = pieceType; }
    public String getPieceNumero() { return pieceNumero; }
    public void setPieceNumero(String pieceNumero) { this.pieceNumero = pieceNumero; }
    public String getTelephone() { return telephone; }
    public void setTelephone(String telephone) { this.telephone = telephone; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getAdresse() { return adresse; }
    public void setAdresse(String adresse) { this.adresse = adresse; }
    public String getNiveauEtudes() { return niveauEtudes; }
    public void setNiveauEtudes(String niveauEtudes) { this.niveauEtudes = niveauEtudes; }
    public TypePersonnel getType() { return type; }
    public void setType(TypePersonnel type) { this.type = type; }
    public String getFonction() { return fonction; }
    public void setFonction(String fonction) { this.fonction = fonction; }
    public String getGrade() { return grade; }
    public void setGrade(String grade) { this.grade = grade; }
    public LocalDate getDateEntree() { return dateEntree; }
    public void setDateEntree(LocalDate dateEntree) { this.dateEntree = dateEntree; }
    public StatutPersonnel getStatut() { return statut; }
    public void setStatut(StatutPersonnel statut) { this.statut = statut; }
    public LocalDate getDateSortie() { return dateSortie; }
    public void setDateSortie(LocalDate dateSortie) { this.dateSortie = dateSortie; }
    public String getMotifSortie() { return motifSortie; }
    public void setMotifSortie(String motifSortie) { this.motifSortie = motifSortie; }
    public String getUrgenceNom() { return urgenceNom; }
    public void setUrgenceNom(String urgenceNom) { this.urgenceNom = urgenceNom; }
    public String getUrgenceTelephone() { return urgenceTelephone; }
    public void setUrgenceTelephone(String urgenceTelephone) { this.urgenceTelephone = urgenceTelephone; }
    public String getObservations() { return observations; }
    public void setObservations(String observations) { this.observations = observations; }
    public Agent getAgent() { return agent; }
    public void setAgent(Agent agent) { this.agent = agent; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
}
