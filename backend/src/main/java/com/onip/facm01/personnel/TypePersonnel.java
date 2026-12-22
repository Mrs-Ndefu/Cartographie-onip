package com.onip.facm01.personnel;

/** Les deux populations suivies par le SIRH de l'opération. */
public enum TypePersonnel {
    AGENT_ONIP("Agent ONIP"),
    RECRUE_CAMPAGNE("Recruté pour la campagne");

    private final String label;

    TypePersonnel(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
