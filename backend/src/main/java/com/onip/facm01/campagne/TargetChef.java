package com.onip.facm01.campagne;

/** Foyers qui comptent pour le target journalier d'un chef d'équipe. */
public enum TargetChef {
    PROPRES("Ses propres foyers", "foyers qu'il enregistre lui-même"),
    EQUIPE("Les foyers de son équipe", "foyers de ses agents et les siens");

    private final String label;
    private final String detail;

    TargetChef(String label, String detail) {
        this.label = label;
        this.detail = detail;
    }

    public String label() {
        return label;
    }

    public String detail() {
        return detail;
    }
}
