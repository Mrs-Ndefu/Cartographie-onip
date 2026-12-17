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

    // Recherche en cours de saisie : « onip12 » ou « ONIP 12 » → « ONIP-00012 », « onip 0001 » →
    // « ONIP-0001 » (début de matricule) ; tout autre texte est gardé tel quel.
    /** Texte cherché dans les listes, où un matricule peut être tapé sous ses formes courantes. */
    public static String searchTerm(String raw) {
        String text = raw == null ? "" : raw.trim();
        var m = MATRICULE.matcher(text);
        if (!m.matches()) {
            return text;
        }
        String digits = m.group(1);
        return digits.startsWith("0") ? "ONIP-" + digits : format(Integer.parseInt(digits));
    }

    public static String format(int number) {
        return String.format("ONIP-%05d", number);
    }
}
