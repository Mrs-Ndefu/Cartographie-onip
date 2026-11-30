package com.onip.facm01.dashboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.onip.facm01.household.HouseholdMemberRepository;
import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdStatus;
import com.onip.facm01.household.Sexe;
import com.onip.facm01.site.Site;
import com.onip.facm01.site.SiteRepository;
import com.onip.facm01.zone.Zone;
import com.onip.facm01.zone.ZoneRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Contours (polygones) de la carte du tableau de bord, pour l'équipe statistique :
 * <ul>
 *   <li>provinces, villes/territoires : limites officielles OCHA (COD-AB RDC) ;</li>
 *   <li>communes et quartiers de Kinshasa : OpenStreetMap (quartiers : couverture partielle) ;</li>
 *   <li>zones de travail : enveloppe convexe des points GPS des foyers de la zone (approximative,
 *       personne ne dessine de contour).</li>
 * </ul>
 * Les fichiers sont dans resources/geo/boundaries (générés par un script hors dépôt à partir des
 * sources ci-dessus, géométrie simplifiée). Chaque contour reçoit ses chiffres — foyers (dont
 * complets), personnes recensées (hommes, femmes), sites de repérage — comptés d'après le point
 * GPS de chaque foyer / site : un point compte dans le contour qui le contient.
 */
@Service
public class BoundaryService {

    public enum Level {
        PROVINCES("provinces", "Provinces", "provinces.geojson"),
        VILLES("villes", "Villes et territoires", "villes.geojson"),
        COMMUNES("communes", "Communes (Kinshasa)", "communes-kinshasa.geojson"),
        QUARTIERS("quartiers", "Quartiers (Kinshasa, partiel)", "quartiers-kinshasa.geojson"),
        ZONES("zones", "Zones de travail (contour approximatif)", null);

        public final String id;
        public final String label;
        final String file;

        Level(String id, String label, String file) {
            this.id = id;
            this.label = label;
            this.file = file;
        }

        public static Level of(String id) {
            for (Level l : values()) {
                if (l.id.equalsIgnoreCase(id)) return l;
            }
            throw new IllegalArgumentException("Niveau de contour inconnu : " + id);
        }
    }

    /** Chiffres d'un contour. */
    public static final class Stats {
        public int foyers;
        public int foyersComplets;
        public int personnes;
        public int hommes;
        public int femmes;
        public int sites;
    }

    /** Un contour : propriétés (nom, province...), anneaux [polygone][anneau][point][lon,lat]. */
    private record Area(Map<String, String> props, List<List<double[][]>> polygons, double[] bbox) {
    }

    private record Point(double lon, double lat, UUID householdId, boolean complet,
                         String province, String ville, String commune, String quartier) {
    }

    private final ObjectMapper objectMapper;
    private final HouseholdRepository householdRepository;
    private final HouseholdMemberRepository memberRepository;
    private final SiteRepository siteRepository;
    private final ZoneRepository zoneRepository;
    private final Map<Level, List<Area>> cache = new ConcurrentHashMap<>();
    private final Map<Level, String> sources = new ConcurrentHashMap<>();

    public BoundaryService(ObjectMapper objectMapper, HouseholdRepository householdRepository,
                           HouseholdMemberRepository memberRepository, SiteRepository siteRepository,
                           ZoneRepository zoneRepository) {
        this.objectMapper = objectMapper;
        this.householdRepository = householdRepository;
        this.memberRepository = memberRepository;
        this.siteRepository = siteRepository;
        this.zoneRepository = zoneRepository;
    }

    /** GeoJSON du niveau demandé, chaque contour avec ses chiffres dans "properties". */
    @Transactional(readOnly = true)
    public ObjectNode geoJson(Level level) {
        List<Area> areas = areas(level);
        List<Stats> stats = stats(level, areas);
        ObjectNode root = objectMapper.createObjectNode();
        root.put("type", "FeatureCollection");
        root.put("level", level.id);
        root.put("label", level.label);
        root.put("source", source(level));
        ArrayNode features = root.putArray("features");
        for (int i = 0; i < areas.size(); i++) {
            Area area = areas.get(i);
            Stats s = stats.get(i);
            ObjectNode f = features.addObject();
            f.put("type", "Feature");
            ObjectNode props = f.putObject("properties");
            area.props().forEach(props::put);
            props.put("foyers", s.foyers);
            props.put("foyersComplets", s.foyersComplets);
            props.put("personnes", s.personnes);
            props.put("hommes", s.hommes);
            props.put("femmes", s.femmes);
            props.put("sites", s.sites);
            ObjectNode geometry = f.putObject("geometry");
            geometry.put("type", "MultiPolygon");
            ArrayNode polys = geometry.putArray("coordinates");
            for (List<double[][]> poly : area.polygons()) {
                ArrayNode p = polys.addArray();
                for (double[][] ring : poly) {
                    ArrayNode r = p.addArray();
                    for (double[] pt : ring) r.addArray().add(pt[0]).add(pt[1]);
                }
            }
        }
        return root;
    }

    /** Export CSV (séparateur « ; » pour Excel en français), une ligne par contour. */
    @Transactional(readOnly = true)
    public String csv(Level level) {
        List<Area> areas = areas(level);
        List<Stats> stats = stats(level, areas);
        StringBuilder sb = new StringBuilder("﻿");
        sb.append("Niveau;Nom;Province;Ville / Territoire;Commune;Quartier;Foyers;Foyers complets;Personnes recensées;Hommes;Femmes;Sites de repérage\n");
        for (int i = 0; i < areas.size(); i++) {
            Map<String, String> p = areas.get(i).props();
            Stats s = stats.get(i);
            sb.append(cell(level.label)).append(';')
                    .append(cell(p.get("name"))).append(';')
                    .append(cell(p.get("province"))).append(';')
                    .append(cell(p.get("ville"))).append(';')
                    .append(cell(p.get("commune"))).append(';')
                    .append(cell(p.get("quartier"))).append(';')
                    .append(s.foyers).append(';').append(s.foyersComplets).append(';')
                    .append(s.personnes).append(';').append(s.hommes).append(';').append(s.femmes).append(';')
                    .append(s.sites).append('\n');
        }
        sb.append('\n').append(cell("Source des contours : " + source(level))).append('\n');
        return sb.toString();
    }

    private static String cell(String v) {
        if (v == null) return "";
        return v.contains(";") || v.contains("\"") ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }

    private String source(Level level) {
        if (level == Level.ZONES) {
            return "Enveloppe des points GPS des foyers de chaque zone (approximative)";
        }
        areas(level);
        return sources.getOrDefault(level, "");
    }

    // ------------------------------------------------------------------ chiffres

    private List<Stats> stats(Level level, List<Area> areas) {
        List<Stats> stats = new ArrayList<>();
        areas.forEach(a -> stats.add(new Stats()));
        Map<UUID, int[]> sexByHousehold = sexCounts();
        List<Point> points = points();

        if (level == Level.ZONES) {
            // Les contours de zone sont construits à partir des foyers de la zone : on compte
            // ces mêmes foyers (par leur adresse), et les sites dont le point tombe dedans.
            for (int i = 0; i < areas.size(); i++) {
                Map<String, String> props = areas.get(i).props();
                for (Point p : points) {
                    if (inZone(p, props)) add(stats.get(i), p, sexByHousehold);
                }
            }
        } else {
            for (Point p : points) {
                int i = indexOf(areas, p.lon(), p.lat());
                if (i >= 0) add(stats.get(i), p, sexByHousehold);
            }
        }
        for (Site s : siteRepository.findByArchivedFalseAndLatitudeIsNotNullAndLongitudeIsNotNull()) {
            int i = indexOf(areas, s.getLongitude(), s.getLatitude());
            if (i >= 0) stats.get(i).sites++;
        }
        return stats;
    }

    private static void add(Stats s, Point p, Map<UUID, int[]> sexByHousehold) {
        s.foyers++;
        if (p.complet()) s.foyersComplets++;
        int[] sex = sexByHousehold.get(p.householdId());
        if (sex != null) {
            s.hommes += sex[0];
            s.femmes += sex[1];
            s.personnes += sex[0] + sex[1] + sex[2];
        }
    }

    private List<Point> points() {
        List<Point> points = new ArrayList<>();
        for (Object[] r : householdRepository.findBoundaryRows()) {
            points.add(new Point(((Number) r[2]).doubleValue(), ((Number) r[1]).doubleValue(), (UUID) r[0],
                    r[3] == HouseholdStatus.COMPLET, (String) r[4], (String) r[5], (String) r[6], (String) r[7]));
        }
        return points;
    }

    // [hommes, femmes, sexe inconnu] par foyer.
    private Map<UUID, int[]> sexCounts() {
        Map<UUID, int[]> map = new HashMap<>();
        for (Object[] r : memberRepository.countBySexPerHousehold()) {
            int[] c = map.computeIfAbsent((UUID) r[0], k -> new int[3]);
            int n = ((Number) r[2]).intValue();
            if (r[1] == Sexe.M) c[0] += n;
            else if (r[1] == Sexe.F) c[1] += n;
            else c[2] += n;
        }
        return map;
    }

    private static int indexOf(List<Area> areas, double lon, double lat) {
        for (int i = 0; i < areas.size(); i++) {
            Area a = areas.get(i);
            double[] b = a.bbox();
            if (lon < b[0] || lon > b[2] || lat < b[1] || lat > b[3]) continue;
            if (contains(a, lon, lat)) return i;
        }
        return -1;
    }

    private static boolean contains(Area area, double lon, double lat) {
        for (List<double[][]> poly : area.polygons()) {
            if (!inRing(poly.get(0), lon, lat)) continue;
            boolean inHole = false;
            for (int h = 1; h < poly.size(); h++) {
                if (inRing(poly.get(h), lon, lat)) {
                    inHole = true;
                    break;
                }
            }
            if (!inHole) return true;
        }
        return false;
    }

    private static boolean inRing(double[][] ring, double x, double y) {
        boolean inside = false;
        for (int i = 0, j = ring.length - 1; i < ring.length; j = i++) {
            double xi = ring[i][0], yi = ring[i][1], xj = ring[j][0], yj = ring[j][1];
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside;
        }
        return inside;
    }

    // ------------------------------------------------------------------ contours

    private List<Area> areas(Level level) {
        if (level == Level.ZONES) return zoneAreas();
        return cache.computeIfAbsent(level, this::load);
    }

    private List<Area> load(Level level) {
        try (InputStream in = getClass().getResourceAsStream("/geo/boundaries/" + level.file)) {
            if (in == null) throw new IllegalStateException("Contours introuvables : " + level.file);
            JsonNode root = objectMapper.readTree(in);
            sources.put(level, root.path("source").asText(""));
            List<Area> areas = new ArrayList<>();
            for (JsonNode f : root.path("features")) {
                Map<String, String> props = new LinkedHashMap<>();
                f.path("properties").fields().forEachRemaining(e -> props.put(e.getKey(), e.getValue().asText()));
                List<List<double[][]>> polygons = new ArrayList<>();
                for (JsonNode poly : f.path("geometry").path("coordinates")) {
                    List<double[][]> rings = new ArrayList<>();
                    for (JsonNode ring : poly) {
                        double[][] pts = new double[ring.size()][];
                        for (int i = 0; i < ring.size(); i++) {
                            pts[i] = new double[]{ring.get(i).get(0).asDouble(), ring.get(i).get(1).asDouble()};
                        }
                        rings.add(pts);
                    }
                    polygons.add(rings);
                }
                areas.add(new Area(props, polygons, bbox(polygons)));
            }
            return List.copyOf(areas);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static double[] bbox(List<List<double[][]>> polygons) {
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (List<double[][]> poly : polygons) {
            for (double[] p : poly.get(0)) {
                b[0] = Math.min(b[0], p[0]);
                b[1] = Math.min(b[1], p[1]);
                b[2] = Math.max(b[2], p[0]);
                b[3] = Math.max(b[3], p[1]);
            }
        }
        return b;
    }

    // Zone de travail : enveloppe convexe des points GPS de ses foyers (au moins 3 points
    // distincts) ; une zone sans assez de foyers géolocalisés n'a pas encore de contour.
    private List<Area> zoneAreas() {
        List<Point> points = points();
        List<Area> areas = new ArrayList<>();
        for (Zone zone : zoneRepository.findAllByOrderByProvinceAscVilleAsc()) {
            Map<String, String> props = new LinkedHashMap<>();
            props.put("name", "Zone " + zone.getCode());
            props.put("code", zone.getCode());
            props.put("province", zone.getProvince());
            props.put("ville", zone.getVille());
            props.put("commune", String.join(", ", zone.getCommunes()));
            props.put("quartier", String.join(", ", zone.getQuartiers()));
            List<double[]> pts = new ArrayList<>();
            for (Point p : points) {
                if (inZone(p, props)) pts.add(new double[]{p.lon(), p.lat()});
            }
            double[][] hull = convexHull(pts);
            if (hull == null) continue;
            List<List<double[][]>> polygons = List.of(Collections.singletonList(hull));
            areas.add(new Area(props, polygons, bbox(polygons)));
        }
        return areas;
    }

    private static boolean inZone(Point p, Map<String, String> zone) {
        if (!same(p.province(), zone.get("province")) || !same(p.ville(), zone.get("ville"))) return false;
        if (!listContains(zone.get("commune"), p.commune())) return false;
        String quartiers = zone.get("quartier");
        return quartiers == null || quartiers.isBlank() || listContains(quartiers, p.quartier());
    }

    private static boolean listContains(String commaList, String value) {
        if (commaList == null || commaList.isBlank()) return true;
        for (String item : commaList.split(",")) {
            if (same(item, value)) return true;
        }
        return false;
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && key(a).equals(key(b));
    }

    private static String key(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    // Andrew (chaîne monotone) : anneau fermé dans le sens trigonométrique, null si < 3 points.
    private static double[][] convexHull(List<double[]> input) {
        List<double[]> pts = new ArrayList<>(input);
        pts.sort(Comparator.<double[]>comparingDouble(p -> p[0]).thenComparingDouble(p -> p[1]));
        List<double[]> distinct = new ArrayList<>();
        for (double[] p : pts) {
            if (distinct.isEmpty() || distinct.get(distinct.size() - 1)[0] != p[0] || distinct.get(distinct.size() - 1)[1] != p[1]) {
                distinct.add(p);
            }
        }
        if (distinct.size() < 3) return null;
        List<double[]> hull = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) {
            int start = hull.size();
            for (int idx = 0; idx < distinct.size(); idx++) {
                double[] p = distinct.get(pass == 0 ? idx : distinct.size() - 1 - idx);
                while (hull.size() >= start + 2 && cross(hull.get(hull.size() - 2), hull.get(hull.size() - 1), p) <= 0) {
                    hull.remove(hull.size() - 1);
                }
                hull.add(p);
            }
            hull.remove(hull.size() - 1);
        }
        if (hull.size() < 3) return null;
        hull.add(hull.get(0));
        return hull.toArray(new double[0][]);
    }

    private static double cross(double[] o, double[] a, double[] b) {
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
    }
}
