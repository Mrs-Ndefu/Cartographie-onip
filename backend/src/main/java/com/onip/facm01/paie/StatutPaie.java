package com.onip.facm01.paie;

/** Circuit d'un état de paie : préparé par les RH, soumis, validé par la DGA Finances, payé. */
public enum StatutPaie {
    BROUILLON("Brouillon", "camp-prep"),
    SOUMIS("À valider", "pers-suspendu"),
    VALIDE("Validé", "camp-run"),
    PAYE("Payé", "camp-done");

    private final String label;
    private final String css;

    StatutPaie(String label, String css) {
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
