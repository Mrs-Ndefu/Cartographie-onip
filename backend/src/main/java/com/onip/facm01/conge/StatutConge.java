package com.onip.facm01.conge;

public enum StatutConge {
    DEMANDE("Demandé", "camp-prep"),
    APPROUVE("Approuvé", "camp-run"),
    REFUSE("Refusé", "pers-sorti"),
    ANNULE("Annulé", "camp-done");

    private final String label;
    private final String css;

    StatutConge(String label, String css) {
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
