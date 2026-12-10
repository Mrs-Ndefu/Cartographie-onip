package com.onip.facm01.site;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;

/**
 * Lecture tolérante d'une date saisie sur le terrain (date d'évaluation d'une fiche de repérage).
 * L'application (jusqu'à la 2.2) attend AAAA-MM-JJ et ajoute les tirets toute seule : un agent qui
 * tape la date jour en premier (09122026 pour le 09/12/2026) envoie "0912-20-26", que le format
 * ISO strict refusait — toute la fiche était alors rejetée (HTTP 400) et restait bloquée sur le
 * téléphone. Ici :
 * - AAAA-MM-JJ valide : gardée telle quelle ;
 * - sinon, les 8 chiffres sont relus jour-mois-année (JJMMAAAA), puis année-mois-jour ;
 * - une date impossible ne fait plus échouer la fiche : elle est simplement ignorée (null).
 * Seules les années 2000 à 2100 sont acceptées, pour écarter les lectures absurdes.
 */
public final class DateSaisie {

    private static final DateTimeFormatter JJMMAAAA = DateTimeFormatter.ofPattern("ddMMuuuu")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter AAAAMMJJ = DateTimeFormatter.ofPattern("uuuuMMdd")
            .withResolverStyle(ResolverStyle.STRICT);

    private DateSaisie() {
    }

    public static LocalDate parse(String value) {
        if (value == null || value.isBlank()) return null;
        String v = value.trim();
        LocalDate iso = tryParse(v, DateTimeFormatter.ISO_LOCAL_DATE);
        if (iso != null) return iso;
        String digits = v.replaceAll("\\D", "");
        if (digits.length() != 8) return null;
        LocalDate jourDabord = tryParse(digits, JJMMAAAA);
        return jourDabord != null ? jourDabord : tryParse(digits, AAAAMMJJ);
    }

    private static LocalDate tryParse(String v, DateTimeFormatter format) {
        try {
            LocalDate d = LocalDate.parse(v, format);
            return d.getYear() >= 2000 && d.getYear() <= 2100 ? d : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Pour les champs JSON reçus de l'application (cf. SiteSyncItem.dateEvaluation). */
    public static class Deserializer extends JsonDeserializer<LocalDate> {
        @Override
        public LocalDate deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            return parse(p.getValueAsString());
        }
    }
}
