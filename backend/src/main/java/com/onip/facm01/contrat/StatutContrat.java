package com.onip.facm01.contrat;

/** Situation d'un contrat à une date donnée (calculée, jamais enregistrée). */
public enum StatutContrat {
    A_VENIR("À venir", "camp-prep"),
    EN_COURS("En cours", "camp-run"),
    TERMINE("Terminé", "camp-done"),
    RESILIE("Résilié", "pers-sorti");

    private final String label;
    private final String css;

    StatutContrat(String label, String css) {
        this.label = label;
        this.css = css;
    }

    public String label() {
        return label;
    }

    public String css() {
        return css;
    }
}
