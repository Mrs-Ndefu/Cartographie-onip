package com.onip.facm01.apk;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Import de l'APK de l'application mobile : vérification du fichier, rangement dans le dossier
 * du serveur, publication (la version active est celle que l'on télécharge depuis l'accueil).
 */
@Service
public class ApkService {

    private static final Logger log = LoggerFactory.getLogger(ApkService.class);
    /** Taille maximale d'un APK (cf. spring.servlet.multipart.max-file-size). */
    static final long TAILLE_MAX = 200L * 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile("^[0-9A-Za-z][0-9A-Za-z._-]{0,19}$");

    private final ApkVersionRepository repository;
    private final Path dossier;

    public ApkService(ApkVersionRepository repository,
                      @Value("${app.apk.dir:./storage/applications/apk}") String dossier) {
        this.repository = repository;
        this.dossier = Path.of(dossier).toAbsolutePath().normalize();
    }

    public Path dossier() {
        return dossier;
    }

    public Optional<ApkVersion> actif() {
        return repository.findFirstByActifTrue();
    }

    public List<ApkVersion> toutes() {
        return repository.findAllByOrderByVersionCodeDescImporteLeDesc();
    }

    /** Fichier de la version, s'il est toujours dans le dossier. */
    public Optional<Path> fichier(ApkVersion v) {
        Path p = dossier.resolve(v.getFichier()).normalize();
        return p.startsWith(dossier) && Files.isRegularFile(p) ? Optional.of(p) : Optional.empty();
    }

    /**
     * Vérifie et range l'APK, puis le publie : il devient la version téléchargée depuis l'accueil.
     * La version et son numéro (versionCode) sont lus dans l'APK ; le numéro doit dépasser celui
     * des APK déjà importés.
     */
    @Transactional
    public ApkVersion importer(MultipartFile f, String notes, String par) {
        if (f == null || f.isEmpty()) {
            throw new IllegalArgumentException("Choisissez le fichier APK à importer.");
        }
        String nom = f.getOriginalFilename() == null ? "" : Path.of(f.getOriginalFilename()).getFileName().toString();
        if (!nom.toLowerCase(Locale.ROOT).endsWith(".apk")) {
            throw new IllegalArgumentException("Le fichier doit être un APK (extension .apk).");
        }
        if (f.getSize() > TAILLE_MAX) {
            throw new IllegalArgumentException("Fichier trop lourd (200 Mo au plus).");
        }
        String n = notes == null || notes.isBlank() ? null : notes.strip();
        if (n != null && n.length() > 500) {
            n = n.substring(0, 500);
        }
        Path tmp = null;
        try {
            Files.createDirectories(dossier);
            tmp = Files.createTempFile(dossier, "import-", ".part");
            String sha;
            try (InputStream in = new DigestInputStream(f.getInputStream(), MessageDigest.getInstance("SHA-256"))) {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                sha = HexFormat.of().formatHex(((DigestInputStream) in).getMessageDigest().digest());
            }
            ApkManifest.Version lue = verifierApk(tmp);
            String vn = lue.name();
            int versionCode = lue.code();
            if (!VERSION.matcher(vn).matches()) {
                throw new IllegalArgumentException("Version lue dans l'APK invalide : « " + vn + " ».");
            }
            repository.findFirstByOrderByVersionCodeDesc().ifPresent(d -> {
                if (versionCode <= d.getVersionCode()) {
                    throw new IllegalArgumentException("Cet APK est la version " + vn + " (n° " + versionCode
                            + ") : il faut une version plus récente que " + d.getVersionName() + " (n° " + d.getVersionCode()
                            + "), déjà importée.");
                }
            });
            String fichier = "adressage-onip-" + vn + "-" + versionCode + ".apk";
            Path cible = dossier.resolve(fichier);
            Files.move(tmp, cible, StandardCopyOption.REPLACE_EXISTING);
            tmp = null;
            ApkVersion v = new ApkVersion(fichier, nom, vn, versionCode, Files.size(cible), sha, n, par);
            repository.findAll().forEach(x -> x.setActif(false));
            v.setActif(true);
            repository.save(v);
            log.info("APK {} ({}) importé par {} dans {}", vn, versionCode, par, cible);
            return v;
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Enregistrement de l'APK impossible dans " + dossier + " : " + e.getMessage(), e);
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // fichier temporaire : sans conséquence
                }
            }
        }
    }

    /**
     * Un APK est une archive ZIP qui contient AndroidManifest.xml et du code (classes.dex) ; la
     * version et son numéro sont lus dans le manifeste.
     */
    static ApkManifest.Version verifierApk(Path p) {
        try (ZipFile z = new ZipFile(p.toFile())) {
            ZipEntry manifeste = z.getEntry("AndroidManifest.xml");
            ZipEntry code = z.getEntry("classes.dex");
            if (manifeste == null || code == null || manifeste.getSize() > 10L * 1024 * 1024) {
                throw new IllegalArgumentException("Ce fichier n'est pas une application Android (APK) valide.");
            }
            try (InputStream in = z.getInputStream(manifeste)) {
                return ApkManifest.lire(in.readNBytes(10 * 1024 * 1024));
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Ce fichier n'est pas une application Android (APK) valide.");
        }
    }

    /** Remet une version déjà importée en téléchargement (retour en arrière). */
    @Transactional
    public ApkVersion publier(UUID id) {
        ApkVersion v = repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Version introuvable."));
        if (fichier(v).isEmpty()) {
            throw new IllegalArgumentException("Le fichier de cette version n'est plus sur le serveur.");
        }
        repository.findAll().forEach(x -> x.setActif(false));
        v.setActif(true);
        return v;
    }

    /** Supprime une ancienne version (fichier compris) ; la version publiée ne se supprime pas. */
    @Transactional
    public ApkVersion supprimer(UUID id) {
        ApkVersion v = repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Version introuvable."));
        if (v.isActif()) {
            throw new IllegalArgumentException("La version publiée ne peut pas être supprimée : publiez-en une autre d'abord.");
        }
        fichier(v).ifPresent(p -> {
            try {
                Files.deleteIfExists(p);
            } catch (IOException e) {
                throw new IllegalStateException("Suppression du fichier impossible : " + e.getMessage(), e);
            }
        });
        repository.delete(v);
        return v;
    }
}
