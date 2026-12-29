package com.onip.facm01.apk;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * APK de l'application mobile importé par un administrateur (Paramètres). Le fichier est rangé dans
 * le dossier du serveur (app.apk.dir) ; la version « active » est celle que la page d'accueil fait
 * télécharger et que l'application propose en mise à jour.
 */
@Entity
@Table(name = "applications_apk")
public class ApkVersion {

    @Id
    private UUID id;

    /** Nom du fichier dans le dossier des APK. */
    @Column(nullable = false, length = 200)
    private String fichier;

    @Column(name = "nom_original", length = 255)
    private String nomOriginal;

    @Column(name = "version_name", nullable = false, length = 20)
    private String versionName;

    @Column(name = "version_code", nullable = false)
    private int versionCode;

    @Column(nullable = false)
    private long taille;

    @Column(nullable = false, length = 64)
    private String sha256;

    @Column(length = 500)
    private String notes;

    @Column(name = "importe_par", length = 200)
    private String importePar;

    @Column(name = "importe_le", nullable = false)
    private Instant importeLe;

    @Column(nullable = false)
    private boolean actif;

    protected ApkVersion() {
    }

    public ApkVersion(String fichier, String nomOriginal, String versionName, int versionCode, long taille,
                      String sha256, String notes, String importePar) {
        this.id = UUID.randomUUID();
        this.fichier = fichier;
        this.nomOriginal = nomOriginal;
        this.versionName = versionName;
        this.versionCode = versionCode;
        this.taille = taille;
        this.sha256 = sha256;
        this.notes = notes;
        this.importePar = importePar;
        this.importeLe = Instant.now();
    }

    public UUID getId() { return id; }
    public String getFichier() { return fichier; }
    public String getNomOriginal() { return nomOriginal; }
    public String getVersionName() { return versionName; }
    public int getVersionCode() { return versionCode; }
    public long getTaille() { return taille; }
    public String getSha256() { return sha256; }
    public String getNotes() { return notes; }
    public String getImportePar() { return importePar; }
    public Instant getImporteLe() { return importeLe; }
    public boolean isActif() { return actif; }
    public void setActif(boolean actif) { this.actif = actif; }

    /** Taille lisible : « 23,4 Mo ». */
    public String getTailleTexte() {
        return String.format(java.util.Locale.FRANCE, "%.1f Mo", taille / 1024d / 1024d);
    }

    /** Nom proposé au téléchargement. */
    public String nomTelechargement() {
        return "adressage-onip-" + versionName + ".apk";
    }
}
