package com.onip.facm01.apk;

import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.file.Path;
import java.util.UUID;

/**
 * Application mobile : import de l'APK par l'administrateur (Paramètres) et téléchargement public
 * de la version publiée (bouton « Télécharger » de l'accueil et de la page de connexion).
 */
@Controller
public class ApkController {

    static final MediaType APK = MediaType.parseMediaType("application/vnd.android.package-archive");

    private final ApkService service;

    public ApkController(ApkService service) {
        this.service = service;
    }

    @PostMapping("/dashboard/parametres/apk")
    public String importer(@RequestParam(required = false) MultipartFile fichier,
                           @RequestParam(required = false) String version,
                           @RequestParam(required = false) Integer code,
                           @RequestParam(required = false) String notes,
                           Authentication auth, RedirectAttributes ra) {
        try {
            ApkVersion v = service.importer(fichier, version, code, notes, auth.getName());
            ra.addFlashAttribute("success", "APK " + v.getVersionName() + " importé (" + v.getTailleTexte()
                    + ") et publié : le bouton « Télécharger » donne maintenant cette version.");
        } catch (IllegalArgumentException | IllegalStateException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/parametres#apk";
    }

    @PostMapping("/dashboard/parametres/apk/{id}/publier")
    public String publier(@PathVariable UUID id, RedirectAttributes ra) {
        try {
            ApkVersion v = service.publier(id);
            ra.addFlashAttribute("success", "Version " + v.getVersionName() + " publiée.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/parametres#apk";
    }

    @PostMapping("/dashboard/parametres/apk/{id}/supprimer")
    public String supprimer(@PathVariable UUID id, RedirectAttributes ra) {
        try {
            ApkVersion v = service.supprimer(id);
            ra.addFlashAttribute("success", "Version " + v.getVersionName() + " supprimée du serveur.");
        } catch (IllegalArgumentException | IllegalStateException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/parametres#apk";
    }

    /** Téléchargement public de la version publiée. */
    @GetMapping("/telecharger/application")
    public ResponseEntity<FileSystemResource> telecharger() {
        ApkVersion v = service.actif().orElse(null);
        Path p = v == null ? null : service.fichier(v).orElse(null);
        if (p == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(APK)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(v.nomTelechargement()).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                .body(new FileSystemResource(p));
    }
}
