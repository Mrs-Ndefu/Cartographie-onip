package com.onip.facm01.contrat;

/** Nature de l'engagement. L'ordre de mission concerne un agent de l'ONIP affecté à une campagne. */
public enum TypeContrat {
    CONTRAT_CAMPAGNE("Contrat de campagne"),
    PRESTATION("Contrat de prestation"),
    ORDRE_MISSION("Ordre de mission (agent ONIP)");

    private final String label;

    TypeContrat(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
