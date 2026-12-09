package com.onip.facm01.agent;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Identifiant de connexion d'un compte : son adresse e-mail, ou son matricule ONIP (ONIP-00012),
 * attribué automatiquement à chaque compte. Une personne sans e-mail (fréquent en province) se
 * connecte avec son matricule.
 */
public final class Identifiers {

    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    // Matricule ONIP : « ONIP-00012 », saisi aussi « onip12 », « ONIP 12 »...
    private static final Pattern MATRICULE = Pattern.compile("^ONIP[-\\s]?(\\d{1,6})$", Pattern.CASE_INSENSITIVE);

    private Identifiers() {
    }

    /** E-mail en minuscules, sans espaces autour ; chaîne vide si rien n'est saisi. */
    public static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isEmail(String normalized) {
        return normalized != null && EMAIL.matcher(normalized).matches();
    }

    /** Matricule normalisé (ONIP-00012) si la saisie en est un, sinon null. */
    public static String matricule(String raw) {
        if (raw == null) {
            return null;
        }
        var m = MATRICULE.matcher(raw.trim());
        return m.matches() ? format(Integer.parseInt(m.group(1))) : null;
    }

    public static String format(int number) {
        return String.format("ONIP-%05d", number);
    }
}
