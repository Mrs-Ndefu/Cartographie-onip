package com.onip.facm01.contrat;

/** Les trois modèles de rémunération de l'opération. */
public enum ModeRemuneration {
    JOURNALIER("Par jour de présence", "par jour de présence"),
    RENDEMENT("Au rendement", "par foyer enregistré"),
    FORFAIT("Forfait mensuel", "par mois");

    private final String label;
    private final String unite;

    ModeRemuneration(String label, String unite) {
        this.label = label;
        this.unite = unite;
    }

    public String label() {
        return label;
    }

    public String unite() {
        return unite;
    }
}
