package com.onip.facm01.site.dto;

import com.onip.facm01.site.AccesRoutier;
import com.onip.facm01.site.AvisGlobal;
import com.onip.facm01.site.ConnectiviteInternet;
import com.onip.facm01.site.EtatBatiment;
import com.onip.facm01.site.OptionOccupation;
import com.onip.facm01.site.ProprieteStatut;
import com.onip.facm01.site.Site;
import com.onip.facm01.site.SiteValidation;
import com.onip.facm01.site.StabiliteSnel;
import com.onip.facm01.site.TypeInfrastructure;
import com.onip.facm01.site.TypeSite;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public record SiteDto(
        UUID id,
        String province,
        String ville,
        String commune,
        String quartierGroupement,
        String villageAvenueRue,
        String nomSite,
        String numeroTelephone,
        String serieTelephoneGps,
        Double latitude,
        Double longitude,
        Double altitude,
        Double gpsPrecision,
        TypeSite typeSite,
        String typeSiteAutre,
        ProprieteStatut proprieteStatut,
        OptionOccupation optionOccupation,
        Boolean disponibiliteImmediate,
        String delaiEstime,
        String proprietaireNomContact,
        TypeInfrastructure typeInfrastructure,
        String typeInfrastructureAutre,
        Double superficieBatimentM2,
        Double superficieTerrainM2,
        Integer nombrePieces,
        EtatBatiment etatBatiment,
        String etatBatimentObservations,
        AccesRoutier accesRoutier,
        Boolean raccordeSnel,
        StabiliteSnel stabiliteSnel,
        Boolean groupeElectrogeneSolaire,
        Boolean nonElectrifie,
        Boolean regideso,
        Boolean sanitaires,
        ConnectiviteInternet connectiviteInternet,
        String reseauxDisponibles,
        Boolean clotureSecurise,
        Boolean proximitePolice,
        Integer distancePoliceMetres,
        AvisGlobal avisGlobal,
        String travauxAmenagement,
        String motifDefavorable,
        String observationsParticulieres,
        String nomSignatureEnqueteur,
        LocalDate dateEvaluation,
        String agentUsername,
        String agentMatricule,
        Instant createdAt,
        Instant updatedAt,
        Instant syncedAt,
        SiteValidation validation,
        boolean archived,
        Instant archivedAt,
        List<String> champsManquants,
        UUID agentId,
        // Colonne « Agent » : nom (ou identifiant), et e-mail s'il est différent.
        String agentName,
        String agentEmail) {

    // Fiche à signaler : active, sans décision de l'ADMIN/SUPERVISEUR, et incomplète.
    // Statut de visite affiché au tableau de bord : « Visité complet » quand tous les champs
    // obligatoires sont renseignés (cf. Site.champsManquants), sinon « Visité incomplet ».
    public boolean visiteComplete() {
        return champsManquants.isEmpty();
    }

    public boolean enAttenteIncomplete() {
        return !archived && validation == SiteValidation.EN_ATTENTE && !champsManquants.isEmpty();
    }

    public static SiteDto from(Site s) {
        return new SiteDto(
                s.getId(), s.getProvince(), s.getVille(), s.getCommune(), s.getQuartierGroupement(),
                s.getVillageAvenueRue(), s.getNomSite(), s.getNumeroTelephone(), s.getSerieTelephoneGps(),
                s.getLatitude(), s.getLongitude(), s.getAltitude(), s.getGpsPrecision(),
                s.getTypeSite(), s.getTypeSiteAutre(),
                s.getProprieteStatut(), s.getOptionOccupation(), s.getDisponibiliteImmediate(),
                s.getDelaiEstime(), s.getProprietaireNomContact(),
                s.getTypeInfrastructure(), s.getTypeInfrastructureAutre(), s.getSuperficieBatimentM2(),
                s.getSuperficieTerrainM2(), s.getNombrePieces(), s.getEtatBatiment(), s.getEtatBatimentObservations(),
                s.getAccesRoutier(), s.getRaccordeSnel(), s.getStabiliteSnel(), s.getGroupeElectrogeneSolaire(),
                s.getNonElectrifie(), s.getRegideso(), s.getSanitaires(), s.getConnectiviteInternet(),
                s.getReseauxDisponibles(), s.getClotureSecurise(), s.getProximitePolice(), s.getDistancePoliceMetres(),
                s.getAvisGlobal(), s.getTravauxAmenagement(), s.getMotifDefavorable(), s.getObservationsParticulieres(),
                s.getNomSignatureEnqueteur(), s.getDateEvaluation(),
                Optional.ofNullable(s.getAgent()).map(a -> a.getUsername()).orElse(null),
                Optional.ofNullable(s.getAgent()).map(a -> a.getMatricule()).orElse(null),
                s.getCreatedAt(), s.getUpdatedAt(), s.getSyncedAt(),
                s.getValidation(), s.isArchived(), s.getArchivedAt(), s.champsManquants(),
                Optional.ofNullable(s.getAgent()).map(a -> a.getId()).orElse(null),
                Optional.ofNullable(s.getAgent()).map(a -> a.displayName()).orElse(null),
                Optional.ofNullable(s.getAgent()).map(a -> a.displayEmail()).orElse(null));
    }
}
