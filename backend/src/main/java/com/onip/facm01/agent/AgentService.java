package com.onip.facm01.agent;

import com.onip.facm01.attendance.AttendanceRepository;

import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.site.SiteRepository;
import com.onip.facm01.zone.Zone;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AgentService {

    private static final long MAX_PHOTO_SIZE = 2 * 1024 * 1024; // 2 Mo
    private static final Set<String> DISPLAYABLE_PHOTO_TYPES =
            Set.of("image/jpeg", "image/png", "image/webp", "image/gif");


    private final AgentRepository agentRepository;
    private final StaffMemberRepository staffMemberRepository;
    private final HouseholdRepository householdRepository;
    private final SiteRepository siteRepository;
    private final AttendanceRepository attendanceRepository;
    private final PasswordEncoder passwordEncoder;
    private final AccountGuard accountGuard;

    public AgentService(
            AgentRepository agentRepository,
            StaffMemberRepository staffMemberRepository,
            HouseholdRepository householdRepository,
            SiteRepository siteRepository,
            AttendanceRepository attendanceRepository,
            PasswordEncoder passwordEncoder,
            AccountGuard accountGuard) {
        this.agentRepository = agentRepository;
        this.staffMemberRepository = staffMemberRepository;
        this.householdRepository = householdRepository;
        this.siteRepository = siteRepository;
        this.attendanceRepository = attendanceRepository;
        this.passwordEncoder = passwordEncoder;
        this.accountGuard = accountGuard;
    }

    // Auteur du compte = utilisateur connecté qui fait la création (un par un, depuis le fichier
    // du personnel, en masse ou hors fichier). Le super admin principal reste anonyme : « Super admin ».
    private void markCreator(Agent agent) {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null) {
            return;
        }
        agentRepository.findByUsername(auth.getName()).ifPresent(c -> agent.setCreatedBy(c.getId(),
                accountGuard.isPrincipal(c) ? AgentRole.SUPER_ADMIN.label()
                        : c.getFullName() + " (" + c.getRole().label() + ")"));
    }

    // Identifiant = adresse e-mail (cf. Identifiers) ; sans e-mail (fréquent en province), le
    // compte se connecte avec son matricule, qui lui sert alors aussi de nom d'utilisateur.
    public Agent createAgent(String username, String rawPassword, String fullName, AgentRole role) {
        username = Identifiers.normalize(username);
        if (!username.isEmpty() && !Identifiers.isEmail(username)) {
            throw new IllegalArgumentException("L'adresse e-mail n'est pas valide (laissez le champ vide pour une personne sans e-mail : elle se connectera avec son matricule)");
        }
        if (!username.isEmpty() && agentRepository.existsByUsernameIgnoreCase(username)) {
            throw new IllegalArgumentException("Un compte avec cet e-mail existe déjà");
        }
        String matricule = nextMatricule();
        Agent agent = new Agent(UUID.randomUUID(), username.isEmpty() ? matricule : username,
                passwordEncoder.encode(rawPassword), fullName, role);
        agent.setGeneratedPassword(rawPassword);
        agent.setMatricule(matricule);
        markCreator(agent);
        return agentRepository.save(agent);
    }

    // Création en masse de tous les comptes du personnel importé qui n'en ont pas encore (cf.
    // AgentAdminController, bouton "Créer tous les comptes" sur la liste importée) : un mot de
    // passe différent est généré automatiquement pour chacun (jamais le même pour tout le monde,
    // même en masse — cf. PasswordGenerator), consultable ensuite depuis "Gérer" (cf.
    // Agent.generatedPassword). Le rôle suggéré par le fichier Excel est utilisé s'il est défini,
    // sinon AGENT par défaut. Une ligne déjà pourvue d'un compte (même email) est simplement
    // ignorée, pas remontée en erreur — importer plusieurs fois ne doit jamais faire échouer le
    // reste du lot.
    public record BulkCreationResult(int created, int skipped, int reserves) {
        public BulkCreationResult(int created, int skipped) {
            this(created, skipped, 0);
        }

    }

    public BulkCreationResult createAllFromStaffList() {
        return createAllFromStaffList(java.util.EnumSet.allOf(AgentRole.class));
    }

    /** Variante limitée aux rôles que l'auteur peut créer (cf. AgentRole.rolesCreablesDepuisLaListe) ; les autres lignes sont comptées dans « reserves ». */
    public BulkCreationResult createAllFromStaffList(java.util.Set<AgentRole> rolesPermis) {
        int created = 0;
        int skipped = 0;
        int reserves = 0;
        for (StaffMember staff : staffMemberRepository.findAll()) {
            // Personne sans e-mail : déjà pourvue d'un compte si un compte porte son nom.
            boolean exists = staff.getEmail() == null || staff.getEmail().isBlank()
                    ? agentRepository.existsByFullNameIgnoreCase(staff.getFullName().trim())
                    : agentRepository.existsByUsernameIgnoreCase(Identifiers.normalize(staff.getEmail()));
            if (exists) {
                skipped++;
                continue;
            }
            AgentRole role = staff.getRole() != null ? staff.getRole() : AgentRole.AGENT;
            if (!rolesPermis.contains(role)) {
                reserves++;
                continue;
            }
            try {
                createAgent(staff.getEmail(), PasswordGenerator.generate(), staff.getFullName(), role);
                created++;
            } catch (IllegalArgumentException e) {
                // Identifiant mal formé dans le fichier Excel, par exemple : on ignore cette ligne
                // plutôt que de faire échouer tout le lot.
                skipped++;
            }
        }
        return new BulkCreationResult(created, skipped, reserves);
    }

    // Variante utilisée par la création d'un compte depuis le tableau de bord/l'API (pas par le
    // bootstrap au démarrage, cf. DataSeeder, qui doit toujours réussir) : le nom et l'email
    // saisis doivent correspondre à une ligne du fichier Excel importé par l'ADMIN. Si aucun
    // fichier n'a encore été importé (liste vide), la vérification est ignorée — la fonctionnalité
    // n'est tout simplement pas encore activée.
    public Agent createAgentFromStaffList(String username, String rawPassword, String fullName, AgentRole role) {
        username = Identifiers.normalize(username);
        if (staffMemberRepository.count() > 0) {
            String email = username;
            boolean matches = email.isEmpty()
                    // Sans e-mail : une personne de la liste avec ce nom et sans e-mail.
                    ? staffMemberRepository.findByFullNameIgnoreCase(fullName.trim()).stream()
                            .anyMatch(s -> s.getEmail() == null || s.getEmail().isBlank())
                    : staffMemberRepository.findByEmailIgnoreCase(email)
                            .filter(s -> s.getFullName().trim().equalsIgnoreCase(fullName.trim()))
                            .isPresent();
            if (!matches) {
                throw new IllegalArgumentException(
                        (email.isEmpty() ? "Ce nom (sans e-mail) ne correspond" : "Ce nom et cet e-mail ne correspondent")
                                + " à aucun personnel importé. "
                                + "Vérifiez l'orthographe ou mettez à jour le fichier Excel.");
            }
        }
        return createAgent(username, rawPassword, fullName, role);
    }

    public List<Agent> listAgents() {
        return agentRepository.findAll();
    }

    // search vide = pas de filtre (cf. AgentRepository.search) ; la zone de recherche de
    // agents.html passe toujours une chaîne non nulle (possiblement vide).
    // hidden : e-mail d'un compte à ne pas montrer (le super admin principal, cf.
    // AccountGuard.hiddenUsernameFor), "" pour tout montrer.
    public Page<Agent> listAgents(String search, String hidden, Pageable pageable) {
        return listAgents(search, hidden, "", pageable);
    }

    /** campagne : "" (tous), "affecte" (dans une campagne non clôturée) ou "non". */
    public Page<Agent> listAgents(String search, String hidden, String campagne, Pageable pageable) {
        return agentRepository.search(search, hidden == null ? "" : hidden, filtreCampagne(campagne), pageable);
    }

    static String filtreCampagne(String campagne) {
        return "affecte".equals(campagne) || "non".equals(campagne) ? campagne : "";
    }

    // Comptes affectés directement à un superviseur ou un chef d'équipe donné (un seul niveau) —
    // la page "Gérer les agents" d'un CHEF_EQUIPE (ses AGENT).
    public Page<Agent> listAgentsOf(UUID superviseurId, String search, Pageable pageable) {
        return listAgentsOf(superviseurId, search, "", pageable);
    }

    public Page<Agent> listAgentsOf(UUID superviseurId, String search, String campagne, Pageable pageable) {
        return agentRepository.searchBySuperviseur(superviseurId, search, filtreCampagne(campagne), pageable);
    }

    // Équipe complète d'un superviseur (ses chefs d'équipe ET les agents de chacun) — la page
    // "Gérer les agents" d'un SUPERVISEUR : il doit voir les agents pour pouvoir les affecter à
    // un de ses chefs d'équipe (cf. AgentAdminController#assignSupervisor).
    public Page<Agent> listTeamOf(UUID superviseurId, String search, Pageable pageable) {
        return listTeamOf(superviseurId, search, "", pageable);
    }

    public Page<Agent> listTeamOf(UUID superviseurId, String search, String campagne, Pageable pageable) {
        return agentRepository.searchByTeamOf(superviseurId, search, filtreCampagne(campagne), pageable);
    }

    public List<Agent> listSupervisors() {
        return agentRepository.findByRoleAndActiveTrueOrderByFullNameAsc(AgentRole.SUPERVISEUR);
    }

    // Chefs d'équipe actifs : alimente le menu déroulant "Encadrant" des comptes AGENT (cf.
    // agents.html) — même rôle que listSupervisors() pour les comptes CHEF_EQUIPE. Vue ADMIN-tier
    // (tous les chefs d'équipe) ; cf. listChefsEquipeOf pour la vue restreinte d'un superviseur.
    public List<Agent> listChefsEquipe() {
        return agentRepository.findByRoleAndActiveTrueOrderByFullNameAsc(AgentRole.CHEF_EQUIPE);
    }

    // Chefs d'équipe d'un superviseur donné uniquement : un superviseur n'affecte un agent qu'à
    // SES propres chefs d'équipe, pas à ceux d'un autre superviseur.
    public List<Agent> listChefsEquipeOf(UUID superviseurId) {
        return agentRepository.findBySuperviseur_IdAndRoleAndActiveTrueOrderByFullNameAsc(superviseurId, AgentRole.CHEF_EQUIPE);
    }

    // Chefs d'équipe libres (rattachés à aucun superviseur) : proposés au superviseur en plus des
    // siens dans le menu "Responsable" d'un agent.
    public List<Agent> listChefsEquipeLibres() {
        return agentRepository.findBySuperviseurIsNullAndRoleAndActiveTrueOrderByFullNameAsc(AgentRole.CHEF_EQUIPE);
    }

    // Affectation d'un AGENT à un chef d'équipe par un SUPERVISEUR : le chef doit être le sien, ou
    // libre — auquel cas il est rattaché au superviseur dans la même transaction (le superviseur
    // le prend dans son équipe en lui confiant un agent). chef == null retire l'affectation.
    @Transactional
    public Agent assignAgentToChefForSupervisor(UUID agentId, UUID chefId, Agent supervisor) {
        Agent target = getAgent(agentId);
        if (target.getRole() != AgentRole.AGENT) {
            throw new IllegalArgumentException("Vous ne pouvez affecter que des agents à un chef d'équipe.");
        }
        if (chefId == null) {
            return assignSupervisor(agentId, null);
        }
        Agent chef = getAgent(chefId);
        if (chef.getRole() != AgentRole.CHEF_EQUIPE) {
            throw new IllegalArgumentException("Le compte choisi n'est pas un chef d'équipe.");
        }
        if (chef.getSuperviseur() == null) {
            if (!chef.isActive()) {
                throw new IllegalArgumentException("Ce chef d'équipe est désactivé.");
            }
            chef.setSuperviseur(supervisor);
            agentRepository.save(chef);
        } else if (!chef.getSuperviseur().getId().equals(supervisor.getId())) {
            throw new IllegalArgumentException("Ce chef d'équipe est déjà rattaché à un autre superviseur.");
        }
        return assignSupervisor(agentId, chef);
    }

    // Affecte un compte à son encadrant direct : un AGENT à un CHEF_EQUIPE, un CHEF_EQUIPE à un
    // SUPERVISEUR (cf. Agent.superviseur, réutilisé pour les deux niveaux). superviseur == null
    // retire l'affectation.
    public Agent assignSupervisor(UUID id, Agent superviseur) {
        Agent agent = getAgent(id);
        AgentRole expectedRole = switch (agent.getRole()) {
            case AGENT -> AgentRole.CHEF_EQUIPE;
            case CHEF_EQUIPE -> AgentRole.SUPERVISEUR;
            default -> throw new IllegalArgumentException(
                    "Seul un compte AGENT ou CHEF_EQUIPE peut être affecté à un encadrant");
        };
        if (superviseur != null && superviseur.getRole() != expectedRole) {
            throw new IllegalArgumentException("Le compte choisi n'a pas le bon rôle pour encadrer ce compte");
        }
        agent.setSuperviseur(superviseur);
        return agentRepository.save(agent);
    }

    public void ensureAgentExists(String username, String rawPassword, String fullName, AgentRole role) {
        if (!agentRepository.existsByUsername(username)) {
            createAgent(username, rawPassword, fullName, role);
        }
    }

    public Agent getAgent(UUID id) {
        return agentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Agent introuvable"));
    }

    public Agent setActive(UUID id, boolean active) {
        Agent agent = getAgent(id);
        agent.setActive(active);
        return agentRepository.save(agent);
    }

    public Agent setSuperAdminPrincipal(UUID id, boolean principal) {
        Agent agent = getAgent(id);
        agent.setSuperAdminPrincipal(principal);
        return agentRepository.save(agent);
    }

    public Agent changeRole(UUID id, AgentRole role) {
        Agent agent = getAgent(id);
        AgentRole previous = agent.getRole();
        agent.setRole(role);
        if (!role.canHaveZone()) {
            agent.setZone(null);
        }
        // Le lien vers l'encadrant (cf. assignSupervisor) n'a de sens que pour le rôle d'origine
        // (AGENT→CHEF_EQUIPE ou CHEF_EQUIPE→SUPERVISEUR) : un changement de rôle réel l'efface,
        // l'ancien encadrant n'étant plus forcément du bon rôle pour le nouveau niveau — à
        // réaffecter explicitement si besoin. Rien ne change si le rôle soumis est déjà le sien
        // (ex. formulaire resoumis sans modification).
        if (role != previous) {
            agent.setSuperviseur(null);
        }
        // Un superviseur ou un chef d'équipe qui change de rôle n'encadre plus personne.
        if ((previous == AgentRole.SUPERVISEUR || previous == AgentRole.CHEF_EQUIPE) && role != previous) {
            agentRepository.findBySuperviseur_Id(id).forEach(a -> {
                a.setSuperviseur(null);
                agentRepository.save(a);
            });
        }
        return agentRepository.save(agent);
    }

    // Seuls les comptes AGENT et SUPERVISEUR sont affectés à une zone ; zone == null retire
    // l'affectation.
    public Agent assignZone(UUID id, Zone zone) {
        Agent agent = getAgent(id);
        if (zone != null && !agent.getRole().canHaveZone()) {
            throw new IllegalArgumentException("Seuls les agents et les superviseurs peuvent être affectés à une zone");
        }
        if (agent.getRole() == AgentRole.SUPERVISEUR) {
            throw new IllegalArgumentException("Les zones d'un superviseur se choisissent depuis « Zones encadrées ».");
        }
        agent.setZone(zone);
        return agentRepository.save(agent);
    }

    // Zones encadrées par un superviseur (AgentRole.canAssignAnyZone, vérifié par l'appelant).
    @Transactional
    public Agent setSupervisedZones(UUID id, List<Zone> zones) {
        Agent agent = getAgent(id);
        if (agent.getRole() != AgentRole.SUPERVISEUR) {
            throw new IllegalArgumentException("Seul un superviseur encadre des zones.");
        }
        agent.setSupervisedZones(zones);
        return agentRepository.save(agent);
    }

    // Membre de l'équipe d'un superviseur : un de ses chefs d'équipe, ou un agent d'un de ses chefs.
    public static boolean isInTeamOf(Agent target, Agent supervisor) {
        Agent chef = target.getSuperviseur();
        if (chef == null) {
            return false;
        }
        if (target.getRole() == AgentRole.CHEF_EQUIPE) {
            return chef.getId().equals(supervisor.getId());
        }
        return target.getRole() == AgentRole.AGENT
                && chef.getSuperviseur() != null && chef.getSuperviseur().getId().equals(supervisor.getId());
    }

    /**
     * Affecte une zone et, dans cette zone, des communes et quartiers (vides = toute la zone) à un
     * CHEF_EQUIPE ou un AGENT :
     * - ADMIN / SUPER_ADMIN : n'importe quelle zone ;
     * - SUPERVISEUR : un membre de son équipe, dans une des zones qu'il encadre ;
     * - CHEF_EQUIPE (depuis l'app) : un de ses agents, dans sa propre zone et parmi les communes /
     *   quartiers qui lui sont confiés.
     */
    @Transactional
    public Agent assignTerritory(UUID targetId, Zone zone, List<String> communes, List<String> quartiers, Agent actor) {
        Agent target = getAgent(targetId);
        // Un chef d'équipe peut avoir plusieurs zones : même règle, avec une liste.
        if (target.getRole() == AgentRole.CHEF_EQUIPE) {
            return assignChefZones(targetId, zone == null ? List.of() : List.of(zone), communes, quartiers, actor);
        }
        List<String> communeList = communes == null ? List.of() : communes.stream().filter(c -> c != null && !c.isBlank()).toList();
        List<String> quartierList = quartiers == null ? List.of() : quartiers.stream().filter(q -> q != null && !q.isBlank()).toList();
        if (target.getRole() != AgentRole.AGENT && target.getRole() != AgentRole.CHEF_EQUIPE) {
            throw new IllegalArgumentException("Seuls les chefs d'équipe et les agents reçoivent des quartiers.");
        }
        switch (actor.getRole()) {
            case ADMIN, SUPER_ADMIN -> { }
            case SUPERVISEUR -> {
                if (!isInTeamOf(target, actor)) {
                    throw new IllegalArgumentException("Ce compte ne fait pas partie de votre équipe.");
                }
                if (zone != null && !actor.supervisesZone(zone.getId())) {
                    throw new IllegalArgumentException("Cette zone ne vous est pas attribuée.");
                }
            }
            case CHEF_EQUIPE -> {
                if (target.getRole() != AgentRole.AGENT || target.getSuperviseur() == null
                        || !target.getSuperviseur().getId().equals(actor.getId())) {
                    throw new IllegalArgumentException("Cet agent ne fait pas partie de votre équipe.");
                }
                if (actor.getZone() == null) {
                    throw new IllegalArgumentException("Vous n'êtes affecté à aucune zone.");
                }
                // L'agent a une seule zone : celle choisie par le chef parmi les siennes, sinon
                // celle qui contient les communes / quartiers choisis, sinon sa zone principale.
                if (zone == null || !actor.worksInZone(zone.getId())) {
                    zone = actor.getWorkZones().stream()
                            .filter(z -> containsAll(z.getCommunes(), communeList) && containsAll(z.getQuartiers(), quartierList))
                            .findFirst().orElse(actor.getZone());
                }
                requireSubset(communeList, actor.getEffectiveCommunes(), "commune");
                requireSubset(quartierList, actor.getEffectiveQuartiers(), "quartier");
            }
            default -> throw new IllegalArgumentException("Vous n'avez pas les droits pour affecter une zone.");
        }
        if (zone == null && (!communeList.isEmpty() || !quartierList.isEmpty())) {
            throw new IllegalArgumentException("Choisissez d'abord une zone.");
        }
        if (zone != null) {
            requireSubset(communeList, zone.getCommunes(), "commune");
            requireSubset(quartierList, zone.getQuartiers(), "quartier");
        }
        target.setZone(zone);
        target.setAssignedTerritory(communeList, quartierList);
        return agentRepository.save(target);
    }

    /**
     * Zones d'un chef d'équipe (une ou plusieurs ; la première devient sa zone principale) et,
     * dans ces zones, communes / quartiers confiés (vides = toutes ses zones) :
     * ADMIN / SUPER_ADMIN, ou son superviseur dans les zones qu'il encadre.
     */
    @Transactional
    public Agent assignChefZones(UUID targetId, List<Zone> zones, List<String> communes, List<String> quartiers, Agent actor) {
        Agent target = getAgent(targetId);
        List<String> communeList = communes == null ? List.of() : communes.stream().filter(c -> c != null && !c.isBlank()).toList();
        List<String> quartierList = quartiers == null ? List.of() : quartiers.stream().filter(q -> q != null && !q.isBlank()).toList();
        List<Zone> zoneList = zones == null ? List.of() : zones.stream().distinct().toList();
        if (target.getRole() != AgentRole.CHEF_EQUIPE) {
            throw new IllegalArgumentException("Seul un chef d'équipe peut avoir plusieurs zones.");
        }
        switch (actor.getRole()) {
            case ADMIN, SUPER_ADMIN -> { }
            case SUPERVISEUR -> {
                if (!isInTeamOf(target, actor)) {
                    throw new IllegalArgumentException("Ce compte ne fait pas partie de votre équipe.");
                }
                zoneList.stream().filter(z -> !actor.supervisesZone(z.getId())).findFirst().ifPresent(z -> {
                    throw new IllegalArgumentException("La " + z.getName() + " ne vous est pas attribuée.");
                });
            }
            default -> throw new IllegalArgumentException("Vous n'avez pas les droits pour affecter une zone.");
        }
        if (zoneList.isEmpty() && (!communeList.isEmpty() || !quartierList.isEmpty())) {
            throw new IllegalArgumentException("Choisissez d'abord une zone.");
        }
        requireSubset(communeList, zoneList.stream().flatMap(z -> z.getCommunes().stream()).toList(), "commune");
        requireSubset(quartierList, zoneList.stream().flatMap(z -> z.getQuartiers().stream()).toList(), "quartier");
        target.setSupervisedZones(zoneList);
        target.setZone(zoneList.isEmpty() ? null : zoneList.get(0));
        target.setAssignedTerritory(communeList, quartierList);
        return agentRepository.save(target);
    }

    private static boolean containsAll(List<String> allowed, List<String> chosen) {
        Set<String> keys = allowed.stream().map(AgentService::placeKey).collect(Collectors.toSet());
        return chosen.stream().allMatch(c -> keys.contains(placeKey(c)));
    }

    private static void requireSubset(List<String> chosen, List<String> allowed, String what) {
        Set<String> keys = allowed.stream().map(AgentService::placeKey).collect(Collectors.toSet());
        chosen.stream().filter(c -> !keys.contains(placeKey(c))).findFirst().ifPresent(c -> {
            throw new IllegalArgumentException(("commune".equals(what) ? "La commune" : "Le quartier") + " « " + c + " » n'est pas dans votre périmètre.");
        });
    }

    private static String placeKey(String value) {
        return Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT);
    }

    // Blocage / déblocage d'un agent par son chef d'équipe (depuis l'app).
    @Transactional
    public Agent setActiveByChef(UUID agentId, boolean active, Agent chef) {
        Agent target = getAgent(agentId);
        if (chef.getRole() != AgentRole.CHEF_EQUIPE || target.getRole() != AgentRole.AGENT
                || target.getSuperviseur() == null || !target.getSuperviseur().getId().equals(chef.getId())) {
            throw new IllegalArgumentException("Cet agent ne fait pas partie de votre équipe.");
        }
        target.setActive(active);
        return agentRepository.save(target);
    }

    /** Matricule suivant : ONIP-00001, ONIP-00002... */
    public synchronized String nextMatricule() {
        int last = agentRepository.maxMatricule()
                .map(m -> Integer.parseInt(m.substring("ONIP-".length())))
                .orElse(0);
        return Identifiers.format(last + 1);
    }

    /** Matricule pour les comptes qui n'en ont pas encore (comptes créés avant les matricules). */
    @Transactional
    public int backfillMatricules() {
        List<Agent> missing = agentRepository.findByMatriculeIsNullOrderByCreatedAtAsc();
        for (Agent agent : missing) {
            agent.setMatricule(nextMatricule());
            agentRepository.saveAndFlush(agent);
        }
        return missing.size();
    }

    // Nouvel e-mail de connexion (ex. une personne qui vient d'en créer un) ; vide = connexion par
    // matricule uniquement. Le compte, ses fiches et ses affectations sont conservés.
    @Transactional
    public Agent changeUsername(UUID id, String rawUsername) {
        Agent agent = getAgent(id);
        String username = Identifiers.normalize(rawUsername);
        if (username.isEmpty() || username.equalsIgnoreCase(agent.getMatricule())) {
            username = agent.getMatricule();
        } else if (!Identifiers.isEmail(username)) {
            throw new IllegalArgumentException("L'adresse e-mail n'est pas valide (laissez vide pour une connexion par matricule)");
        }
        if (!username.equalsIgnoreCase(agent.getUsername()) && agentRepository.existsByUsernameIgnoreCase(username)) {
            throw new IllegalArgumentException("Un compte avec cet e-mail existe déjà");
        }
        agent.setUsername(username);
        return agentRepository.save(agent);
    }

    public Agent resetPassword(UUID id, String newPassword) {
        Agent agent = getAgent(id);
        agent.setPasswordHash(passwordEncoder.encode(newPassword));
        agent.setGeneratedPassword(newPassword);
        return agentRepository.save(agent);
    }

    public Agent changeOwnPassword(UUID id, String currentPassword, String newPassword) {
        Agent agent = getAgent(id);
        if (!passwordEncoder.matches(currentPassword, agent.getPasswordHash())) {
            throw new IllegalArgumentException("Mot de passe actuel incorrect");
        }
        agent.setPasswordHash(passwordEncoder.encode(newPassword));
        // Choisi par la personne elle-même, pas par un ADMIN : on ne le garde pas en clair (et le
        // dernier mot de passe généré automatiquement, affiché dans "Gérer", n'est plus valide —
        // on l'efface plutôt que de laisser un ADMIN croire qu'il fonctionne encore).
        agent.setGeneratedPassword(null);
        return agentRepository.save(agent);
    }

    // Suppression définitive (pas une désactivation) — réservée à l'ADMIN/SUPER_ADMIN, cf.
    // AgentAdminController#deleteAgent et SecurityConfig. Refusée si le compte a des ménages
    // enregistrés (orphelins sinon, ou simple échec sur la contrainte de clé étrangère) ou s'il
    // est le superviseur d'autres comptes (eux aussi orphelins de superviseur) : désactiver est
    // la bonne option dans ces cas, pas supprimer.
    public void deleteAgent(UUID id) {
        Agent agent = getAgent(id);
        if (householdRepository.existsByAgent_Id(id)) {
            throw new IllegalArgumentException(
                    "Impossible de supprimer : ce compte a des ménages enregistrés. Désactivez-le plutôt.");
        }
        if (siteRepository.existsByAgent_Id(id)) {
            throw new IllegalArgumentException(
                    "Impossible de supprimer : ce compte a des fiches de repérage de site. Désactivez-le plutôt.");
        }
        if (attendanceRepository.existsByAgent_Id(id)) {
            throw new IllegalArgumentException(
                    "Impossible de supprimer : ce compte a des présences enregistrées. Désactivez-le plutôt.");
        }
        if (agentRepository.existsBySuperviseur_Id(id)) {
            throw new IllegalArgumentException(
                    "Impossible de supprimer : ce compte encadre encore des agents. Réaffectez-les, puis désactivez-le plutôt.");
        }
        agentRepository.delete(agent);
    }

    public Agent updatePhoto(UUID id, byte[] photo, String contentType) {
        if (photo.length > MAX_PHOTO_SIZE) {
            throw new IllegalArgumentException("La photo dépasse la taille maximale autorisée (2 Mo)");
        }
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new IllegalArgumentException("Le fichier doit être une image");
        }
        // Seuls les formats affichés par tous les navigateurs : un HEIC/HEIF d'iPhone serait
        // enregistré mais resterait invisible dans le tableau de bord.
        String type = contentType.toLowerCase(Locale.ROOT);
        if (!DISPLAYABLE_PHOTO_TYPES.contains(type)) {
            throw new IllegalArgumentException("Format de photo non pris en charge : choisissez une image JPEG, PNG ou WebP");
        }
        Agent agent = getAgent(id);
        // Réduite à la taille d'un avatar (cf. AvatarImage) ; gardée telle quelle si illisible ici (WebP).
        AvatarImage.shrink(photo).ifPresentOrElse(
                small -> agent.setPhoto(small, "image/jpeg"), () -> agent.setPhoto(photo, type));
        return agentRepository.save(agent);
    }
}
