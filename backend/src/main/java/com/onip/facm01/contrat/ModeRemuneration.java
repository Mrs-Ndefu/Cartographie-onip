package com.onip.facm01.contrat;

/**
 * Modèles de rémunération de l'opération : montant mensuel, montant par jour de présence, ou
 * montant par jour où le target journalier de foyers est atteint. « Au rendement » (montant par
 * foyer) n'est plus proposé : il reste lisible pour les contrats et grilles déjà enregistrés.
 */
public enum ModeRemuneration {
    FORFAIT("Mensuel", "par mois"),
    JOURNALIER("Journalier", "par jour de présence"),
    OBJECTIF("Selon le target", "par jour où le target est atteint"),
    RENDEMENT("Au rendement (ancien)", "par foyer enregistré");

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

    /** Proposé à la saisie d'un nouveau contrat ou d'une nouvelle ligne de grille. */
    public boolean proposable() {
        return this != RENDEMENT;
    }
}
