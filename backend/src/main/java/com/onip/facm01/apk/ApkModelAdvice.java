package com.onip.facm01.apk;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Version publiée de l'APK pour le bouton « Télécharger » de la connexion et de l'accueil. */
@ControllerAdvice(assignableTypes = {com.onip.facm01.dashboard.DashboardController.class,
        com.onip.facm01.accueil.AccueilController.class})
public class ApkModelAdvice {

    private final ApkService apks;

    public ApkModelAdvice(ApkService apks) {
        this.apks = apks;
    }

    @ModelAttribute("apkPublie")
    public ApkVersion apkPublie() {
        return apks.actif().filter(v -> apks.fichier(v).isPresent()).orElse(null);
    }
}
