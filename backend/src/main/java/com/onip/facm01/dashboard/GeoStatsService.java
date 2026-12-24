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
import java.util.UUID;

/**
 * Statistiques de la page Statistiques, pour un lieu (toute la RDC, une province, une ville ou une
 * commune) et les filtres de la page (zone, quartier, statut, période d'enregistrement) — les mêmes
 * règles que le tableau de bord. Pour ce lieu : ses chiffres et ceux de ses subdivisions
 * (provinces → villes → communes → quartiers), le classement des quartiers, et les
 * enregistrements des 12 derniers mois. Calculés en base (GROUP BY), sur les foyers et fiches non
 * retirés. Les noms de lieux sont comparés sans tenir compte des majuscules ni des espaces autour.
 */
@Service
public class GeoStatsService {

    public static final String NON_RENSEIGNE = "(non renseigné)";
    /** Nombre de quartiers affichés dans le classement (l'export CSV les contient tous). */
    public static final int CLASSEMENT_MAX = 30;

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

    /**
     * Filtres de la page. Une zone impose sa province et sa ville, et limite aux communes et
     * quartiers de la zone (comme le tableau de bord). statut : "", "complet" ou "incomplet".
     * dateFrom / dateTo : date d'enregistrement du foyer (bornes incluses), null = sans limite.
     */
    public record Criteria(String province, String ville, String commune, String quartier,
                           List<String> zoneCommunes, List<String> zoneQuartiers,
                           String statut, Instant dateFrom, Instant dateTo) {

        public static Criteria of(String province, String ville, String commune, String quartier,
                                  List<String> zoneCommunes, List<String> zoneQuartiers,
                                  String statut, Instant dateFrom, Instant dateTo) {
            String p = clean(province);
            String v = p == null ? null : clean(ville);
            String c = v == null ? null : clean(commune);
            String q = c == null ? null : clean(quartier);
            String s = "complet".equals(statut) || "incomplet".equals(statut) ? statut : "";
            return new Criteria(p, v, c, q, upper(zoneCommunes), upper(zoneQuartiers), s, dateFrom, dateTo);
        }

        public static Criteria place(String province, String ville, String commune) {
            return of(province, ville, commune, null, null, null, "", null, null);
        }

        private static List<String> upper(List<String> values) {
            return values == null || values.isEmpty() ? List.of()
                    : values.stream().filter(v -> v != null && !v.isBlank()).map(v -> v.trim().toUpperCase(Locale.ROOT)).toList();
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

    /** Un quartier du classement, avec le lieu qui le contient. */
    public record Quartier(int rang, String province, String ville, String commune, String quartier,
                           long foyers, long complets, long population, Instant dernier) {
        public int pctComplets() {
            return foyers == 0 ? 0 : (int) Math.round(100.0 * complets / foyers);
        }

        public String tailleTexte() {
            return foyers == 0 ? "—" : String.format(Locale.FRANCE, "%.1f", (double) population / foyers);
        }

        public String dernierTexte() {
            return dernier == null ? "—" : dernier.atZone(DashboardService.ZONE).toLocalDate()
                    .format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        }

        public boolean nonRenseigne() {
            return NON_RENSEIGNE.equals(quartier);
        }
    }

    /** Fil d'Ariane : RDC › KINSHASA › KINSHASA › GOMBE (lien vers chaque niveau). */
    public record Crumb(String label, String province, String ville, String commune) {
    }

    public record Month(String label, long foyers) {
    }

    /** Résultat pour un lieu : ses totaux, ses subdivisions, le classement des quartiers, l'évolution. */
    public record GeoStats(String province, String ville, String commune, Level childLevel, String place,
                           List<Crumb> crumbs, Row total, List<Row> rows, List<Quartier> quartiers, long quartiersTotal,
                           List<Month> months, long parcelles) {
        public long couverts() {
            return rows.stream().filter(r -> !r.nonRenseigne()).count();
        }
    }

    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MMM yyyy", Locale.FRENCH);

    private final JdbcTemplate jdbc;

    public GeoStatsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Chiffres du haut des pages (tableau de bord et Statistiques), selon les filtres : foyers non
     * retirés, complets, incomplets, retirés, personnes, enregistrements du jour, du mois et de
     * l'année, et enregistrements par mois (la période choisie, sinon les 12 derniers mois).
     * incompleteScope : pour un SUPERVISEUR, les comptes de son équipe — ses « incomplets » ne
     * comptent qu'eux (comme la cloche) ; null = tous.
     */
    public record Summary(long foyers, long complets, long incomplets, long retires, long population,
                          long aujourdHui, long ceMois, long cetteAnnee, List<Month> months, String periode) {
    }

    public Summary summary(Criteria f, List<UUID> incompleteScope) {
        List<Object> args = new ArrayList<>();
        String where = householdWhere(f, args);
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(DashboardService.ZONE);
        List<Object> countArgs = new ArrayList<>();
        countArgs.add(Timestamp.from(now.toLocalDate().atStartOfDay(DashboardService.ZONE).toInstant()));
        countArgs.add(Timestamp.from(now.toLocalDate().withDayOfMonth(1).atStartOfDay(DashboardService.ZONE).toInstant()));
        countArgs.add(Timestamp.from(now.toLocalDate().withDayOfYear(1).atStartOfDay(DashboardService.ZONE).toInstant()));
        countArgs.addAll(args);
        long[] n = new long[6];
        jdbc.query("SELECT COUNT(*) FILTER (WHERE NOT h.archived), "
                        + "COUNT(*) FILTER (WHERE NOT h.archived AND h.status = 'COMPLET'), "
                        + "COUNT(*) FILTER (WHERE h.archived), "
                        + "COUNT(*) FILTER (WHERE NOT h.archived AND h.created_at >= ?), "
                        + "COUNT(*) FILTER (WHERE NOT h.archived AND h.created_at >= ?), "
                        + "COUNT(*) FILTER (WHERE NOT h.archived AND h.created_at >= ?) "
                        + "FROM households h WHERE TRUE" + where,
                rs -> {
                    for (int i = 0; i < 6; i++) {
                        n[i] = rs.getLong(i + 1);
                    }
                }, countArgs.toArray());
        long incomplets = n[0] - n[1];
        if (incompleteScope != null) {
            if (incompleteScope.isEmpty()) {
                incomplets = 0;
            } else {
                List<Object> scopeArgs = new ArrayList<>(args);
                scopeArgs.addAll(incompleteScope);
                Long team = jdbc.queryForObject("SELECT COUNT(*) FROM households h WHERE h.archived = false"
                        + " AND h.status <> 'COMPLET'" + where + " AND h.agent_id IN ("
                        + String.join(", ", incompleteScope.stream().map(id -> "?").toList()) + ")",
                        Long.class, scopeArgs.toArray());
                incomplets = team == null ? 0 : team;
            }
        }
        Long personnes = jdbc.queryForObject("SELECT COUNT(*) FROM household_members m JOIN households h "
                + "ON h.id = m.household_id WHERE h.archived = false" + where, Long.class, args.toArray());
        return new Summary(n[0], n[1], incomplets, n[2], personnes == null ? 0 : personnes, n[3], n[4], n[5],
                months(f, where, args), periode(f));
    }

    /**
     * Province et ville d'une commune (ou province d'une ville) choisie seule dans les filtres,
     * d'après les foyers enregistrés : [province, ville], null si introuvable ou ambiguë.
     */
    public String[] parents(String ville, String commune) {
        String c = clean(commune);
        String v = clean(ville);
        if (c == null && v == null) {
            return null;
        }
        String column = c != null ? "h.commune" : "h.ville";
        List<String[]> found = jdbc.query("SELECT DISTINCT UPPER(TRIM(h.province)), UPPER(TRIM(h.ville)) FROM households h "
                        + "WHERE UPPER(TRIM(" + column + ")) = ? AND h.province IS NOT NULL AND TRIM(h.province) <> ''"
                        + (c != null && v != null ? " AND UPPER(TRIM(h.ville)) = ?" : ""),
                (rs, i) -> new String[]{rs.getString(1), rs.getString(2)},
                c != null && v != null ? new Object[]{c, v} : new Object[]{c != null ? c : v});
        if (found.size() != 1) {
            return null;
        }
        return found.get(0);
    }

    /** Totaux de toute la RDC, sans filtre : foyers et personnes des foyers non retirés. */
    public long[] globalTotals() {
        Long foyers = jdbc.queryForObject("SELECT COUNT(*) FROM households h WHERE h.archived = false", Long.class);
        Long personnes = jdbc.queryForObject("SELECT COUNT(*) FROM household_members m JOIN households h "
                + "ON h.id = m.household_id WHERE h.archived = false", Long.class);
        return new long[]{foyers == null ? 0 : foyers, personnes == null ? 0 : personnes};
    }

    public GeoStats stats(String province, String ville, String commune) {
        return stats(Criteria.place(province, ville, commune), Integer.MAX_VALUE);
    }

    public GeoStats stats(Criteria f) {
        return stats(f, CLASSEMENT_MAX);
    }

    private GeoStats stats(Criteria f, int quartiersMax) {
        Level child = f.province() == null ? Level.PROVINCE : f.ville() == null ? Level.VILLE
                : f.commune() == null ? Level.COMMUNE : Level.QUARTIER;

        List<Object> args = new ArrayList<>();
        String householdWhere = householdWhere(f, args);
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
        String siteWhere = siteWhere(f, siteArgs);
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
        if (f.province() != null) crumbs.add(new Crumb(f.province(), f.province(), null, null));
        if (f.ville() != null) crumbs.add(new Crumb(f.ville(), f.province(), f.ville(), null));
        if (f.commune() != null) crumbs.add(new Crumb(f.commune(), f.province(), f.ville(), f.commune()));
        String place = crumbs.get(crumbs.size() - 1).label() + (f.quartier() != null ? " › " + f.quartier() : "");

        List<Quartier> allQuartiers = quartiers(householdWhere, args);
        return new GeoStats(f.province(), f.ville(), f.commune(), child, place, crumbs, total, rows,
                allQuartiers.subList(0, Math.min(quartiersMax, allQuartiers.size())), allQuartiers.size(),
                months(f, householdWhere, args), parcelles(householdWhere, args));
    }

    // Parcelles distinctes : les foyers d'un même immeuble ou d'une même concession, rattachés au
    // même relevé GPS, ne comptent qu'une fois.
    private long parcelles(String householdWhere, List<Object> args) {
        Long n = jdbc.queryForObject("SELECT COUNT(DISTINCT COALESCE(h.parcelle_id, h.id)) FROM households h "
                + "WHERE h.archived = false" + householdWhere, Long.class, args.toArray());
        return n == null ? 0 : n;
    }

    // Classement de tous les quartiers du lieu (tous niveaux confondus), du plus grand nombre de
    // foyers au plus petit ; « non renseigné » en dernier.
    private List<Quartier> quartiers(String householdWhere, List<Object> args) {
        String p = key("h.province"), v = key("h.ville"), c = key("h.commune"), q = key("h.quartier");
        String keys = p + ", " + v + ", " + c + ", " + q;
        Map<String, Object[]> byQuartier = new LinkedHashMap<>();
        jdbc.query("SELECT " + keys + ", COUNT(*), SUM(CASE WHEN h.status = 'COMPLET' THEN 1 ELSE 0 END), MAX(h.created_at) "
                        + "FROM households h WHERE h.archived = false" + householdWhere + " GROUP BY " + keys,
                rs -> {
                    Timestamp last = rs.getTimestamp(7);
                    byQuartier.put(String.join("|", rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)),
                            new Object[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                                    rs.getLong(5), rs.getLong(6), 0L, last == null ? null : last.toInstant()});
                }, args.toArray());
        jdbc.query("SELECT " + keys + ", COUNT(*) FROM household_members m JOIN households h ON h.id = m.household_id "
                        + "WHERE h.archived = false" + householdWhere + " GROUP BY " + keys,
                rs -> {
                    Object[] o = byQuartier.get(String.join("|", rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
                    if (o != null) {
                        o[6] = rs.getLong(5);
                    }
                }, args.toArray());
        List<Object[]> sorted = byQuartier.values().stream()
                .sorted(Comparator.comparing((Object[] o) -> NON_RENSEIGNE.equals(o[3]))
                        .thenComparing(Comparator.comparingLong((Object[] o) -> (long) o[4]).reversed())
                        .thenComparing(Comparator.comparingLong((Object[] o) -> (long) o[6]).reversed())
                        .thenComparing(o -> (String) o[3]))
                .toList();
        List<Quartier> result = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            Object[] o = sorted.get(i);
            result.add(new Quartier(i + 1, (String) o[0], (String) o[1], (String) o[2], (String) o[3],
                    (long) o[4], (long) o[5], (long) o[6], (Instant) o[7]));
        }
        return result;
    }

    /** Foyers par page dans la liste de la page Statistiques (l'export les contient tous). */
    public static final int FOYERS_PAR_PAGE = 20;

    /** Un foyer de la liste de la page Statistiques. */
    public record Foyer(UUID id, String code, String chef, String commune, String quartier, String adresse,
                        long personnes, String statut, String agent, Instant cree, String agentEmail,
                        String province, String ville, Double gpsPrecision, String agentMatricule) {
        /** Relevé GPS au-delà de la cible (ou inconnu) : signalé dans la colonne Statut, comme au tableau de bord. */
        public boolean gpsImprecis() {
            return gpsPrecision == null || gpsPrecision > com.onip.facm01.household.HouseholdFilter.GPS_PRECISION_CIBLE;
        }

        public String gpsTexte() {
            return gpsPrecision == null ? "GPS ?" : "GPS ±" + (int) Math.ceil(gpsPrecision) + " m";
        }

        public String statutTexte() {
            return switch (statut == null ? "" : statut) {
                case "COMPLET" -> "Complet";
                case "A_VERIFIER" -> "À vérifier";
                default -> "Incomplet";
            };
        }

        public String creeTexte() {
            return cree == null ? "—" : cree.atZone(DashboardService.ZONE).format(DATE_HEURE);
        }
    }

    /**
     * Filtres propres à la liste des foyers, en plus de ceux de la page : recherche, agent
     * (identifiant du compte) et précision GPS (« imprecis » = au-delà de la cible ou inconnue).
     */
    public record ListeFiltres(String search, String agent, String gps) {
        public static ListeFiltres of(String search, String agent, String gps) {
            return new ListeFiltres(search == null ? "" : search.trim(), agent == null ? "" : agent.trim(),
                    "imprecis".equals(gps) ? "imprecis" : "");
        }

        public boolean actifs() {
            return !search.isEmpty() || !agent.isEmpty() || !gps.isEmpty();
        }
    }

    /** Agent proposé dans le filtre de la liste (comptes ayant enregistré au moins un foyer). */
    public record AgentOption(String id, String label) {
    }

    public List<AgentOption> agentsAvecFoyers() {
        return jdbc.query("SELECT a.id, COALESCE(a.matricule, a.username), a.full_name FROM agents a "
                        + "WHERE EXISTS (SELECT 1 FROM households h WHERE h.agent_id = a.id AND h.archived = false) "
                        + "ORDER BY a.full_name",
                (rs, n) -> new AgentOption(rs.getString(1), rs.getString(3) + " (" + rs.getString(2) + ")"));
    }

    /** Une page de la liste des foyers ([page] commence à 0). */
    public record Foyers(List<Foyer> lignes, long total, int page, int pages, int taille, String recherche) {
        public int premier() {
            return total == 0 ? 0 : page * taille + 1;
        }

        public int dernier() {
            return page * taille + lignes.size();
        }
    }

    private static final DateTimeFormatter DATE_HEURE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.FRENCH);

    /**
     * Foyers non retirés selon les filtres de la page et la [recherche], du plus récent au plus
     * ancien, par pages de [FOYERS_PAR_PAGE].
     */
    public Foyers foyers(Criteria f, ListeFiltres liste, int page) {
        String recherche = liste.search();
        int size = FOYERS_PAR_PAGE;
        List<Object> args = new ArrayList<>();
        String where = householdWhere(f, args) + listeWhere(liste, args);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM households h LEFT JOIN agents a ON a.id = h.agent_id "
                + "WHERE h.archived = false" + where, Long.class, args.toArray());
        long count = total == null ? 0 : total;
        int pages = (int) Math.max(1, (count + size - 1) / size);
        int p = Math.min(Math.max(page, 0), pages - 1);
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) p * size);
        return new Foyers(foyerRows(where + " ORDER BY h.created_at DESC, h.code_menage LIMIT ? OFFSET ?", pageArgs),
                count, p, pages, size, recherche == null ? "" : recherche.trim());
    }

    private static String listeWhere(ListeFiltres liste, List<Object> args) {
        StringBuilder sql = new StringBuilder(searchWhere(liste.search(), args));
        if (!liste.agent().isEmpty()) {
            sql.append(" AND CAST(h.agent_id AS VARCHAR) = ?");
            args.add(liste.agent());
        }
        if (!liste.gps().isEmpty()) {
            sql.append(" AND (h.gps_precision IS NULL OR h.gps_precision > ?)");
            args.add(com.onip.facm01.household.HouseholdFilter.GPS_PRECISION_CIBLE);
        }
        return sql.toString();
    }

    // Recherche : code, nom d'un membre (chef compris), commune, quartier, avenue, numéro, agent
    // (matricule — « onip12 » ou « 12 » retrouvent ONIP-00012 —, identifiant ou nom).
    private static String searchWhere(String recherche, List<Object> args) {
        String text = recherche == null ? "" : recherche.trim();
        if (text.isEmpty()) {
            return "";
        }
        String like = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String matricule = "%" + com.onip.facm01.agent.Identifiers.searchTerm(text) + "%";
        for (int i = 0; i < 7; i++) {
            args.add(like);
        }
        args.add(matricule);
        args.add(like);
        args.add(like);
        return " AND (h.code_menage ILIKE ? OR h.commune ILIKE ? OR h.quartier ILIKE ? OR h.rue ILIKE ? OR h.numero ILIKE ?"
                + " OR EXISTS (SELECT 1 FROM household_members m WHERE m.household_id = h.id"
                + " AND (CONCAT_WS(' ', m.nom, m.postnom, m.prenom) ILIKE ? OR CONCAT_WS(' ', m.prenom, m.nom) ILIKE ?))"
                + " OR a.matricule ILIKE ? OR a.username ILIKE ? OR a.full_name ILIKE ?)";
    }

    /** Tous les foyers selon les filtres et la recherche, au format CSV. */
    public String foyersCsv(Criteria f, ListeFiltres liste) {
        List<Object> args = new ArrayList<>();
        String where = householdWhere(f, args) + listeWhere(liste, args);
        StringBuilder out = new StringBuilder("\uFEFF");
        out.append("Code;Chef de foyer;Province;Ville;Commune;Quartier;Adresse;Personnes;Statut;Agent;E-mail de l'agent;Enregistré le\n");
        jdbc.query(FOYER_SELECT + where + " ORDER BY h.created_at DESC, h.code_menage", rs -> {
            out.append(String.join(";", csvText(rs.getString(2)), csvText(rs.getString(3)), csvText(rs.getString(11)),
                    csvText(rs.getString(12)), csvText(rs.getString(4)), csvText(rs.getString(5)), csvText(rs.getString(6)),
                    String.valueOf(rs.getLong(7)), csvText(foyer(rs).statutTexte()), csvText(rs.getString(9)),
                    csvText(rs.getString(13)), csvText(foyer(rs).creeTexte()))).append('\n');
        }, args.toArray());
        return out.toString();
    }

    // Chef (fiche « chef » des membres), adresse (rue, numéro, emplacement dans la parcelle), nombre de personnes (chef compris),
    // agent : son nom (sinon son identifiant) et son e-mail s'il en a un.
    private static final String FOYER_SELECT = "SELECT h.id, h.code_menage, "
            + "(SELECT TRIM(CONCAT_WS(' ', m.nom, m.postnom, m.prenom)) FROM household_members m "
            + "WHERE m.household_id = h.id AND m.chef = true LIMIT 1), "
            + "h.commune, h.quartier, CONCAT_WS(', ', NULLIF(TRIM(CONCAT_WS(' ', h.rue, h.numero)), ''), "
            + "'Immeuble ' || NULLIF(TRIM(h.immeuble), ''), 'Étage ' || NULLIF(TRIM(h.etage), ''), "
            + "'App. ' || NULLIF(TRIM(h.appartement), '')), "
            + "(SELECT COUNT(*) FROM household_members m WHERE m.household_id = h.id), h.status, "
            + "COALESCE(NULLIF(TRIM(a.full_name), ''), a.username), h.created_at, h.province, h.ville, "
            + "CASE WHEN a.username LIKE '%@%' THEN a.username END, h.gps_precision, a.matricule "
            + "FROM households h LEFT JOIN agents a ON a.id = h.agent_id WHERE h.archived = false";

    private List<Foyer> foyerRows(String whereAndOrder, List<Object> args) {
        return jdbc.query(FOYER_SELECT + whereAndOrder, (rs, n) -> foyer(rs), args.toArray());
    }

    private static Foyer foyer(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp cree = rs.getTimestamp(10);
        return new Foyer(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getLong(7), rs.getString(8), rs.getString(9), cree == null ? null : cree.toInstant(), rs.getString(13),
                rs.getString(11), rs.getString(12), rs.getObject(14) == null ? null : rs.getDouble(14), rs.getString(15));
    }

    /** Tableau des subdivisions au format CSV (séparateur « ; », lisible directement par Excel en français). */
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

    /** Classement complet des quartiers au format CSV. */
    public String quartiersCsv(Criteria f) {
        GeoStats stats = stats(f, Integer.MAX_VALUE);
        StringBuilder out = new StringBuilder("﻿");
        out.append("Rang;Province;Ville / territoire;Commune;Quartier;Foyers;Fiches complètes;% complètes;Population;")
                .append("Taille moyenne du foyer;Dernier enregistrement\n");
        for (Quartier q : stats.quartiers()) {
            out.append(String.join(";", String.valueOf(q.rang()), csvText(q.province()), csvText(q.ville()),
                    csvText(q.commune()), csvText(q.quartier()), String.valueOf(q.foyers()), String.valueOf(q.complets()),
                    String.valueOf(q.pctComplets()), String.valueOf(q.population()), q.tailleTexte(),
                    q.dernier() == null ? "" : q.dernier().atZone(DashboardService.ZONE).toLocalDate().toString())).append("\n");
        }
        return out.toString();
    }

    private static String csvText(String value) {
        return value == null ? "" : value.replace(";", ",");
    }

    private static String csvRow(Row r) {
        return String.join(";", csvText(r.name()), String.valueOf(r.foyers()), String.valueOf(r.complets()),
                String.valueOf(r.pctComplets()), String.valueOf(r.population()), String.valueOf(r.hommes()),
                String.valueOf(r.femmes()), String.format(Locale.FRANCE, "%.1f", r.tailleMoyenne()), String.valueOf(r.sites()),
                r.dernier() == null ? "" : r.dernier().atZone(DashboardService.ZONE).toLocalDate().toString()) + "\n";
    }

    /** Nombre de mois au plus dans le graphique « Foyers enregistrés par mois ». */
    public static final int MOIS_MAX = 36;

    // Mois du graphique : ceux de la période choisie (du mois de début au mois de fin, au plus
    // MOIS_MAX, les plus récents), sinon les 12 derniers mois (mois en cours compris).
    private static List<YearMonth> monthRange(Criteria f) {
        YearMonth current = YearMonth.now(DashboardService.ZONE);
        YearMonth last = f.dateTo() == null ? current : YearMonth.from(f.dateTo().atZone(DashboardService.ZONE));
        YearMonth first = f.dateFrom() == null ? last.minusMonths(11) : YearMonth.from(f.dateFrom().atZone(DashboardService.ZONE));
        if (first.isAfter(last)) {
            first = last;
        }
        if (first.plusMonths(MOIS_MAX - 1).isBefore(last)) {
            first = last.minusMonths(MOIS_MAX - 1);
        }
        List<YearMonth> months = new ArrayList<>();
        for (YearMonth m = first; !m.isAfter(last); m = m.plusMonths(1)) {
            months.add(m);
        }
        return months;
    }

    // Libellé de la période du graphique : « 12 derniers mois » ou « janv. 2026 – déc. 2026 ».
    private static String periode(Criteria f) {
        if (f.dateFrom() == null && f.dateTo() == null) {
            return "12 derniers mois";
        }
        List<YearMonth> months = monthRange(f);
        String first = months.get(0).atDay(1).format(MONTH_LABEL);
        String last = months.get(months.size() - 1).atDay(1).format(MONTH_LABEL);
        return first.equals(last) ? first : first + " – " + last;
    }

    // Enregistrements de foyers par mois (cf. monthRange), avec les filtres.
    private List<Month> months(Criteria f, String householdWhere, List<Object> args) {
        List<YearMonth> range = monthRange(f);
        YearMonth first = range.get(0);
        List<Object> monthArgs = new ArrayList<>(args);
        monthArgs.add(Timestamp.from(first.atDay(1).atStartOfDay(DashboardService.ZONE).toInstant()));
        Map<YearMonth, Long> counts = new LinkedHashMap<>();
        for (YearMonth m : range) {
            counts.put(m, 0L);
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

    /** Filtre SQL des foyers (alias h) pour ces critères ; les valeurs vont dans args. */
    public static String householdWhere(Criteria f, List<Object> args) {
        StringBuilder sql = new StringBuilder();
        addFilter(sql, "h.province", f.province(), args);
        addFilter(sql, "h.ville", f.ville(), args);
        addFilter(sql, "h.commune", f.commune(), args);
        addFilter(sql, "h.quartier", f.quartier(), args);
        addIn(sql, "h.commune", f.zoneCommunes(), args);
        addIn(sql, "h.quartier", f.zoneQuartiers(), args);
        if ("complet".equals(f.statut())) {
            sql.append(" AND h.status = 'COMPLET'");
        } else if ("a_verifier".equals(f.statut())) {
            sql.append(" AND h.status = 'A_VERIFIER'");
        } else if ("incomplet".equals(f.statut())) {
            sql.append(" AND h.status <> 'COMPLET'");
        }
        if (f.dateFrom() != null) {
            sql.append(" AND h.created_at >= ?");
            args.add(Timestamp.from(f.dateFrom()));
        }
        if (f.dateTo() != null) {
            sql.append(" AND h.created_at <= ?");
            args.add(Timestamp.from(f.dateTo()));
        }
        return sql.toString();
    }

    // Fiches de repérage : lieu et zone (le statut et la période concernent les foyers).
    private static String siteWhere(Criteria f, List<Object> args) {
        StringBuilder sql = new StringBuilder();
        addFilter(sql, "s.province", f.province(), args);
        addFilter(sql, "s.ville", f.ville(), args);
        addFilter(sql, "s.commune", f.commune(), args);
        addFilter(sql, "s.quartier_groupement", f.quartier(), args);
        addIn(sql, "s.commune", f.zoneCommunes(), args);
        return sql.toString();
    }

    // Nom de lieu comparable : majuscules, sans espaces autour ; vide → « (non renseigné) ».
    private static String key(String column) {
        return "COALESCE(NULLIF(UPPER(TRIM(" + column + ")), ''), '" + NON_RENSEIGNE + "')";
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

    private static void addIn(StringBuilder sql, String column, List<String> values, List<Object> args) {
        if (values == null || values.isEmpty()) {
            return;
        }
        sql.append(" AND UPPER(TRIM(").append(column).append(")) IN (")
                .append(String.join(", ", values.stream().map(v -> "?").toList())).append(")");
        args.addAll(values);
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim();
        return NON_RENSEIGNE.equals(v) ? v : v.toUpperCase(Locale.ROOT);
    }
}
