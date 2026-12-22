package com.onip.facm01.personnel;

/** Situation administrative de la personne. */
public enum StatutPersonnel {
    ACTIF("Actif", "pers-actif"),
    SUSPENDU("Suspendu", "pers-suspendu"),
    SORTI("Sorti", "pers-sorti");

    private final String label;
    private final String css;

    StatutPersonnel(String label, String css) {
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
