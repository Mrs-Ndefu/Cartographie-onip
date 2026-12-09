package com.onip.facm01.dashboard;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Statistiques géographiques de la page Statistiques : pour un lieu choisi (toute la RDC, une
 * province, une ville ou une commune), les chiffres du lieu et de chacune de ses subdivisions
 * (provinces → villes → communes → quartiers) : foyers, fiches complètes, population, hommes,
 * femmes, fiches de repérage, dernier enregistrement ; plus les enregistrements des 12 derniers
 * mois. Calculés en base (GROUP BY), sur les foyers et fiches non retirés. Les noms de lieux sont
 * comparés sans tenir compte des majuscules ni des espaces autour.
 */
@Service
public class GeoStatsService {

    public static final String NON_RENSEIGNE = "(non renseigné)";

    /** Un niveau du découpage : colonne des foyers, colonne des fiches de repérage, libellés. */
    public enum Level {
        PROVINCE("province", "province", "Province", "Provinces"),
        VILLE("ville", "ville", "Ville / territoire", "Villes / territoires"),
        COMMUNE("commune", "commune", "Commune", "Communes"),
        QUARTIER("quartier", "quartier_groupement", "Quartier", "Quartiers");

        final String householdColumn;
        final String siteColumn;
        public final String label;
        public final String plural;

        Level(String householdColumn, String siteColumn, String label, String plural) {
            this.householdColumn = householdColumn;
            this.siteColumn = siteColumn;
            this.label = label;
            this.plural = plural;
        }

        public String getLabel() {
            return label;
        }

        public String getPlural() {
            return plural;
        }
    }

    /** Une ligne du tableau : un lieu et ses chiffres. */
    public record Row(String name, long foyers, long complets, long population, long hommes, long femmes,
                      long sites, Instant dernier) {
        public double tailleMoyenne() {
            return foyers == 0 ? 0 : (double) population / foyers;
        }

        public int pctComplets() {
            return foyers == 0 ? 0 : (int) Math.round(100.0 * complets / foyers);
        }

        public boolean nonRenseigne() {
            return NON_RENSEIGNE.equals(name);
        }

        public String dernierTexte() {
            return dernier == null ? "—" : dernier.atZone(DashboardService.ZONE).toLocalDate()
                    .format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        }

        public String tailleTexte() {
            return foyers == 0 ? "—" : String.format(Locale.FRANCE, "%.1f", tailleMoyenne());
        }
    }

    /** Fil d'Ariane : RDC › KINSHASA › KINSHASA › GOMBE (lien vers chaque niveau). */
    public record Crumb(String label, String province, String ville, String commune) {
    }

    public record Month(String label, long foyers) {
    }

    /** Résultat pour un lieu : ses totaux, ses subdivisions (niveau suivant) et l'évolution. */
    public record GeoStats(String province, String ville, String commune, Level childLevel, String place,
                           List<Crumb> crumbs, Row total, List<Row> rows, List<Month> months) {
        public long couverts() {
            return rows.stream().filter(r -> !r.nonRenseigne()).count();
        }
    }

    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MMM yyyy", Locale.FRENCH);

    private final JdbcTemplate jdbc;

    public GeoStatsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public GeoStats stats(String province, String ville, String commune) {
        String p = clean(province);
        String v = p == null ? null : clean(ville);
        String c = v == null ? null : clean(commune);
        Level child = p == null ? Level.PROVINCE : v == null ? Level.VILLE : c == null ? Level.COMMUNE : Level.QUARTIER;

        List<Object> args = new ArrayList<>();
        String householdWhere = where("h", Level.PROVINCE.householdColumn, Level.VILLE.householdColumn,
                Level.COMMUNE.householdColumn, p, v, c, args);
        Map<String, long[]> byKey = new LinkedHashMap<>();
        Map<String, Instant> lastByKey = new LinkedHashMap<>();

        String hKey = key("h." + child.householdColumn);
        jdbc.query("SELECT " + hKey + " AS k, COUNT(*), SUM(CASE WHEN h.status = 'COMPLET' THEN 1 ELSE 0 END), MAX(h.created_at) "
                        + "FROM households h WHERE h.archived = false" + householdWhere + " GROUP BY " + hKey,
                rs -> {
                    long[] n = byKey.computeIfAbsent(rs.getString(1), k -> new long[6]);
                    n[0] = rs.getLong(2);
                    n[1] = rs.getLong(3);
                    Timestamp last = rs.getTimestamp(4);
                    if (last != null) {
                        lastByKey.put(rs.getString(1), last.toInstant());
                    }
                }, args.toArray());

        jdbc.query("SELECT " + hKey + " AS k, COUNT(*), SUM(CASE WHEN m.sexe = 'M' THEN 1 ELSE 0 END), "
                        + "SUM(CASE WHEN m.sexe = 'F' THEN 1 ELSE 0 END) "
                        + "FROM household_members m JOIN households h ON h.id = m.household_id "
                        + "WHERE h.archived = false" + householdWhere + " GROUP BY " + hKey,
                rs -> {
                    long[] n = byKey.computeIfAbsent(rs.getString(1), k -> new long[6]);
                    n[2] = rs.getLong(2);
                    n[3] = rs.getLong(3);
                    n[4] = rs.getLong(4);
                }, args.toArray());

        List<Object> siteArgs = new ArrayList<>();
        String siteWhere = where("s", Level.PROVINCE.siteColumn, Level.VILLE.siteColumn, Level.COMMUNE.siteColumn, p, v, c, siteArgs);
        String sKey = key("s." + child.siteColumn);
        jdbc.query("SELECT " + sKey + " AS k, COUNT(*) FROM sites s WHERE s.archived = false" + siteWhere + " GROUP BY " + sKey,
                rs -> {
                    long[] n = byKey.computeIfAbsent(rs.getString(1), k -> new long[6]);
                    n[5] = rs.getLong(2);
                }, siteArgs.toArray());

        List<Row> rows = byKey.entrySet().stream()
                .map(e -> new Row(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2], e.getValue()[3],
                        e.getValue()[4], e.getValue()[5], lastByKey.get(e.getKey())))
                // Les lieux les plus avancés d'abord ; « non renseigné » toujours en dernier.
                .sorted(Comparator.comparing(Row::nonRenseigne)
                        .thenComparing(Comparator.comparingLong(Row::foyers).reversed())
                        .thenComparing(Comparator.comparingLong(Row::sites).reversed())
                        .thenComparing(Row::name))
                .toList();

        Row total = new Row("Total",
                rows.stream().mapToLong(Row::foyers).sum(),
                rows.stream().mapToLong(Row::complets).sum(),
                rows.stream().mapToLong(Row::population).sum(),
                rows.stream().mapToLong(Row::hommes).sum(),
                rows.stream().mapToLong(Row::femmes).sum(),
                rows.stream().mapToLong(Row::sites).sum(),
                rows.stream().map(Row::dernier).filter(d -> d != null).max(Comparator.naturalOrder()).orElse(null));

        List<Crumb> crumbs = new ArrayList<>();
        crumbs.add(new Crumb("RDC", null, null, null));
        if (p != null) crumbs.add(new Crumb(p, p, null, null));
        if (v != null) crumbs.add(new Crumb(v, p, v, null));
        if (c != null) crumbs.add(new Crumb(c, p, v, c));
        String place = crumbs.get(crumbs.size() - 1).label();

        return new GeoStats(p, v, c, child, place, crumbs, total, rows, months(householdWhere, args));
    }

    /** Lignes du tableau au format CSV (séparateur « ; », lisible directement par Excel en français). */
    public String csv(GeoStats stats) {
        StringBuilder out = new StringBuilder("﻿");
        out.append(stats.childLevel().label).append(";Foyers;Fiches complètes;% complètes;Population;Hommes;Femmes;")
                .append("Taille moyenne du foyer;Fiches de repérage;Dernier enregistrement\n");
        for (Row r : stats.rows()) {
            out.append(csvRow(r));
        }
        out.append(csvRow(stats.total()));
        return out.toString();
    }

    private static String csvRow(Row r) {
        return String.join(";", r.name().replace(";", ","), String.valueOf(r.foyers()), String.valueOf(r.complets()),
                String.valueOf(r.pctComplets()), String.valueOf(r.population()), String.valueOf(r.hommes()),
                String.valueOf(r.femmes()), String.format(Locale.FRANCE, "%.1f", r.tailleMoyenne()), String.valueOf(r.sites()),
                r.dernier() == null ? "" : r.dernier().atZone(DashboardService.ZONE).toLocalDate().toString()) + "\n";
    }

    // Enregistrements de foyers des 12 derniers mois (mois en cours compris) pour ce lieu.
    private List<Month> months(String householdWhere, List<Object> args) {
        YearMonth current = YearMonth.now(DashboardService.ZONE);
        YearMonth first = current.minusMonths(11);
        List<Object> monthArgs = new ArrayList<>(args);
        monthArgs.add(Timestamp.from(first.atDay(1).atStartOfDay(DashboardService.ZONE).toInstant()));
        Map<YearMonth, Long> counts = new LinkedHashMap<>();
        for (int i = 0; i < 12; i++) {
            counts.put(first.plusMonths(i), 0L);
        }
        jdbc.query("SELECT h.created_at FROM households h WHERE h.archived = false" + householdWhere + " AND h.created_at >= ?",
                rs -> {
                    Timestamp t = rs.getTimestamp(1);
                    if (t != null) {
                        counts.computeIfPresent(YearMonth.from(t.toInstant().atZone(DashboardService.ZONE)), (k, n) -> n + 1);
                    }
                }, monthArgs.toArray());
        return counts.entrySet().stream()
                .map(e -> new Month(e.getKey().atDay(1).format(MONTH_LABEL), e.getValue()))
                .toList();
    }

    // Nom de lieu comparable : majuscules, sans espaces autour ; vide → « (non renseigné) ».
    private static String key(String column) {
        return "COALESCE(NULLIF(UPPER(TRIM(" + column + ")), ''), '" + NON_RENSEIGNE + "')";
    }

    /** Filtre SQL sur l'adresse des foyers (alias h) pour ce lieu ; les valeurs vont dans args. */
    public static String householdFilter(String province, String ville, String commune, List<Object> args) {
        String p = clean(province);
        String v = p == null ? null : clean(ville);
        String c = v == null ? null : clean(commune);
        return where("h", Level.PROVINCE.householdColumn, Level.VILLE.householdColumn, Level.COMMUNE.householdColumn, p, v, c, args);
    }

    private static String where(String alias, String provinceCol, String villeCol, String communeCol,
                                String province, String ville, String commune, List<Object> args) {
        StringBuilder sql = new StringBuilder();
        addFilter(sql, alias + "." + provinceCol, province, args);
        addFilter(sql, alias + "." + villeCol, ville, args);
        addFilter(sql, alias + "." + communeCol, commune, args);
        return sql.toString();
    }

    private static void addFilter(StringBuilder sql, String column, String value, List<Object> args) {
        if (value == null) {
            return;
        }
        if (NON_RENSEIGNE.equals(value)) {
            sql.append(" AND (").append(column).append(" IS NULL OR TRIM(").append(column).append(") = '')");
        } else {
            sql.append(" AND UPPER(TRIM(").append(column).append(")) = ?");
            args.add(value);
        }
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim();
        return NON_RENSEIGNE.equals(v) ? v : v.toUpperCase(Locale.ROOT);
    }
}
