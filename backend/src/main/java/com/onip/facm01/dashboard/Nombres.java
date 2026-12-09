package com.onip.facm01.dashboard;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * Affichage des nombres dans les pages : abrégé pour les grands blocs et indicateurs (1,2 K ;
 * 25,4 K ; 1,2 M ; 1,5 Md), exact avec une espace entre les milliers pour les tableaux (25 430).
 * Même règle que formatCompact() dans /js/app.js (animation des grands chiffres).
 */
public final class Nombres {

    private static final long[] SEUILS = {1_000_000_000L, 1_000_000L, 1_000L};
    private static final String[] UNITES = {"Md", "M", "K"};

    private Nombres() {
    }

    public static String compact(long n) {
        long a = Math.abs(n);
        for (int i = 0; i < SEUILS.length; i++) {
            if (a >= SEUILS[i]) {
                BigDecimal v = BigDecimal.valueOf(n).divide(BigDecimal.valueOf(SEUILS[i]));
                v = v.abs().compareTo(BigDecimal.valueOf(100)) >= 0 ? v.setScale(0, RoundingMode.HALF_UP) : v.setScale(1, RoundingMode.HALF_UP);
                // Arrondi qui atteint l'unité supérieure : 999 950 donne « 1 M », pas « 1 000 K ».
                if (i > 0 && v.abs().compareTo(BigDecimal.valueOf(1000)) >= 0) {
                    return compact(Long.signum(n) * SEUILS[i - 1]);
                }
                return v.stripTrailingZeros().toPlainString().replace('.', ',') + " " + UNITES[i];
            }
        }
        return exact(n);
    }

    public static String exact(long n) {
        return String.format(Locale.FRANCE, "%,d", n).replace(' ', ' ').replace(' ', ' ');
    }
}
