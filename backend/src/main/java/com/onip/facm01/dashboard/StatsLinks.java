package com.onip.facm01.dashboard;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Liens de la page Statistiques qui gardent les filtres en cours (zone, statut, période) quand on
 * change de lieu (fil d'Ariane, tableau, classement des quartiers) ou qu'on exporte.
 */
public record StatsLinks(String zoneId, String statut, String dateFrom, String dateTo) {

    public String place(String province, String ville, String commune) {
        return url("/dashboard/stats", province, ville, commune, null, true);
    }

    public String quartier(String province, String ville, String commune, String quartier) {
        return url("/dashboard/stats", province, ville, commune, quartier, true);
    }

    /** Page [page] de la liste des foyers du lieu, filtres et recherche gardés, ouverte sur la liste. */
    public String foyersPage(String province, String ville, String commune, String quartier,
                             GeoStatsService.ListeFiltres liste, int page) {
        List<String> extra = new ArrayList<>();
        add(extra, "search", liste.search());
        add(extra, "agent", liste.agent());
        add(extra, "gps", liste.gps());
        extra.add("foyersPage=" + page);
        String url = url("/dashboard/stats", province, ville, commune, quartier, true);
        return url + (url.contains("?") ? "&" : "?") + String.join("&", extra) + "#foyers";
    }

    /** Export de la liste des foyers : mêmes filtres et même recherche que la liste affichée. */
    public String foyersExport(String province, String ville, String commune, String quartier,
                               GeoStatsService.ListeFiltres liste) {
        String url = url("/dashboard/stats/foyers.csv", province, ville, commune, quartier, true);
        List<String> extra = new ArrayList<>();
        add(extra, "search", liste.search());
        add(extra, "agent", liste.agent());
        add(extra, "gps", liste.gps());
        return extra.isEmpty() ? url : url + (url.contains("?") ? "&" : "?") + String.join("&", extra);
    }

    /** Liste des foyers du lieu limitée à un statut (cadres complets / incomplets), ouverte sur la liste. */
    public String foyersStatut(String province, String ville, String commune, String quartier, String statut) {
        StatsLinks avecStatut = new StatsLinks(zoneId, statut, dateFrom, dateTo);
        // Une zone choisie définit le lieu : on la garde telle quelle.
        String url = zoneId != null && !zoneId.isBlank()
                ? avecStatut.url("/dashboard/stats", null, null, null, quartier, true)
                : avecStatut.url("/dashboard/stats", province, ville, commune, quartier, true);
        return url + "#foyers";
    }

    /** Même lien, mais vers le tableau des foyers du tableau de bord (rôles qui l'ont déjà). */
    public String tableauDeBord(String province, String ville, String commune, String quartier, String statut) {
        StatsLinks avecStatut = new StatsLinks(zoneId, statut, dateFrom, dateTo);
        String url = zoneId != null && !zoneId.isBlank()
                ? avecStatut.url("/dashboard", null, null, null, quartier, true)
                : avecStatut.url("/dashboard", province, ville, commune, quartier, true);
        return url + "#menages";
    }

    public String export(String path, String province, String ville, String commune, String quartier) {
        return url(path, province, ville, commune, quartier, true);
    }

    private String url(String path, String province, String ville, String commune, String quartier, boolean keepFilters) {
        List<String> params = new ArrayList<>();
        add(params, "province", province);
        add(params, "ville", ville);
        add(params, "commune", commune);
        add(params, "quartier", quartier);
        if (keepFilters) {
            // Une zone impose son lieu : on ne la garde que tant qu'on ne choisit pas un autre lieu.
            if (province == null) {
                add(params, "zoneId", zoneId);
            }
            add(params, "statut", statut);
            add(params, "dateFrom", dateFrom);
            add(params, "dateTo", dateTo);
        }
        return params.isEmpty() ? path : path + "?" + String.join("&", params);
    }

    private static void add(List<String> params, String name, String value) {
        if (value != null && !value.isBlank()) {
            params.add(name + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8));
        }
    }
}
