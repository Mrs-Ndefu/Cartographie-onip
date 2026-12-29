package com.onip.facm01.dashboard;

import java.util.HashMap;
import com.onip.facm01.agent.MobileAppTracker;

import java.nio.charset.StandardCharsets;
import java.net.URLDecoder;
import org.springframework.web.util.UriUtils;
import org.springframework.web.util.UriComponentsBuilder;
import jakarta.servlet.http.HttpServletRequest;
import com.onip.facm01.agent.AccountGuard;
import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.agent.Identifiers;
import com.onip.facm01.agent.AgentService;
import com.onip.facm01.agent.PasswordGenerator;
import com.onip.facm01.agent.StaffImportService;
import com.onip.facm01.agent.StaffMember;
import com.onip.facm01.agent.StaffMemberRepository;
import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.household.DrcLocations;
import com.onip.facm01.zone.Zone;
import com.onip.facm01.zone.ZoneService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/dashboard/agents")
public class AgentAdminController {

    private final AgentService agentService;
    private final AgentRepository agentRepository;
    private final ZoneService zoneService;
    private final StaffImportService staffImportService;
    private final StaffMemberRepository staffMemberRepository;
    private final MobileAppTracker mobileAppTracker;

    private final AccountGuard accountGuard;

    public AgentAdminController(
            AgentService agentService,
            AgentRepository agentRepository,
            ZoneService zoneService,
            StaffImportService staffImportService,
            StaffMemberRepository staffMemberRepository,
            MobileAppTracker mobileAppTracker,
            AccountGuard accountGuard) {
        this.mobileAppTracker = mobileAppTracker;
        this.accountGuard = accountGuard;
        this.agentService = agentService;
        this.agentRepository = agentRepository;
        this.zoneService = zoneService;
        this.staffImportService = staffImportService;
        this.staffMemberRepository = staffMemberRepository;
    }

    // Un SUPERVISEUR voit toute son équipe (ses chefs d'équipe ET les agents de chacun — il doit
    // voir les agents pour pouvoir les affecter à un chef d'équipe, cf. assignSupervisor), un
    // CHEF_EQUIPE seulement ses agents ; les autres rôles voient tous les comptes.
    @GetMapping
    public String list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String campagne,
            Authentication authentication,
            Model model) {
        Agent actor = actor(authentication);
        AgentRole actorRole = actor.getRole();
        String filtreCampagne = "affecte".equals(campagne) || "non".equals(campagne) ? campagne : "";
        PageRequest pageRequest = PageRequest.of(page, 20, Sort.by(Sort.Direction.DESC, "createdAt"));
        String searchTerm = Identifiers.searchTerm(search);
        // withGeneratedPassword (pas from) : cette liste est la seule page où un ADMIN doit
        // pouvoir consulter le dernier mot de passe généré automatiquement pour un AUTRE compte
        // (cf. "Gérer" dans agents.html) — cf. le commentaire sur AgentDto.generatedPassword.
        Page<Agent> rawPage = switch (actorRole) {
            case SUPERVISEUR -> agentService.listTeamOf(actor.getId(), searchTerm, filtreCampagne, pageRequest);
            case CHEF_EQUIPE -> agentService.listAgentsOf(actor.getId(), searchTerm, filtreCampagne, pageRequest);
            default -> agentService.listAgents(searchTerm, accountGuard.hiddenUsernameFor(actor), filtreCampagne, pageRequest);
        };
        // Le superviseur voit aussi le mot de passe de toute son équipe (agents de ses chefs compris),
        // sans gérer leurs comptes : la liste du superviseur ne contient que son équipe.
        boolean equipeVisible = actorRole == AgentRole.SUPERVISEUR;
        Page<AgentDto> agentPage = rawPage.map(a -> accountGuard.canManage(actor, a)
                || (equipeVisible && !a.getId().equals(actor.getId()) && a.getRole() == AgentRole.AGENT)
                ? AgentDto.withGeneratedPassword(a) : AgentDto.from(a));
        model.addAttribute("motDePasseSeulIds", equipeVisible ? rawPage.getContent().stream()
                .filter(a -> !accountGuard.canManage(actor, a) && !a.getId().equals(actor.getId()) && a.getRole() == AgentRole.AGENT)
                .map(Agent::getId).collect(Collectors.toSet()) : java.util.Set.of());
        // Comptes que ce visiteur peut gérer (bouton « Gérer ») : les comptes super admin ne le
        // sont que par le super admin principal (cf. AccountGuard).
        model.addAttribute("manageableIds", rawPage.getContent().stream()
                .filter(a -> accountGuard.canManage(actor, a))
                .map(Agent::getId)
                .collect(java.util.stream.Collectors.toSet()));
        // Comptes dont ce visiteur peut affecter zone / communes / quartiers (bouton "Affecter").
        model.addAttribute("territoryEditable", rawPage.getContent().stream()
                .filter(a -> canEditTerritory(actor, a))
                .map(Agent::getId)
                .collect(Collectors.toSet()));
        // Application mobile : version et adresse utilisées par chaque compte de la page, et
        // tablettes à mettre à jour parmi tous les comptes visibles par ce visiteur.
        Map<UUID, MobileAppTracker.Usage> appUsage = new HashMap<>();
        rawPage.getContent().forEach(a -> {
            MobileAppTracker.Usage u = mobileAppTracker.usage(a);
            if (u != null) appUsage.put(a.getId(), u);
        });
        model.addAttribute("appUsage", appUsage);
        PageRequest everyone = PageRequest.of(0, 5000);
        List<Agent> visible = switch (actorRole) {
            case SUPERVISEUR -> agentService.listTeamOf(actor.getId(), "", everyone).getContent();
            case CHEF_EQUIPE -> agentService.listAgentsOf(actor.getId(), "", everyone).getContent();
            default -> agentService.listAgents("", accountGuard.hiddenUsernameFor(actor), everyone).getContent();
        };
        model.addAttribute("outdatedDevices", visible.stream()
                .map(a -> new OutdatedDevice(a.getFullName(), a.getMatricule(), a.getRole().label(), mobileAppTracker.usage(a)))
                .filter(d -> d.usage() != null && d.usage().outdated())
                .sorted(Comparator.comparing((OutdatedDevice d) -> d.usage().seenAt()).reversed())
                .toList());
        model.addAttribute("latestApp", mobileAppTracker.latest());
        // Super admins principaux de la page (visibles des seuls principaux) et ceux qu'on ne peut changer.
        model.addAttribute("principalIds", rawPage.getContent().stream().filter(accountGuard::isPrincipal)
                .map(Agent::getId).collect(Collectors.toSet()));
        model.addAttribute("principalFixeIds", rawPage.getContent().stream()
                .filter(a -> accountGuard.isPrincipalFixe(a) || a.getId().equals(actor.getId()))
                .map(Agent::getId).collect(Collectors.toSet()));
        model.addAttribute("agents", agentPage.getContent());
        model.addAttribute("page", agentPage);
        model.addAttribute("search", search);
        model.addAttribute("campagne", filtreCampagne);

        model.addAttribute("actorRole", actorRole);
        model.addAttribute("actorId", actor.getId());
        model.addAttribute("canCreateOutsideStaffFile", accountGuard.canCreateOutsideStaffFile(actor));
        model.addAttribute("roles", actorRole.assignableRoles().stream()
                .filter(r -> accountGuard.canManageRole(actor, r))
                .toList());
        model.addAttribute("changeableRoles", actorRole.changeableRoles());
        model.addAttribute("zones", zoneService.listVisibleTo(actor));
        model.addAttribute("supervisors", agentService.listSupervisors().stream().map(AgentDto::from).toList());
        // Un superviseur n'affecte un agent qu'à SES propres chefs d'équipe ; un ADMIN-tier (seul
        // habilité par ailleurs à réaffecter un CHEF_EQUIPE à un autre superviseur) voit tous les
        // chefs d'équipe.
        List<Agent> chefsEquipeOptions = actorRole == AgentRole.SUPERVISEUR
                ? agentService.listChefsEquipeOf(actor.getId())
                : agentService.listChefsEquipe();
        model.addAttribute("chefsEquipe", chefsEquipeOptions.stream().map(AgentDto::from).toList());
        // Le superviseur peut aussi choisir un chef d'équipe libre (rattaché à personne) : il le
        // prend alors dans son équipe (cf. AgentService.assignAgentToChefForSupervisor).
        model.addAttribute("chefsEquipeLibres", actorRole == AgentRole.SUPERVISEUR
                ? agentService.listChefsEquipeLibres().stream().map(AgentDto::from).toList()
                : List.of());
        model.addAttribute("currentAgent", AgentDto.from(actor));
        model.addAttribute("staffCount", staffMemberRepository.count());
        // Alimente la liste déroulante filtrée du formulaire "Créer un compte" (cf. agents.html,
        // app.js) : la liste du personnel importé est petite (quelques centaines de lignes au
        // plus), donc on l'envoie en entier côté client plutôt que d'ajouter un endpoint de
        // recherche. "role" est la valeur de l'enum (ex. "AGENT") pour correspondre directement à
        // l'attribut value des <option> du select Rôle, ou "" si non renseigné/reconnu.
        model.addAttribute("staffSuggestions", (actorRole.assignableRoles().isEmpty()
                ? List.<StaffMember>of() : staffMemberRepository.findAll()).stream()
                .map(s -> Map.of(
                        "fullName", s.getFullName(),
                        "email", s.getEmail() == null ? "" : s.getEmail(),
                        "role", s.getRole() == null ? "" : s.getRole().name(),
                        "roleLabel", s.getRole() == null ? "" : s.getRole().label()))
                .toList());
        return "agents";
    }

    // Le champ mot de passe reste visible (rempli automatiquement côté client dès que nom et
    // email sont saisis, cf. app.js) mais n'est pas obligatoire : si laissé vide (JS désactivé,
    // ou champ vidé à la main), un mot de passe est généré ici (cf. PasswordGenerator). Affiché
    // une seule fois dans le message de confirmation ci-dessous — il n'est pas stocké en clair
    // (AgentService.createAgent le hache immédiatement), donc à communiquer tout de suite à la
    // personne concernée, qui devra le changer à sa première connexion (cf. /dashboard/profile).
    @PostMapping
    public String create(
            @RequestParam(required = false) String username,
            @RequestParam String fullName,
            @RequestParam(required = false) AgentRole role,
            @RequestParam(required = false) String password,
            @RequestParam(defaultValue = "false") boolean horsFichier,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {
        try {
            if (role == null) {
                throw new IllegalArgumentException("Choisissez le rôle du compte.");
            }
            requireCanManage(authentication, role);
            if (password == null || password.isBlank()) {
                password = PasswordGenerator.generate();
            } else if (password.length() < 5) {
                throw new IllegalArgumentException("Le mot de passe doit contenir au moins 5 caractères");
            }
            Agent actor = actor(authentication);
            // "Hors fichier du personnel" : seul le super admin principal peut
            // créer un compte pour une personne absente du fichier Excel importé (renfort, nouvelle
            // recrue pas encore dans le fichier...). Les autres restent limités au personnel importé.
            if (horsFichier && !accountGuard.canCreateOutsideStaffFile(actor)) {
                throw new IllegalArgumentException("Seul le super admin principal peut créer un compte hors du fichier du personnel.");
            }
            Agent created = horsFichier
                    ? agentService.createAgent(username, password, fullName, role)
                    : agentService.createAgentFromStaffList(username, password, fullName, role);
            // Un SUPERVISEUR qui crée un CHEF_EQUIPE, ou un CHEF_EQUIPE qui crée un AGENT, se
            // l'affecte automatiquement — même principe que l'ancien lien direct superviseur→agent.
            boolean autoAssign = (actor.getRole() == AgentRole.SUPERVISEUR && role == AgentRole.CHEF_EQUIPE)
                    || (actor.getRole() == AgentRole.CHEF_EQUIPE && role == AgentRole.AGENT);
            if (autoAssign) {
                agentService.assignSupervisor(created.getId(), actor);
            }
            redirectAttributes.addFlashAttribute("success",
                    "Compte de " + created.getFullName() + " créé — matricule " + created.getMatricule()
                            + (created.getUsername().equals(created.getMatricule()) ? " (connexion par matricule)" : ", e-mail " + created.getUsername())
                            + ". Mot de passe : " + password
                            + " — à communiquer à la personne concernée (aussi visible dans « Gérer » tant qu'elle ne l'a pas changé).");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/agents";
    }

    // Réservé à l'ADMIN (et au SUPER_ADMIN) — cf. SecurityConfig, qui restreint cette route avant
    // la règle générale sur /dashboard/agents/**. Remplace la liste du personnel importée
    // précédemment par celle de ce fichier.
    @PostMapping("/import-staff")
    public String importStaff(@RequestParam MultipartFile file, Authentication authentication, RedirectAttributes redirectAttributes) {
        AgentRole role = actor(authentication).getRole();
        try {
            int count = staffImportService.importFrom(file, role.rolesCreablesDepuisLaListe());
            redirectAttributes.addFlashAttribute("success", count + " personne(s) importée(s) depuis le fichier.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return retourListe(role);
    }

    // Compte pour une personne absente du fichier du personnel (nouvelle recrue, renfort…), créé
    // depuis la page d'import du personnel : gestionnaire RH (et super admin principal), limité
    // aux rôles qu'il peut créer depuis la liste (comptes de terrain pour le RH). Mot de passe
    // généré, consultable par l'administrateur dans « Gérer » — comme « Créer tous les comptes ».
    @PostMapping("/hors-fichier")
    public String createOutsideStaffFile(
            @RequestParam(required = false) String username,
            @RequestParam String fullName,
            @RequestParam(required = false) AgentRole role,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {
        Agent actor = actor(authentication);
        try {
            if (!accountGuard.canCreateOutsideStaffFile(actor)) {
                throw new IllegalArgumentException("Seuls le super admin principal et le gestionnaire RH peuvent créer un compte hors du fichier du personnel.");
            }
            if (fullName == null || fullName.isBlank()) {
                throw new IllegalArgumentException("Saisissez le nom complet de la personne.");
            }
            if (role == null) {
                throw new IllegalArgumentException("Choisissez le rôle du compte.");
            }
            if (!actor.getRole().rolesCreablesDepuisLaListe().contains(role)) {
                throw new IllegalArgumentException("Le rôle « " + role.label() + " » est réservé à l'administrateur.");
            }
            Agent created = agentService.createAgent(username, PasswordGenerator.generate(), fullName.trim(), role);
            redirectAttributes.addFlashAttribute("success",
                    "Compte de " + created.getFullName() + " créé hors fichier — matricule " + created.getMatricule()
                            + (created.getUsername().equals(created.getMatricule()) ? " (connexion par matricule)" : ", e-mail " + created.getUsername())
                            + ". L'administrateur communique le mot de passe (« Gérer » dans le registre des agents).");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return retourListe(actor.getRole());
    }

    // Le Gestionnaire RH n'a pas accès au registre des agents : il importe depuis la page d'import du personnel.
    private static String retourListe(AgentRole role) {
        return role.isDgaFinances() ? "redirect:/dashboard/personnel/import" : "redirect:/dashboard/agents";
    }

    // Crée en une seule fois un compte (rôle AGENT par défaut, ou celui suggéré par le fichier
    // Excel) pour chaque personne importée qui n'en a pas déjà un, avec un mot de passe généré
    // automatiquement pour chacune (jamais le même pour tout le monde — cf.
    // AgentService.createAllFromStaffList). Les mots de passe se consultent ensuite depuis
    // "Gérer" (cf. list ci-dessus, AgentDto.withGeneratedPassword) : pas la peine de tous les
    // afficher ici. Réservé à l'ADMIN/SUPER_ADMIN, comme l'import lui-même.
    @PostMapping("/create-all")
    public String createAll(Authentication authentication, RedirectAttributes redirectAttributes) {
        AgentRole role = actor(authentication).getRole();
        AgentService.BulkCreationResult result = agentService.createAllFromStaffList(role.rolesCreablesDepuisLaListe());
        redirectAttributes.addFlashAttribute("success",
                result.created() + " compte(s) créé(s)"
                        + (result.skipped() > 0 ? ", " + result.skipped() + " déjà existant(s) ignoré(s)" : "")
                        + (result.reserves() > 0 ? ", " + result.reserves() + " laissé(s) à l'administrateur (rôle réservé)" : "")
                        + (role.isDgaFinances()
                        ? ". L'administrateur communique les mots de passe (« Gérer » dans le registre des agents)."
                        : ". Mots de passe consultables dans \"Gérer\" pour chaque compte."));
        return retourListe(role);
    }

    @PostMapping("/{id}/active")
    public String setActive(
            @PathVariable UUID id,
            @RequestParam boolean active,
            Authentication authentication,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        try {
            Agent target = agentService.getAgent(id);
            requireCanManage(authentication, target);
            if (!active && target.getUsername().equals(authentication.getName())) {
                redirectAttributes.addFlashAttribute("error", "Vous ne pouvez pas désactiver votre propre compte.");
                return backToList(request);
            }
            agentService.setActive(id, active);
            redirectAttributes.addFlashAttribute("success",
                    (active ? "Agent réactivé : " : "Agent désactivé : ") + target.getUsername());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return backToList(request);
    }

    /**
     * Désigner (ou retirer) un autre super admin principal : réservé à un super admin principal.
     * Le principal de la variable PRINCIPAL_SUPER_ADMIN garde toujours ce statut ; on ne se le
     * retire pas à soi-même.
     */
    @PostMapping("/{id}/principal")
    public String setPrincipal(
            @PathVariable UUID id,
            @RequestParam boolean principal,
            Authentication authentication,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        try {
            Agent actor = actor(authentication);
            if (!accountGuard.isPrincipal(actor)) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
            }
            Agent target = agentService.getAgent(id);
            if (target.getRole() != com.onip.facm01.agent.AgentRole.SUPER_ADMIN) {
                throw new IllegalArgumentException("Seul un compte super admin peut devenir super admin principal.");
            }
            if (target.getId().equals(actor.getId()) || accountGuard.isPrincipalFixe(target)) {
                throw new IllegalArgumentException("Ce compte garde son statut de super admin principal.");
            }
            agentService.setSuperAdminPrincipal(id, principal);
            redirectAttributes.addFlashAttribute("success", principal
                    ? target.getFullName() + " est maintenant super admin principal."
                    : target.getFullName() + " n'est plus super admin principal.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return backToList(request);
    }

    @PostMapping("/{id}/username")
    public String changeUsername(
            @PathVariable UUID id,
            @RequestParam(required = false) String username,
            Authentication authentication,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        try {
            Agent target = agentService.getAgent(id);
            requireCanManage(authentication, target);
            if (target.getUsername().equals(authentication.getName())) {
                throw new IllegalArgumentException("Vous ne pouvez pas changer votre propre identifiant ici.");
            }
            Agent saved = agentService.changeUsername(id, username);
            redirectAttributes.addFlashAttribute("success", saved.getUsername().equals(saved.getMatricule())
                    ? saved.getFullName() + " se connecte maintenant avec son matricule " + saved.getMatricule()
                    : "E-mail de " + saved.getFullName() + " : " + saved.getUsername());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return backToList(request);
    }

    @PostMapping("/{id}/role")
    public String changeRole(
            @PathVariable UUID id,
            @RequestParam AgentRole role,
            Authentication authentication,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        try {
            Agent target = agentService.getAgent(id);
            if (actor(authentication).getRole().isReadOnly()) {
                // SUPER_SUPERVISEUR : registre en lecture seule (la route est aussi refusée par SecurityConfig).
                throw new IllegalArgumentException("Compte en lecture seule : vous ne pouvez pas changer de rôle.");
            } else {
                requireCanManage(authentication, target);
                requireCanManage(authentication, role);
            }
            // Changer son propre rôle ferait perdre l'accès à la gestion des comptes (ou au
            // tableau de bord), et on ne pourrait plus revenir en arrière soi-même.
            if (role != target.getRole() && target.getUsername().equals(authentication.getName())) {
                redirectAttributes.addFlashAttribute("error", "Vous ne pouvez pas changer votre propre rôle.");
                return backToList(request);
            }
            AgentRole previous = target.getRole();
            Agent saved = agentService.changeRole(id, role);
            String message = "Rôle mis à jour pour " + saved.getUsername() + " : " + role.label();
            // Le nouveau rôle peut laisser la personne sans zone : le super-superviseur passe alors
            // directement à la page où la choisir.
            boolean supervisor = role == AgentRole.SUPERVISEUR;
            boolean noZone = supervisor ? saved.getSupervisedZones().isEmpty() : saved.getWorkZones().isEmpty();
            if (role != previous && noZone && actor(authentication).getRole().isReadOnly()) {
                redirectAttributes.addFlashAttribute("success", message + ". Choisissez maintenant sa zone.");
                return "redirect:/dashboard/agents/" + id + (supervisor ? "/zones" : "/territoire");
            }
            redirectAttributes.addFlashAttribute("success", message);
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return backToList(request);
    }

    // zoneId vide = retirer l'affectation (zone seule ; les communes/quartiers se choisissent sur
    // la page "Affecter"). Le chef d'équipe affecte ses agents depuis l'app mobile uniquement.
    @PostMapping("/{id}/zone")
    public String assignZone(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID zoneId,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {
        try {
            Agent actor = actor(authentication);
            Agent target = agentService.getAgent(id);
            Zone zone = zoneId == null ? null : zoneService.get(zoneId);
            if (!canEditTerritory(actor, target)) {
                throw new IllegalArgumentException("Vous ne pouvez pas affecter ce compte à une zone.");
            }
            agentService.assignTerritory(id, zone, List.of(), List.of(), actor);
            redirectAttributes.addFlashAttribute("success", zone == null
                    ? "Affectation retirée pour " + target.getUsername()
                    : target.getUsername() + " affecté à la " + zone.getLabel());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/agents";
    }

    // Page "Affecter" : zone (parmi celles du visiteur), puis communes et quartiers de cette zone.
    // Une zone affichée sur la page « Affecter », avec ses quartiers regroupés par commune.
    public record ZoneGroup(Zone zone, Map<String, List<String>> groups) {
    }

    // Page "Affecter" : zone(s) parmi celles du visiteur — plusieurs pour un chef d'équipe —, puis
    // communes et quartiers de ces zones.
    @GetMapping("/{id}/territoire")
    public String territoryForm(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) List<UUID> zoneIds,
            @RequestParam(required = false) String pick,
            Authentication authentication,
            Model model,
            RedirectAttributes redirectAttributes) {
        Agent actor = actor(authentication);
        Agent target = agentService.getAgent(id);
        if (accountGuard.hiddenFrom(actor, target) || !canEditTerritory(actor, target)) {
            redirectAttributes.addFlashAttribute("error", "Vous ne pouvez pas affecter ce compte.");
            return "redirect:/dashboard/agents";
        }
        boolean multiZone = target.getRole() == AgentRole.CHEF_EQUIPE;
        List<Zone> zones = zoneService.listVisibleTo(actor);
        // Zones affichées : celles choisies (la liste vient d'être modifiée : pick), sinon les
        // zones actuelles de la personne (si visibles).
        List<UUID> wanted;
        if (pick != null || zoneIds != null || zoneId != null) {
            wanted = zoneIds != null ? zoneIds : (zoneId != null ? List.of(zoneId) : List.of());
        } else {
            wanted = target.getWorkZones().stream().map(Zone::getId).toList();
        }
        if (!multiZone && wanted.size() > 1) {
            wanted = wanted.subList(0, 1);
        }
        List<UUID> wantedIds = wanted;
        List<Zone> shown = zones.stream().filter(z -> wantedIds.contains(z.getId())).toList();
        Set<UUID> currentIds = target.getWorkZones().stream().map(Zone::getId).collect(Collectors.toSet());
        boolean keepSelection = shown.stream().anyMatch(z -> currentIds.contains(z.getId()));
        model.addAttribute("target", AgentDto.from(target));
        model.addAttribute("multiZone", multiZone);
        model.addAttribute("zones", zones);
        model.addAttribute("shownZones", shown);
        model.addAttribute("shownZoneIds", shown.stream().map(Zone::getId).toList());
        // Zones déjà affectées (par son superviseur, ou l'ADMIN) d'un côté, zones à ajouter de l'autre.
        model.addAttribute("currentZones", zones.stream().filter(z -> currentIds.contains(z.getId())).toList());
        model.addAttribute("otherZones", zones.stream().filter(z -> !currentIds.contains(z.getId())).toList());
        model.addAttribute("zone", shown.isEmpty() ? null : shown.get(0));
        model.addAttribute("zoneGroups", shown.stream().map(z -> new ZoneGroup(z, quartiersByCommune(z))).toList());
        model.addAttribute("selectedCommunes", keepSelection ? target.getAssignedCommunes() : List.of());
        model.addAttribute("selectedQuartiers", keepSelection ? target.getAssignedQuartiers() : List.of());
        // Autres membres de l'équipe dans ces zones (pour répartir le travail sans doublon) :
        // tous les comptes de la zone pour un ADMIN, son équipe pour un superviseur.
        Map<UUID, Agent> othersById = new LinkedHashMap<>();
        for (Zone z : shown) {
            agentRepository.findByZone_Id(z.getId()).forEach(a -> othersById.putIfAbsent(a.getId(), a));
            agentRepository.findBySupervisedZones_Id(z.getId()).forEach(a -> othersById.putIfAbsent(a.getId(), a));
        }
        List<Agent> others = othersById.values().stream()
                .filter(a -> !a.getId().equals(target.getId()))
                .filter(a -> a.getRole() == AgentRole.AGENT || a.getRole() == AgentRole.CHEF_EQUIPE)
                .filter(a -> actor.getRole() != AgentRole.SUPERVISEUR || AgentService.isInTeamOf(a, actor))
                .sorted(Comparator.comparing(Agent::getFullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
        Map<String, List<String>> owners = new LinkedHashMap<>();
        // "Déjà confié à" : doublons entre personnes du même rôle (deux agents sur un quartier) —
        // le chef d'équipe couvre normalement les quartiers de ses agents.
        others.stream().filter(a -> a.getRole() == target.getRole()).forEach(a -> a.getAssignedQuartiers()
                .forEach(q -> owners.computeIfAbsent(q, k -> new ArrayList<>()).add(a.getFullName())));
        model.addAttribute("teamInZone", others.stream().map(AgentDto::from).toList());
        model.addAttribute("quartierOwners", owners);
        model.addAttribute("currentAgent", AgentDto.from(actor));
        return "agent-territory";
    }

    @PostMapping("/{id}/territoire")
    public String saveTerritory(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) List<UUID> zoneIds,
            @RequestParam(required = false) List<String> communes,
            @RequestParam(required = false) List<String> quartiers,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {
        List<UUID> ids = zoneIds != null ? zoneIds : (zoneId == null ? List.of() : List.of(zoneId));
        try {
            Agent actor = actor(authentication);
            Agent target = agentService.getAgent(id);
            if (!canEditTerritory(actor, target)) {
                throw new IllegalArgumentException("Vous ne pouvez pas affecter ce compte.");
            }
            List<Zone> zones = ids.stream().map(zoneService::get).toList();
            Agent saved = target.getRole() == AgentRole.CHEF_EQUIPE
                    ? agentService.assignChefZones(id, zones, communes, quartiers, actor)
                    : agentService.assignTerritory(id, zones.isEmpty() ? null : zones.get(0), communes, quartiers, actor);
            String zoneNames = zones.stream().map(Zone::getName).collect(Collectors.joining(", "));
            redirectAttributes.addFlashAttribute("success", zones.isEmpty()
                    ? "Affectation retirée pour " + target.getUsername()
                    : target.getUsername() + " : " + zoneNames
                    + (saved.getAssignedQuartiers().isEmpty() ? (zones.size() > 1 ? " (toutes ces zones)" : " (toute la zone)")
                    : ", " + saved.getAssignedQuartiers().size() + " quartier(s)"));
            return "redirect:/dashboard/agents";
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            String query = ids.stream().map(z -> "zoneIds=" + z).collect(Collectors.joining("&"));
            return "redirect:/dashboard/agents/" + id + "/territoire" + (query.isEmpty() ? "" : "?pick=1&" + query);
        }
    }

    // Zones encadrées par un superviseur : ADMIN / SUPER_ADMIN uniquement.
    @GetMapping("/{id}/zones")
    public String supervisedZonesForm(@PathVariable UUID id, Authentication authentication, Model model,
                                      RedirectAttributes redirectAttributes) {
        Agent actor = actor(authentication);
        Agent target = agentService.getAgent(id);
        if (!actor.getRole().canAssignAnyZone() || target.getRole() != AgentRole.SUPERVISEUR) {
            redirectAttributes.addFlashAttribute("error", "Seul un administrateur attribue les zones d'un superviseur.");
            return "redirect:/dashboard/agents";
        }
        List<Zone> zones = zoneService.list();
        // Zones rangées par province / ville, et, pour chaque zone, les autres superviseurs qui
        // l'encadrent déjà (une zone peut en avoir plusieurs : on le signale sans l'interdire).
        Map<String, List<Zone>> zoneGroups = new LinkedHashMap<>();
        Map<UUID, List<String>> otherSupervisors = new LinkedHashMap<>();
        for (Zone z : zones) {
            zoneGroups.computeIfAbsent(z.getProvince() + " — " + z.getVille(), k -> new ArrayList<>()).add(z);
            otherSupervisors.put(z.getId(), agentRepository.findBySupervisedZones_Id(z.getId()).stream()
                    .filter(a -> !a.getId().equals(target.getId()))
                    .map(Agent::getFullName)
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList());
        }
        model.addAttribute("target", AgentDto.from(target));
        model.addAttribute("zones", zones);
        model.addAttribute("zoneGroups", zoneGroups);
        model.addAttribute("otherSupervisors", otherSupervisors);
        model.addAttribute("currentAgent", AgentDto.from(actor));
        return "supervisor-zones";
    }

    @PostMapping("/{id}/zones")
    public String saveSupervisedZones(
            @PathVariable UUID id,
            @RequestParam(required = false) List<UUID> zoneIds,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {
        try {
            Agent actor = actor(authentication);
            if (!actor.getRole().canAssignAnyZone()) {
                throw new IllegalArgumentException("Seul un administrateur attribue les zones d'un superviseur.");
            }
            List<Zone> zones = zoneIds == null ? List.of() : zoneIds.stream().map(zoneService::get).toList();
            Agent saved = agentService.setSupervisedZones(id, zones);
            redirectAttributes.addFlashAttribute("success",
                    saved.getUsername() + " encadre " + zones.size() + " zone(s).");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/agents";
    }

    // ADMIN / SUPER_ADMIN : tout chef d'équipe ou agent ; SUPERVISEUR : son équipe (ses chefs
    // d'équipe et leurs agents). Le CHEF_EQUIPE passe par l'app mobile.
    private static boolean canEditTerritory(Agent actor, Agent target) {
        if (target.getRole() != AgentRole.AGENT && target.getRole() != AgentRole.CHEF_EQUIPE) {
            return false;
        }
        return switch (actor.getRole()) {
            case ADMIN, SUPER_ADMIN -> true;
            case SUPERVISEUR -> AgentService.isInTeamOf(target, actor);
            default -> false;
        };
    }

    // Quartiers de la zone regroupés par commune (référentiel), puis "Autres quartiers".
    private static Map<String, List<String>> quartiersByCommune(Zone zone) {
        Map<String, List<String>> groups = new LinkedHashMap<>();
        Set<String> placed = new HashSet<>();
        var ville = DrcLocations.VILLES.stream()
                .filter(v -> v.name().equalsIgnoreCase(zone.getVille())).findFirst().orElse(null);
        for (String commune : zone.getCommunes()) {
            List<String> ref = ville == null || ville.quartiers() == null ? List.of()
                    : ville.quartiers().entrySet().stream()
                            .filter(e -> e.getKey().equalsIgnoreCase(commune))
                            .flatMap(e -> e.getValue().stream())
                            .map(q -> q.toUpperCase(Locale.ROOT)).toList();
            List<String> inZone = zone.getQuartiers().stream().filter(ref::contains).toList();
            placed.addAll(inZone);
            groups.put(commune, inZone);
        }
        List<String> others = zone.getQuartiers().stream().filter(q -> !placed.contains(q)).toList();
        if (!others.isEmpty()) {
            groups.put("Autres quartiers", others);
        }
        return groups;
    }

    // Affectation d'un compte à son encadrant (agent→chef d'équipe, chef d'équipe→superviseur),
    // par l'ADMIN (ou le SUPER_ADMIN, qui gère les comptes) sans restriction, ou par un
    // SUPERVISEUR — qui n'affecte que des AGENT, à l'un de SES chefs d'équipe ou à un chef
    // d'équipe libre qu'il rattache ainsi à son équipe (cf. listChefsEquipeOf/listChefsEquipeLibres,
    // agents.html). superviseurId vide = retirer l'affectation.
    @PostMapping("/{id}/superviseur")
    public String assignSupervisor(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID superviseurId,
            Authentication authentication,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        try {
            Agent actor = actor(authentication);
            Agent target = agentService.getAgent(id);
            Agent superviseur = superviseurId == null ? null : agentService.getAgent(superviseurId);
            if (actor.getRole() == AgentRole.SUPERVISEUR) {
                // Ses chefs d'équipe, ou un chef libre qu'il rattache alors à son équipe.
                agentService.assignAgentToChefForSupervisor(id, superviseurId, actor);
            } else if (actor.getRole().isReadOnly() && target.getRole() != AgentRole.CHEF_EQUIPE) {
                throw new IllegalArgumentException("Vous ne pouvez choisir que le superviseur d'un chef d'équipe.");
            } else if (!actor.getRole().canAssignSupervisors() && !actor.getRole().canAssignChefsToSupervisors()) {
                throw new IllegalArgumentException("Vous n'avez pas les droits pour affecter ce compte à un encadrant.");
            } else {
                agentService.assignSupervisor(id, superviseur);
            }
            redirectAttributes.addFlashAttribute("success", superviseur == null
                    ? "Affectation retirée pour " + target.getUsername()
                    : target.getUsername() + " affecté à " + superviseur.getFullName());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return backToList(request);
    }

    @PostMapping("/{id}/reset-password")
    public String resetPassword(
            @PathVariable UUID id,
            @RequestParam String newPassword,
            Authentication authentication,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        try {
            Agent target = agentService.getAgent(id);
            requireCanManage(authentication, target);
            // Même minimum que PasswordGenerator (mots de passe générés automatiquement, 5
            // caractères) : sans ça, retaper le mot de passe déjà généré pour quelqu'un (ou un
            // nouveau de la même longueur) échouait ici alors qu'il était accepté à la création.
            if (newPassword == null || newPassword.length() < 5) {
                throw new IllegalArgumentException("Le mot de passe doit contenir au moins 5 caractères");
            }
            agentService.resetPassword(id, newPassword);
            redirectAttributes.addFlashAttribute("success", "Mot de passe réinitialisé pour " + target.getUsername());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return backToList(request);
    }

    // Suppression définitive — réservée à l'ADMIN/SUPER_ADMIN (cf. SecurityConfig, qui restreint
    // cette route avant la règle générale sur /dashboard/agents/**, et le contrôle ci-dessous :
    // même un SUPERVISEUR autorisé par requireCanManage à gérer ses AGENT ne doit pas pouvoir les
    // supprimer, seulement les désactiver).
    @PostMapping("/{id}/delete")
    public String deleteAgent(
            @PathVariable UUID id, Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            Agent actor = actor(authentication);
            if (!actor.getRole().isAdminTier()) {
                throw new IllegalArgumentException("Seul un administrateur peut supprimer un compte.");
            }
            Agent target = agentService.getAgent(id);
            requireCanManage(authentication, target.getRole());
            if (target.getUsername().equals(authentication.getName())) {
                throw new IllegalArgumentException("Vous ne pouvez pas supprimer votre propre compte.");
            }
            agentService.deleteAgent(id);
            redirectAttributes.addFlashAttribute("success", "Compte supprimé : " + target.getUsername());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/agents";
    }

    // Seul un SUPER_ADMIN peut créer/modifier un compte admin-tier (ADMIN ou SUPER_ADMIN) ; un
    // ADMIN gère tous les autres ; un SUPERVISEUR ne gère que ses CHEF_EQUIPE, un CHEF_EQUIPE que
    // ses AGENT (cf. AgentRole). Même règle que ci-dessous pour un compte existant, et en plus :
    // un SUPERVISEUR/CHEF_EQUIPE ne gère que les comptes qui lui sont réellement affectés.
    private void requireCanManage(Authentication authentication, Agent target) {
        requireCanManage(authentication, target.getRole());
        Agent actor = actor(authentication);
        boolean mustBeAssigned = actor.getRole() == AgentRole.SUPERVISEUR || actor.getRole() == AgentRole.CHEF_EQUIPE;
        if (mustBeAssigned
                && (target.getSuperviseur() == null || !target.getSuperviseur().getId().equals(actor.getId()))) {
            throw new IllegalArgumentException("Ce compte ne vous est pas affecté.");
        }
    }

    private void requireCanManage(Authentication authentication, AgentRole roleInvolved) {
        accountGuard.requireRole(actor(authentication), roleInvolved);
    }

    // Retour à la liste telle qu'elle était affichée (recherche, page) après une action sur une
    // ligne. Seuls ces deux paramètres sont repris, jamais l'adresse elle-même.
    private static String backToList(HttpServletRequest request) {
        UriComponentsBuilder target = UriComponentsBuilder.fromPath("/dashboard/agents");
        String referer = request.getHeader("Referer");
        if (referer != null) {
            try {
                var from = UriComponentsBuilder.fromUriString(referer).build();
                if ("/dashboard/agents".equals(from.getPath())) {
                    String page = from.getQueryParams().getFirst("page");
                    String search = from.getQueryParams().getFirst("search");
                    if (page != null && page.matches("\\d{1,6}")) {
                        target.queryParam("page", page);
                    }
                    if (search != null && !search.isBlank()) {
                        target.queryParam("search", UriUtils.encode(
                                URLDecoder.decode(search, StandardCharsets.UTF_8), StandardCharsets.UTF_8));
                    }
                }
            } catch (IllegalArgumentException ignored) {
                // en-tête illisible : liste complète
            }
        }
        return "redirect:" + target.build(true).toUriString();
    }

    private Agent actor(Authentication authentication) {
        return agentRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalArgumentException("Compte introuvable"));
    }

    /** Compte dont la tablette utilise une ancienne version de l'app ou l'ancienne adresse. */
    public record OutdatedDevice(String fullName, String matricule, String roleLabel, MobileAppTracker.Usage usage) {
    }
}
