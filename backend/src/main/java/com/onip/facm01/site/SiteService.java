package com.onip.facm01.site;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.agent.Identifiers;
import com.onip.facm01.agent.TeamScope;
import com.onip.facm01.household.dto.SyncRejection;
import com.onip.facm01.household.dto.SyncResponse;
import com.onip.facm01.site.dto.SiteDto;
import com.onip.facm01.site.dto.SiteEditForm;
import com.onip.facm01.site.dto.SiteSyncItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class SiteService {

    private final SiteRepository siteRepository;
    private final SiteQuestionnaire questionnaire;
    private final TeamScope teamScope;

    static final String EDIT_REFUSAL = "Vous n'avez pas le droit de modifier cette fiche de repérage.";

    public SiteService(SiteRepository siteRepository, SiteQuestionnaire questionnaire, TeamScope teamScope) {
        this.teamScope = teamScope;
        this.siteRepository = siteRepository;
        this.questionnaire = questionnaire;
    }

    // Le repérage de site est réservé au CHEF_EQUIPE (et aux rôles admin-tier/superviseur) — un
    // AGENT n'a accès qu'à l'adressage des ménages, cf. HomeScreen côté Android qui ne lui
    // affiche même pas l'écran. Vérifié aussi côté serveur : une ancienne version de l'app, ou un
    // appel direct à l'API, ne doit pas pouvoir contourner cette restriction.
    @Transactional
    public SyncResponse sync(List<SiteSyncItem> items, Agent agent) {
        if (agent != null && agent.getRole() == AgentRole.AGENT) {
            List<SyncRejection> rejected = items.stream()
                    .map(item -> new SyncRejection(item.id(), "Les agents n'ont pas accès au repérage de site."))
                    .toList();
            return new SyncResponse(List.of(), rejected);
        }
        String refusal = agent == null ? null : agent.syncRefusal();
        if (refusal != null) {
            // Compte bloqué ou sans zone : refus sans perte, l'app garde les fiches et les renverra.
            return new SyncResponse(List.of(), items.stream()
                    .map(item -> new SyncRejection(item.id(), refusal))
                    .toList());
        }

        List<UUID> accepted = new ArrayList<>();
        List<SyncRejection> rejected = new ArrayList<>();

        for (SiteSyncItem item : items) {
            try {
                upsert(item, agent);
                accepted.add(item.id());
            } catch (Exception e) {
                rejected.add(new SyncRejection(item.id(), e.getMessage()));
            }
        }

        return new SyncResponse(accepted, rejected);
    }

    private void upsert(SiteSyncItem item, Agent agent) {
        Site site = siteRepository.findById(item.id()).orElse(null);
        Instant now = Instant.now();

        if (site == null) {
            site = new Site(item.id());
            site.setCreatedAt(item.createdAt() != null ? item.createdAt() : now);
            site.setAgent(agent);
        } else if (site.getUpdatedAt() != null && item.updatedAt() != null
                && !item.updatedAt().isAfter(site.getUpdatedAt())) {
            // Version reçue pas plus récente que celle déjà stockée : on acquitte sans écraser
            // (même principe que HouseholdService.upsert).
            site.setSyncedAt(now);
            siteRepository.save(site);
            return;
        }

        site.setProvince(item.province());
        site.setVille(item.ville());
        site.setCommune(item.commune());
        site.setQuartierGroupement(item.quartierGroupement());
        site.setVillageAvenueRue(item.villageAvenueRue());
        site.setNomSite(item.nomSite());
        site.setNumeroTelephone(item.numeroTelephone());
        site.setSerieTelephoneGps(item.serieTelephoneGps());
        site.setLatitude(item.latitude());
        site.setLongitude(item.longitude());
        site.setAltitude(item.altitude());
        site.setGpsPrecision(item.gpsPrecision());
        site.setTypeSite(item.typeSite());
        site.setTypeSiteAutre(item.typeSiteAutre());
        site.setProprieteStatut(item.proprieteStatut());
        site.setOptionOccupation(item.optionOccupation());
        site.setDisponibiliteImmediate(item.disponibiliteImmediate());
        site.setDelaiEstime(item.delaiEstime());
        site.setProprietaireNomContact(item.proprietaireNomContact());
        site.setTypeInfrastructure(item.typeInfrastructure());
        site.setTypeInfrastructureAutre(item.typeInfrastructureAutre());
        site.setSuperficieBatimentM2(item.superficieBatimentM2());
        site.setSuperficieTerrainM2(item.superficieTerrainM2());
        site.setNombrePieces(item.nombrePieces());
        site.setEtatBatiment(item.etatBatiment());
        site.setEtatBatimentObservations(item.etatBatimentObservations());
        site.setAccesRoutier(item.accesRoutier());
        site.setRaccordeSnel(item.raccordeSnel());
        site.setStabiliteSnel(item.stabiliteSnel());
        site.setGroupeElectrogeneSolaire(item.groupeElectrogeneSolaire());
        site.setNonElectrifie(item.nonElectrifie());
        site.setRegideso(item.regideso());
        site.setSanitaires(item.sanitaires());
        site.setConnectiviteInternet(item.connectiviteInternet());
        site.setReseauxDisponibles(item.reseauxDisponibles());
        site.setClotureSecurise(item.clotureSecurise());
        site.setProximitePolice(item.proximitePolice());
        site.setDistancePoliceMetres(item.distancePoliceMetres());
        site.setAvisGlobal(item.avisGlobal());
        site.setTravauxAmenagement(item.travauxAmenagement());
        site.setMotifDefavorable(item.motifDefavorable());
        site.setObservationsParticulieres(item.observationsParticulieres());
        site.setNomSignatureEnqueteur(item.nomSignatureEnqueteur());
        site.setDateEvaluation(item.dateEvaluation());
        questionnaire.applySync(site, item.questionnaire());
        // Date d'évaluation absente (non saisie, ou impossible et donc ignorée, cf. DateSaisie) :
        // on prend le jour où la fiche a été créée sur le téléphone, heure de Kinshasa.
        if (site.getDateEvaluation() == null && site.getCreatedAt() != null) {
            site.setDateEvaluation(site.getCreatedAt().atZone(com.onip.facm01.dashboard.DashboardService.ZONE).toLocalDate());
        }
        site.setUpdatedAt(item.updatedAt() != null ? item.updatedAt() : now);
        site.setSyncedAt(now);

        siteRepository.save(site);
    }

    // Filtres de lieu du tableau Repérage : null/vide = pas de filtre.
    public record PlaceFilter(String province, String ville, String commune, String quartier) {
        public static final PlaceFilter NONE = new PlaceFilter(null, null, null, null);
    }

    // Tableau de bord (ADMIN/SUPER_ADMIN/SUPERVISEUR, cf. SecurityConfig) : toutes les fiches,
    // sans scope agent, avec recherche et filtres de lieu — même principe que
    // HouseholdService.searchAdmin. agentIds : seulement les fiches de ces comptes (null = toutes).
    @Transactional(readOnly = true)
    public Page<SiteDto> listAdmin(String search, PlaceFilter place, boolean archived, boolean incompletes,
                                   List<UUID> agentIds, Pageable pageable) {
        PlaceFilter p = place == null ? PlaceFilter.NONE : place;
        return siteRepository.searchAdmin(Identifiers.searchTerm(search),
                        orEmpty(p.province()), orEmpty(p.ville()), orEmpty(p.commune()), orEmpty(p.quartier()),
                        archived, incompletes,
                        agentIds != null,
                        agentIds == null || agentIds.isEmpty() ? List.of(new UUID(0, 0)) : agentIds,
                        pageable)
                .map(SiteDto::from);
    }

    // Valeurs proposées par les filtres Province / Ville / Commune / Quartier du tableau Repérage.
    @Transactional(readOnly = true)
    public java.util.Map<String, List<String>> placeOptions(PlaceFilter place, boolean archived) {
        PlaceFilter p = place == null ? PlaceFilter.NONE : place;
        return java.util.Map.of(
                "provinces", siteRepository.distinctProvinces(archived),
                "villes", siteRepository.distinctVilles(archived, orEmpty(p.province())),
                "communes", siteRepository.distinctCommunes(archived, orEmpty(p.province()), orEmpty(p.ville())),
                "quartiers", siteRepository.distinctQuartiers(archived, orEmpty(p.province()), orEmpty(p.ville()), orEmpty(p.commune())));
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    // Points GPS des fiches de repérage pour la carte du tableau de bord, restreints aux mêmes
    // filtres de lieu (province/ville/commune) que les ménages quand ils sont renseignés.
    @Transactional(readOnly = true)
    public List<SiteMapPoint> mapPoints(String province, String ville, String commune) {
        return siteRepository.findByArchivedFalseAndLatitudeIsNotNullAndLongitudeIsNotNull().stream()
                .filter(s -> matches(province, s.getProvince())
                        && matches(ville, s.getVille())
                        && matches(commune, s.getCommune()))
                .map(s -> new SiteMapPoint(
                        s.getId(),
                        s.getLatitude(),
                        s.getLongitude(),
                        s.getNomSite(),
                        s.getProvince(),
                        Stream.of(s.getCommune(), s.getVille())
                                .filter(v -> v != null && !v.isBlank())
                                .collect(Collectors.joining(", "))))
                .toList();
    }

    private static boolean matches(String filter, String value) {
        return filter == null || filter.isBlank() || filter.equalsIgnoreCase(value);
    }

    public record SiteMapPoint(UUID id, double latitude, double longitude, String nomSite, String province, String lieu) {
    }

    // Actions du tableau de bord (rôles vérifiés par SecurityConfig). Validation et retrait ne
    // touchent que des colonnes que la tablette n'envoie jamais ; la modification avance
    // updatedAt pour qu'une version plus ancienne renvoyée ensuite par la tablette ne l'écrase pas
    // (cf. upsert ci-dessus).

    @Transactional
    public void validate(UUID id) {
        Site site = find(id);
        site.setValidation(SiteValidation.VALIDE);
        siteRepository.save(site);
    }

    // Rejet = statut REJETE + retrait (même principe que le rejet d'un ménage) : la fiche reste
    // consultable dans les fiches retirées et peut être restaurée.
    @Transactional
    public void reject(UUID id) {
        Site site = find(id);
        site.setValidation(SiteValidation.REJETE);
        site.setArchived(true);
        site.setArchivedAt(Instant.now());
        siteRepository.save(site);
    }

    @Transactional
    public void archive(UUID id) {
        Site site = find(id);
        site.setArchived(true);
        site.setArchivedAt(Instant.now());
        siteRepository.save(site);
    }

    // Une fiche rejetée puis restaurée repasse en attente de décision.
    @Transactional
    public void restore(UUID id) {
        Site site = find(id);
        site.setArchived(false);
        site.setArchivedAt(null);
        if (site.getValidation() == SiteValidation.REJETE) {
            site.setValidation(SiteValidation.EN_ATTENTE);
        }
        siteRepository.save(site);
    }

    // Identification et GPS par le formulaire classique, tout le reste par le questionnaire
    // (answers : toutes les clés du questionnaire, une clé vide efface la réponse).
    @Transactional
    public void updateFromDashboard(UUID id, SiteEditForm form, Map<String, String> answers, Agent author) {
        Site site = find(id);
        if (!teamScope.canEdit(author, SiteDto.from(site))) {
            throw new IllegalArgumentException(EDIT_REFUSAL);
        }
        form.applyTo(site);
        questionnaire.apply(site, answers);
        site.setUpdatedAt(Instant.now());
        siteRepository.save(site);
    }

    @Transactional(readOnly = true)
    public List<SiteQuestionnaire.SectionView> questionnaireView(UUID id) {
        return questionnaire.view(find(id));
    }

    @Transactional(readOnly = true)
    public Map<String, String> questionnaireAnswers(UUID id) {
        return questionnaire.answers(find(id));
    }

    private Site find(UUID id) {
        return siteRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Fiche de repérage introuvable : " + id));
    }

    @Transactional(readOnly = true)
    public SiteDto get(UUID id) {
        return SiteDto.from(siteRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Fiche de repérage introuvable : " + id)));
    }

    // Même principe que HouseholdService.list/get/delete : un agent ne voit/modifie que ses
    // propres fiches, un admin-tier voit tout.

    @Transactional(readOnly = true)
    public Page<SiteDto> list(Pageable pageable, Agent currentAgent) {
        Page<Site> page = currentAgent.getRole().canSeeAllRecords()
                ? siteRepository.findAll(pageable)
                : siteRepository.findByAgent_Id(currentAgent.getId(), pageable);
        return page.map(SiteDto::from);
    }

    @Transactional(readOnly = true)
    public SiteDto get(UUID id, Agent currentAgent) {
        Site site = siteRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Fiche de repérage introuvable : " + id));
        requireAccess(site, currentAgent);
        return SiteDto.from(site);
    }

    @Transactional
    public void delete(UUID id, Agent currentAgent) {
        Site site = siteRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Fiche de repérage introuvable : " + id));
        requireAccess(site, currentAgent);
        siteRepository.deleteById(id);
    }

    private void requireAccess(Site site, Agent currentAgent) {
        if (!currentAgent.getRole().canSeeAllRecords()
                && (site.getAgent() == null || !site.getAgent().getId().equals(currentAgent.getId()))) {
            throw new IllegalArgumentException("Fiche de repérage introuvable : " + site.getId());
        }
    }
}
