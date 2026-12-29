package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.TeamScope;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.household.DrcLocations;
import com.onip.facm01.household.HouseholdFilter;
import com.onip.facm01.household.HouseholdPhoto;
import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdService;
import com.onip.facm01.household.HouseholdStatus;
import com.onip.facm01.household.Sexe;
import com.onip.facm01.household.dto.HouseholdDto;
import com.onip.facm01.household.dto.HouseholdEditForm;
import com.onip.facm01.site.SiteService;
import com.onip.facm01.zone.Zone;
import com.onip.facm01.zone.ZoneService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Controller
public class DashboardController {

    private final HouseholdRepository householdRepository;
    private final HouseholdService householdService;
    private final DashboardService dashboardService;
    private final AgentRepository agentRepository;
    private final ZoneService zoneService;
    private final DemographicsService demographicsService;
    private final SiteService siteService;
    private final GeoStatsService geoStatsService;
    private final TeamScope teamScope;
    private final SupervisionService supervisionService;

    public DashboardController(
            HouseholdRepository householdRepository,
            HouseholdService householdService,
            DashboardService dashboardService,
            AgentRepository agentRepository,
            ZoneService zoneService,
            DemographicsService demographicsService,
            SiteService siteService,
            GeoStatsService geoStatsService,
            TeamScope teamScope,
            SupervisionService supervisionService) {
        this.teamScope = teamScope;
        this.supervisionService = supervisionService;
        this.siteService = siteService;
        this.geoStatsService = geoStatsService;
        this.householdRepository = householdRepository;
        this.householdService = householdService;
        this.dashboardService = dashboardService;
        this.agentRepository = agentRepository;
        this.zoneService = zoneService;
        this.demographicsService = demographicsService;
    }

    @GetMapping("/")
    public String root() {
        return "redirect:/dashboard/accueil";
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/dashboard")
    public String dashboard(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String province,
            @RequestParam(required = false) String ville,
            @RequestParam(required = false) String commune,
            @RequestParam(required = false) String quartier,
            @RequestParam(required = false) String statut,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String gps,
            Authentication authentication,
            Model model) {
        // Par défaut (aucun statut choisi explicitement), le tableau ne montre que les ménages
        // "complet" : un ménage incomplet reste caché tant qu'un ADMIN/SUPERVISEUR ne l'a pas
        // validé (cf. countIncomplet ci-dessous et le bandeau de notification dans dashboard.html).
        // Choisir "Tous" dans le filtre (valeur vide) redonne la vue complète.
        // La carte, elle, montre tous les ménages (complets et incomplets, ces derniers en point
        // creux) tant qu'aucun statut n'est choisi : un ménage incomplet a déjà son relevé GPS et
        // doit se voir. Un statut choisi à la main s'applique à la carte comme au tableau.
        boolean statutChoisi = statut != null;
        if (statut == null) {
            statut = "complet";
        }
        boolean gpsImprecis = "imprecis".equals(gps);
        // Un SUPERVISEUR ne voit, parmi les incomplets, que ceux de son équipe (cf. TeamScope).
        List<UUID> scope = teamScope.incompleteScope(authentication.getName());
        HouseholdFilter filter = filter(search, province, ville, commune, quartier, statut, zoneId, dateFrom, dateTo, gpsImprecis,
                "incomplet".equals(statut) ? scope : null);
        HouseholdFilter mapFilter = statutChoisi ? filter
                : filter(search, province, ville, commune, quartier, "", zoneId, dateFrom, dateTo, gpsImprecis, null);
        Page<HouseholdDto> households = householdService.searchAdmin(
                filter, false, PageRequest.of(page, 20, Sort.by(Sort.Direction.DESC, "updatedAt")));

        addCurrentAgent(authentication, model);

        model.addAttribute("households", households.getContent());
        model.addAttribute("page", households);
        model.addAttribute("search", search);
        model.addAttribute("province", province);
        model.addAttribute("ville", ville);
        model.addAttribute("commune", commune);
        model.addAttribute("quartier", quartier);
        model.addAttribute("statut", statut);
        model.addAttribute("zoneId", zoneId);
        model.addAttribute("dateFrom", dateFrom);
        model.addAttribute("dateTo", dateTo);
        model.addAttribute("gps", gpsImprecis ? "imprecis" : null);
        model.addAttribute("gpsCible", (int) HouseholdFilter.GPS_PRECISION_CIBLE);
        model.addAttribute("provinces", householdService.distinctProvinces());
        model.addAttribute("villes", householdService.distinctVilles(province, commune));
        model.addAttribute("communes", householdService.distinctCommunes(province, ville));
        model.addAttribute("quartiers", householdService.distinctQuartiers(province, ville, commune));
        model.addAttribute("zones", zoneService.list());

        // Carte : tous les ménages filtrés (pas seulement la page), et zoom sur eux dès qu'un
        // filtre géographique (province, ville, commune ou zone) est choisi.
        model.addAttribute("mapPoints", householdService.mapPoints(mapFilter));
        model.addAttribute("zoomToPoints", filter.hasPlaceFilter());
        // Sites de repérage, affichés sur la même carte (couche distincte, filtrable côté page).
        model.addAttribute("sitePoints", siteService.mapPoints(province, ville, commune));

        // Cloche : tous les incomplets à traiter, quels que soient les filtres.
        model.addAttribute("countIncomplet", teamScope.countIncompleteHouseholds(scope));
        model.addAttribute("countSitesIncomplets", teamScope.countIncompleteSites(scope));

        // Chiffres du haut de la page (total, population, complets, incomplets, retirés, jour,
        // mois, année, graphique mensuel) : mêmes filtres de lieu, de zone et de période que le
        // tableau. Le statut ne s'y applique pas (complets et incomplets restent tous deux visibles).
        Zone zone = zoneId == null ? null : zoneService.find(zoneId).orElse(null);
        String[] lieu = resolvePlace(province, ville, commune);
        GeoStatsService.Criteria criteria = statsCriteria(lieu[0], lieu[1], lieu[2], quartier, "", zone, dateFrom, dateTo);
        model.addAttribute("resume", geoStatsService.summary(criteria, scope));
        // Raccourcis des tuiles (Aujourd'hui / Ce mois-ci / Cette année) vers le tableau filtré.
        LocalDate jour = LocalDate.now(DashboardService.ZONE);
        model.addAttribute("jour", jour.toString());
        model.addAttribute("debutMois", jour.withDayOfMonth(1).toString());
        model.addAttribute("debutAnnee", jour.withDayOfYear(1).toString());
        model.addAttribute("filtered", zone != null || criteria.province() != null || criteria.commune() != null
                || dateFrom != null || dateTo != null);

        return "dashboard";
    }

    // Page de la DIRECTION_GENERALE (accessible aussi aux autres rôles du tableau de bord) :
    // statistiques par lieu, classement des quartiers, carte et population. Les filtres en haut de
    // la page (zone, province, ville, commune, quartier, statut, période d'enregistrement)
    // s'appliquent à toute la page, avec les mêmes règles que le tableau de bord.
    @GetMapping("/dashboard/stats")
    public String stats(
            @RequestParam(required = false) String sexe,
            @RequestParam(required = false) String age,
            @RequestParam(required = false) String province,
            @RequestParam(required = false) String ville,
            @RequestParam(required = false) String commune,
            @RequestParam(required = false) String quartier,
            @RequestParam(required = false) String statut,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(defaultValue = "0") int foyersPage,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String agent,
            @RequestParam(required = false) String gps,
            Authentication authentication,
            Model model) {
        addCurrentAgent(authentication, model);
        // Direction générale et DGA Finances : liste des foyers juste après la qualité des fiches,
        // graphique « Foyers par province » en bas de la page (cf. stats.html).
        model.addAttribute("vueDirection", authentication.getAuthorities().stream().map(Object::toString)
                .anyMatch(r -> r.equals("ROLE_DIRECTION_GENERALE") || r.equals("ROLE_DGA_FINANCES")
                        || r.equals("ROLE_GESTIONNAIRE_RH") || r.equals("ROLE_DGA_TECH")));
        // Super admins, administrateur, super-superviseur et superviseur : ils ont déjà la page Foyers
        // (cadres Total foyers / Population, liste des foyers, carte) ; la page Statistiques ne reprend
        // pas ces blocs et les cadres complets / incomplets mènent à la page Foyers.
        boolean sansDoublons = authentication.getAuthorities().stream().map(Object::toString)
                .anyMatch(r -> r.equals("ROLE_SUPER_ADMIN") || r.equals("ROLE_ADMIN") || r.equals("ROLE_SUPER_SUPERVISEUR")
                        || r.equals("ROLE_SUPERVISEUR"));
        model.addAttribute("sansDoublons", sansDoublons);
        // Super-superviseur : vue « supervision » (suivi des opérations) en tête de page.
        if (authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_SUPER_SUPERVISEUR"))) {
            agentRepository.findByUsername(authentication.getName())
                    .ifPresent(v -> model.addAttribute("supervision", supervisionService.supervision(v)));
        }
        Zone zone = zoneId == null ? null : zoneService.find(zoneId).orElse(null);
        String[] lieu = resolvePlace(province, ville, commune);
        GeoStatsService.Criteria criteria = statsCriteria(lieu[0], lieu[1], lieu[2], quartier, statut, zone, dateFrom, dateTo);
        GeoStatsService.GeoStats geo = geoStatsService.stats(criteria);
        model.addAttribute("geo", geo);
        model.addAttribute("criteria", criteria);
        // Liste des foyers du lieu (mêmes filtres), 50 par page, avec lien vers chaque fiche.
        GeoStatsService.ListeFiltres liste = GeoStatsService.ListeFiltres.of(search, agent, gps);
        if (!sansDoublons) {
            model.addAttribute("foyers", geoStatsService.foyers(criteria, liste, foyersPage));
            model.addAttribute("liste", liste);
            model.addAttribute("agentsFoyers", geoStatsService.agentsAvecFoyers());
        }
        // Cloche de notification (fragments/notif-bell.html), aussi pour la Direction générale.
        List<UUID> scope = teamScope.incompleteScope(authentication.getName());
        model.addAttribute("countIncomplet", teamScope.countIncompleteHouseholds(scope));
        model.addAttribute("countSitesIncomplets", teamScope.countIncompleteSites(scope));
        // Chiffres du haut de la page (total foyers, population, complets, incomplets, jour, mois,
        // année) : selon tous les filtres de la page.
        model.addAttribute("resume", geoStatsService.summary(criteria, scope));
        // Nom du lieu dans les titres : la zone choisie, sinon le lieu (RDC, province, ville...).
        model.addAttribute("placeLabel", zone != null ? zone.getName() : geo.place());
        model.addAttribute("links", new StatsLinks(zone == null ? null : zone.getId().toString(), criteria.statut(),
                dateFrom == null ? null : dateFrom.toString(), dateTo == null ? null : dateTo.toString()));
        // Statistiques démographiques, filtrables en plus par sexe et par âge (mineurs / majeurs).
        model.addAttribute("demo", demographicsService.demographics(sexe, age, criteria));
        model.addAttribute("sexe", sexe);
        model.addAttribute("age", age);
        model.addAttribute("majorite", DemographicsService.MAJORITE);

        // Carte des foyers et des sites (la même que celle du tableau de bord), mêmes filtres. La
        // Direction générale voit les foyers comme les autres rôles (code, chef, fiche en lecture).
        boolean anonymous = false;
        HouseholdFilter mapFilter = filter("", criteria.province(), criteria.ville(), criteria.commune(),
                criteria.quartier(), criteria.statut(), zone == null ? null : zone.getId(), dateFrom, dateTo);
        List<HouseholdService.MapPoint> points = sansDoublons ? List.of() : householdService.mapPoints(mapFilter);
        if (anonymous) {
            points = points.stream()
                    .map(p -> new HouseholdService.MapPoint(p.latitude(), p.longitude(), null, p.province(), "", p.complet(),
                            null, p.parcelle(), ""))
                    .toList();
        }
        model.addAttribute("mapPoints", points);
        model.addAttribute("sitePoints", sansDoublons ? List.of()
                : siteService.mapPoints(criteria.province(), criteria.ville(), criteria.commune()));
        model.addAttribute("zoomToPoints", criteria.province() != null);
        model.addAttribute("mapAnonymous", anonymous);

        // Listes des filtres (valeurs présentes en base), comme sur le tableau de bord.
        String p = criteria.province() == null ? "" : criteria.province();
        String v = criteria.ville() == null ? "" : criteria.ville();
        String c = criteria.commune() == null ? "" : criteria.commune();
        model.addAttribute("provinces", householdService.distinctProvinces());
        model.addAttribute("villes", householdService.distinctVilles(p, ""));
        model.addAttribute("communes", householdService.distinctCommunes(p, v));
        model.addAttribute("quartiers", c.isEmpty() ? List.of() : householdService.distinctQuartiers(p, v, c));
        model.addAttribute("zones", zoneService.list());
        model.addAttribute("zoneId", zone == null ? null : zone.getId());
        model.addAttribute("statut", criteria.statut());
        model.addAttribute("dateFrom", dateFrom);
        model.addAttribute("dateTo", dateTo);
        model.addAttribute("filtered", zone != null || criteria.province() != null || !criteria.statut().isEmpty()
                || dateFrom != null || dateTo != null);
        return "stats";
    }

    // Lieu choisi dans les filtres : une commune (ou une ville) choisie sans sa province ou sa ville
    // les retrouve d'après les foyers enregistrés, pour filtrer sans passer par chaque niveau.
    private String[] resolvePlace(String province, String ville, String commune) {
        boolean noProvince = province == null || province.isBlank();
        boolean noVille = ville == null || ville.isBlank();
        boolean hasCommune = commune != null && !commune.isBlank();
        if ((noProvince || (noVille && hasCommune)) && (hasCommune || !noVille)) {
            String[] parents = geoStatsService.parents(ville, commune);
            if (parents != null) {
                return new String[]{parents[0], noVille && hasCommune ? parents[1] : ville, commune};
            }
        }
        return new String[]{province, ville, commune};
    }

    // Filtres de la page Statistiques ; une zone impose sa province et sa ville et limite à ses
    // communes et quartiers (même règle que le tableau de bord).
    private static GeoStatsService.Criteria statsCriteria(String province, String ville, String commune, String quartier,
                                                          String statut, Zone zone, LocalDate dateFrom, LocalDate dateTo) {
        if (zone != null) {
            return GeoStatsService.Criteria.of(zone.getProvince(), zone.getVille(), null, null,
                    zone.getCommunes(), zone.getQuartiers(), statut, toStartOfDay(dateFrom), toEndOfDay(dateTo));
        }
        return GeoStatsService.Criteria.of(province, ville, commune, quartier, null, null, statut,
                toStartOfDay(dateFrom), toEndOfDay(dateTo));
    }

    // Tableau du lieu choisi (avec les filtres), ou classement des quartiers, en CSV (Excel).
    @GetMapping({"/dashboard/stats/export.csv", "/dashboard/stats/quartiers.csv", "/dashboard/stats/foyers.csv"})
    public ResponseEntity<byte[]> statsCsv(
            jakarta.servlet.http.HttpServletRequest request,
            @RequestParam(required = false) String province,
            @RequestParam(required = false) String ville,
            @RequestParam(required = false) String commune,
            @RequestParam(required = false) String quartier,
            @RequestParam(required = false) String statut,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String agent,
            @RequestParam(required = false) String gps) {
        Zone zone = zoneId == null ? null : zoneService.find(zoneId).orElse(null);
        GeoStatsService.Criteria criteria = statsCriteria(province, ville, commune, quartier, statut, zone, dateFrom, dateTo);
        boolean ranking = request.getRequestURI().endsWith("/quartiers.csv");
        boolean foyers = request.getRequestURI().endsWith("/foyers.csv");
        GeoStatsService.GeoStats geo = geoStatsService.stats(criteria);
        String what = foyers ? "foyers" : ranking ? "classement-quartiers" : "statistiques-" + geo.childLevel().plural;
        String name = (what + "-" + geo.place()).toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "") + ".csv";
        String body = foyers ? geoStatsService.foyersCsv(criteria, GeoStatsService.ListeFiltres.of(search, agent, gps))
                : ranking ? geoStatsService.quartiersCsv(criteria) : geoStatsService.csv(geo);
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"" + name + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @GetMapping("/dashboard/households/{id}")
    public String householdDetail(@PathVariable UUID id, Authentication authentication, Model model) {
        addCurrentAgent(authentication, model);
        HouseholdDto household = householdService.get(id);
        model.addAttribute("household", household);
        model.addAttribute("parcelle", householdService.autresFoyersParcelle(household));
        Agent viewer = agentRepository.findByUsername(authentication.getName()).orElse(null);
        model.addAttribute("canEdit", teamScope.canEdit(viewer, household));
        model.addAttribute("canRotatePhotos", teamScope.canRotatePhotos(viewer, household));
        model.addAttribute("photoRotations", household.photoCount() > 0 ? householdService.photoRotations(id) : List.of());
        model.addAttribute("modifications", householdService.modifications(id));
        return "household-detail";
    }

    // Page complète de modification (utilisée depuis le détail d'un ménage, et en repli quand un
    // enregistrement depuis le tableau est refusé : le formulaire saisi y est réaffiché).
    @GetMapping("/dashboard/households/{id}/edit")
    public String editHousehold(
            @PathVariable UUID id,
            @RequestParam(required = false) String returnTo,
            Authentication authentication,
            Model model) {
        addCurrentAgent(authentication, model);
        requireCanEdit(authentication, id);
        addEditModel(model, id, returnTo);
        return "household-edit";
    }

    // Le même formulaire, seul, chargé dans une fenêtre par-dessus le tableau des ménages : la
    // modification se fait sans quitter la liste.
    @GetMapping("/dashboard/households/{id}/edit-form")
    public String editHouseholdFragment(
            @PathVariable UUID id,
            @RequestParam(required = false) String returnTo,
            Authentication authentication,
            Model model) {
        requireCanEdit(authentication, id);
        addEditModel(model, id, returnTo);
        return "fragments/household-edit-form :: form";
    }

    @PostMapping("/dashboard/households/{id}/edit")
    public String saveHousehold(
            @PathVariable UUID id,
            @ModelAttribute("form") HouseholdEditForm form,
            @RequestParam(required = false) String returnTo,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {
        // Lignes membres retirées dans le formulaire : indices non contigus, donc entrées nulles.
        form.getMembres().removeIf(Objects::isNull);
        try {
            Agent author = agentRepository.findByUsername(authentication.getName())
                    .orElseThrow(() -> new IllegalArgumentException("Compte introuvable"));
            householdService.updateFromDashboard(id, form, author);
            redirectAttributes.addFlashAttribute("success", "Ménage mis à jour.");
            return "redirect:" + (isDashboardPath(returnTo) ? returnTo : "/dashboard/households/" + id);
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            redirectAttributes.addFlashAttribute("form", form);
            redirectAttributes.addAttribute("returnTo", isDashboardPath(returnTo) ? returnTo : null);
            return "redirect:/dashboard/households/" + id + "/edit";
        }
    }

    // Refus renvoyé vers la liste avec un message (cf. DashboardExceptionHandler).
    private void requireCanEdit(Authentication authentication, UUID id) {
        Agent actor = agentRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalArgumentException("Compte introuvable"));
        if (!teamScope.canEdit(actor, householdService.get(id))) {
            throw new IllegalArgumentException("Vous n'avez pas le droit de modifier ce ménage.");
        }
    }

    private void addEditModel(Model model, UUID id, String returnTo) {
        HouseholdDto household = householdService.get(id);
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", HouseholdEditForm.from(household));
        }
        model.addAttribute("returnTo", isDashboardPath(returnTo) ? returnTo : null);
        addEditOptions(model, household);
    }

    // Redirection après enregistrement limitée aux pages du tableau de bord (pas de redirection
    // ouverte vers un autre site).
    private static boolean isDashboardPath(String path) {
        return path != null && path.startsWith("/dashboard") && !path.startsWith("//");
    }

    // Provinces, villes et communes de référence pour les listes déroulantes enchaînées des
    // formulaires (modification d'un ménage, zones) — cf. app.js, .js-geo.
    @GetMapping("/dashboard/geo")
    @ResponseBody
    public DrcLocations.Geo geo() {
        return DrcLocations.GEO;
    }

    @GetMapping("/dashboard/households/{id}/photo/{position}")
    @ResponseBody
    public ResponseEntity<byte[]> householdPhoto(@PathVariable UUID id, @PathVariable int position) {
        HouseholdPhoto photo = householdService.getPhoto(id, position);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(photo.getPhotoContentType()))
                .body(photo.getPhoto());
    }

    // Rotation d'une photo enregistrée depuis la visionneuse (cf. app.js) : administrateurs, et
    // superviseur sur les ménages de son équipe (cf. TeamScope.canRotatePhotos).
    @PostMapping("/dashboard/households/{id}/photo/{position}/rotation")
    @ResponseBody
    public ResponseEntity<String> rotateHouseholdPhoto(@PathVariable UUID id, @PathVariable int position,
                                                       @RequestParam int angle, Authentication authentication) {
        Agent actor = agentRepository.findByUsername(authentication.getName()).orElse(null);
        if (!teamScope.canRotatePhotos(actor, householdService.get(id))) {
            return ResponseEntity.status(403).body("Vous ne pouvez pas modifier les photos de ce ménage.");
        }
        try {
            householdService.rotatePhoto(id, position, angle);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
        return ResponseEntity.noContent().build();
    }

    // Ménages retirés (anciennement "archivés") — l'URL garde son nom technique.
    @GetMapping("/dashboard/archives")
    public String archives(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) String search,
            Authentication authentication,
            Model model) {
        HouseholdFilter filter = new HouseholdFilter(search, null, null, null, null, null, null, null, null, null, false, null);
        Page<HouseholdDto> households = householdService.searchAdmin(
                filter, true, PageRequest.of(page, 20, Sort.by(Sort.Direction.DESC, "archivedAt")));

        addCurrentAgent(authentication, model);

        model.addAttribute("households", households.getContent());
        model.addAttribute("page", households);
        model.addAttribute("search", search);
        return "archives";
    }

    // Recherche "en direct" (auto-filtrage dès la première lettre) consommée en AJAX par le
    // champ de recherche — renvoie du JSON, pas de vue, d'où @ResponseBody sur ce contrôleur
    // par ailleurs orienté Thymeleaf. Plafonné à 50 résultats : pensé pour affiner une saisie,
    // pas pour remplacer la liste paginée complète. Reprend les mêmes filtres que /dashboard afin
    // que le total affiché reste cohérent avec la recherche en cours.
    @GetMapping("/dashboard/households/search")
    @ResponseBody
    public List<HouseholdDto> searchHouseholdsJson(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String province,
            @RequestParam(required = false) String ville,
            @RequestParam(required = false) String commune,
            @RequestParam(required = false) String quartier,
            @RequestParam(required = false) String statut,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String gps,
            Authentication authentication) {
        return householdService.searchAdmin(
                filter(q, province, ville, commune, quartier, statut, zoneId, dateFrom, dateTo, "imprecis".equals(gps),
                        "incomplet".equals(statut) ? teamScope.incompleteScope(authentication.getName()) : null), false,
                PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, "updatedAt"))).getContent();
    }

    @PostMapping("/dashboard/households/{id}/archive")
    public String archiveHousehold(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        try {
            householdService.archive(id);
            redirectAttributes.addFlashAttribute("success", "Ménage retiré.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard";
    }

    @PostMapping("/dashboard/households/{id}/restore")
    public String restoreHousehold(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        try {
            householdService.restore(id);
            redirectAttributes.addFlashAttribute("success", "Ménage restauré.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/archives";
    }

    // Validation d'un ménage incomplet : le fait apparaître dans le tableau par défaut (cf.
    // dashboard() ci-dessus). Réservé à l'ADMIN/SUPERVISEUR (cf. SecurityConfig).
    @PostMapping("/dashboard/households/{id}/validate")
    public String validateHousehold(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        try {
            householdService.validate(id);
            redirectAttributes.addFlashAttribute("success", "Ménage validé : il apparaît maintenant dans le tableau.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard?statut=incomplet";
    }

    // Rejet d'un ménage incomplet, depuis la même file d'attente que validate() ci-dessus :
    // réutilise l'archivage existant (householdService.archive) plutôt qu'un nouveau statut —
    // un ménage rejeté est donc consultable depuis "Ménages retirés", comme un ménage archivé
    // par l'ADMIN. Réservé à l'ADMIN/SUPERVISEUR (cf. SecurityConfig), contrairement à
    // /archive ci-dessus qui reste réservé à l'ADMIN seul (retirer un ménage déjà complet est
    // une décision différente de rejeter un ménage jamais validé).
    @PostMapping("/dashboard/households/{id}/reject")
    public String rejectHousehold(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        try {
            householdService.archive(id);
            redirectAttributes.addFlashAttribute("success", "Ménage rejeté : archivé, consultable dans les ménages retirés.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard?statut=incomplet";
    }

    // Une zone choisie remplace les filtres province/ville/commune par les siens : le ménage doit
    // être dans l'une des communes de la zone.
    private HouseholdFilter filter(
            String search, String province, String ville, String commune, String quartier, String statut, UUID zoneId,
            LocalDate dateFrom, LocalDate dateTo) {
        return filter(search, province, ville, commune, quartier, statut, zoneId, dateFrom, dateTo, false, null);
    }

    private HouseholdFilter filter(
            String search, String province, String ville, String commune, String quartier, String statut, UUID zoneId,
            LocalDate dateFrom, LocalDate dateTo, boolean gpsImprecis, List<UUID> agentIds) {
        List<String> zoneCommunes = null;
        List<String> zoneQuartiers = null;
        // Une zone supprimée entre-temps (lien ou page restés ouverts) est simplement ignorée.
        Zone zone = zoneId == null ? null : zoneService.find(zoneId).orElse(null);
        if (zone != null) {
            province = zone.getProvince();
            ville = zone.getVille();
            commune = null;
            quartier = null;
            zoneCommunes = zone.getCommunes();
            zoneQuartiers = zone.getQuartiers();
        }
        return new HouseholdFilter(
                search, province, ville, commune, quartier, zoneCommunes, zoneQuartiers, statut,
                toStartOfDay(dateFrom), toEndOfDay(dateTo), gpsImprecis, agentIds);
    }

    private void addEditOptions(Model model, HouseholdDto household) {
        model.addAttribute("household", household);
        model.addAttribute("statuses", HouseholdStatus.values());
        model.addAttribute("sexes", Sexe.values());
    }

    private void addCurrentAgent(Authentication authentication, Model model) {
        agentRepository.findByUsername(authentication.getName())
                .ifPresent(agent -> model.addAttribute("currentAgent", AgentDto.from(agent)));
    }

    private static Instant toStartOfDay(LocalDate date) {
        return date == null ? null : DashboardService.startOfDay(date);
    }

    private static Instant toEndOfDay(LocalDate date) {
        return date == null ? null : DashboardService.endOfDay(date);
    }
}
