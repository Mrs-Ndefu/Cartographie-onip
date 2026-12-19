package com.onip.facm01.household;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Filtres du tableau de bord des ménages. Tous optionnels : null ou vide = pas de filtre.
// quartier : quartier/groupement de l'adresse (référentiel « Subdivision ADM-RDC »).
// communes : les communes d'une zone choisie (le ménage doit être dans l'une d'elles).
// statut vaut "complet", "incomplet" (tout sauf complet) ou vide.
public record HouseholdFilter(
        String search,
        String province,
        String ville,
        String commune,
        String quartier,
        List<String> communes,
        // quartiers de la zone choisie (vide/null = toute la commune)
        List<String> quartiers,
        String statut,
        Instant dateFrom,
        Instant dateTo,
        // true = seulement les ménages dont la précision GPS dépasse GPS_PRECISION_CIBLE (ou
        // n'est pas connue) : à contrôler, le point risque d'être sur une parcelle voisine.
        boolean gpsImprecis,
        // seulement les ménages de ces agents (équipe d'un superviseur) ; null = tous
        List<UUID> agentIds) {

    // Précision GPS visée sur le terrain (mètres), même valeur que dans l'application mobile.
    public static final double GPS_PRECISION_CIBLE = 3.0;

    // Un filtre géographique est actif : la carte doit alors zoomer sur les ménages trouvés.
    public boolean hasPlaceFilter() {
        return notBlank(province) || notBlank(ville) || notBlank(commune) || notBlank(quartier)
                || (communes != null && !communes.isEmpty());
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
