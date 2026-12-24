package com.onip.facm01.personnel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Pièce jointe d'un dossier (scan de la carte d'électeur, CV, diplôme, contrat...), stockée en base comme les photos des foyers. */
@Entity
@Table(name = "dossier_pieces")
public class PieceJointe {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "dossier_id", nullable = false)
    private Dossier dossier;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CategoriePiece categorie;

    @Column(name = "nom_fichier", nullable = false, length = 200)
    private String nomFichier;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(nullable = false)
    private long taille;

    @Lob
    @Column(nullable = false)
    private byte[] contenu;

    @Column(name = "depose_at", nullable = false)
    private Instant deposeAt;

    @Column(name = "depose_par", length = 160)
    private String deposePar;

    protected PieceJointe() {
    }

    public PieceJointe(Dossier dossier, CategoriePiece categorie, String nomFichier, String contentType,
                       byte[] contenu, String deposePar) {
        this.id = UUID.randomUUID();
        this.dossier = dossier;
        this.categorie = categorie;
        this.nomFichier = nomFichier;
        this.contentType = contentType;
        this.contenu = contenu;
        this.taille = contenu.length;
        this.deposePar = deposePar;
        this.deposeAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Dossier getDossier() { return dossier; }
    public CategoriePiece getCategorie() { return categorie; }
    public String getNomFichier() { return nomFichier; }
    public String getContentType() { return contentType; }
    public long getTaille() { return taille; }
    public byte[] getContenu() { return contenu; }
    public Instant getDeposeAt() { return deposeAt; }
    public String getDeposePar() { return deposePar; }
}
