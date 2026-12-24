package com.onip.facm01.personnel;

/** Nature d'une pièce jointe au dossier. */
public enum CategoriePiece {
    PIECE_IDENTITE("Pièce d'identité"),
    CV("CV"),
    DIPLOME("Diplôme"),
    CONTRAT("Contrat / engagement"),
    PHOTO("Photo"),
    AUTRE("Autre");

    private final String label;

    CategoriePiece(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
