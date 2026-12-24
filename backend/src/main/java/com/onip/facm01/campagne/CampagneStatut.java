package com.onip.facm01.campagne;

/** Cycle de vie d'une campagne d'adressage. Une campagne clôturée est figée. */
public enum CampagneStatut {
    PREPARATION, EN_COURS, CLOTUREE;

    public String label() {
        return switch (this) {
            case PREPARATION -> "En préparation";
            case EN_COURS -> "En cours";
            case CLOTUREE -> "Clôturée";
        };
    }

    /** Classe CSS de la pastille (cf. dashboard.css, .camp-*). */
    public String css() {
        return switch (this) {
            case PREPARATION -> "camp-prep";
            case EN_COURS -> "camp-run";
            case CLOTUREE -> "camp-done";
        };
    }
}
