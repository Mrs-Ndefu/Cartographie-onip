package com.onip.facm01.attendance;

// Présence d'un agent pour une journée, notée par son chef d'équipe depuis l'app mobile.
public enum AttendanceStatus {
    PRESENT,
    RETARD,
    ABSENT,
    // Absence justifiée (maladie, permission…) : ne compte pas comme une absence.
    EXCUSE;

    public String label() {
        return switch (this) {
            case PRESENT -> "Présent";
            case RETARD -> "En retard";
            case ABSENT -> "Absent";
            case EXCUSE -> "Absence justifiée";
        };
    }

    // Classe CSS de la pastille (cf. dashboard.css, .att-*).
    public String css() {
        return "att-" + name().toLowerCase();
    }

    // Venu travailler ce jour-là (à l'heure ou non).
    public boolean venu() {
        return this == PRESENT || this == RETARD;
    }
}
