package com.onip.facm01.conge;

public enum TypeConge {
    CONGE_ANNUEL("Congé annuel", true),
    MALADIE("Congé de maladie", true),
    MATERNITE("Congé de maternité", true),
    CIRCONSTANCE("Congé de circonstance (famille)", true),
    PERMISSION("Permission", false),
    SANS_SOLDE("Congé sans solde", false);

    private final String label;
    private final boolean payeParDefaut;

    TypeConge(String label, boolean payeParDefaut) {
        this.label = label;
        this.payeParDefaut = payeParDefaut;
    }

    public String label() {
        return label;
    }

    public boolean payeParDefaut() {
        return payeParDefaut;
    }
}
