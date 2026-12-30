package com.onip.facm01.campagne;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.attendance.Attendance;
import com.onip.facm01.attendance.AttendanceRepository;
import com.onip.facm01.attendance.AttendanceService;
import com.onip.facm01.attendance.AttendanceStatus;
import com.onip.facm01.dashboard.DashboardService;
import com.onip.facm01.zone.Zone;
import com.onip.facm01.zone.ZoneRepository;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Campagnes d'adressage : création et cycle de vie (ADMIN, SUPER_ADMIN), équipe, et chiffres de
 * chaque campagne. Les foyers d'une campagne sont ceux enregistrés par ses membres pendant sa
 * période. Objectif : celui de chaque membre (par défaut celui de la campagne, 30 foyers par jour et par
 * agent), sur les jours ouvrables (lundi à samedi) ; un objectif total saisi pour la campagne prime.
 */
@Service
public class CampagneService {

    public static final int JOURS_GRAPHIQUE_MAX = 31;
    private static final DateTimeFormatter LABEL = DateTimeFormatter.ofPattern("EEE dd/MM", Locale.FRENCH);
    private static final Set<AgentRole> ROLES_EQUIPE = Set.of(AgentRole.SUPERVISEUR, AgentRole.CHEF_EQUIPE, AgentRole.AGENT);

    public record Jour(String label, int foyers, int objectif) {
        public boolean atteint() {
            return objectif > 0 && foyers >= objectif;
        }
    }

    /** Une ligne du tableau des membres. */
    /**
     * Une personne de l'équipe. superviseurId / superviseurNom : le superviseur de son équipe (lui-même
     * pour un superviseur, celui du chef pour un agent) ; chefId : son chef d'équipe (agents).
     */
    public record Ligne(Agent agent, String encadrant, int foyers, int joursTravailles, Integer moyenne,
                        int joursObjectif, Integer tauxPresence, UUID superviseurId, String superviseurNom, UUID chefId,
                        int objectif, boolean objectifPropre, LocalDate arrivee) {
        /** La moyenne atteint-elle l'objectif journalier de la personne ? */
        public boolean moyenneAtteinte() {
            return moyenne != null && objectif > 0 && moyenne >= objectif;
        }
    }

    /** Équipe d'un superviseur dans la campagne : lui (s'il en est membre), ses chefs puis leurs agents. */
    public record Groupe(UUID superviseurId, String superviseurNom, boolean superviseurMembre, List<Ligne> lignes,
                         int chefs, int agents, int foyers, Integer moyenne) {
    }

    /** Résumé d'une campagne (liste, accueil). */
    /**
     * objectifTotal : l'objectif retenu (saisi pour la campagne, sinon calculé) ; objectifCalcule :
     * somme des objectifs journaliers de l'équipe × jours ; objectifJourEquipe : cette somme par jour.
     */
    public record Resume(Campagne campagne, int membres, int agentsTerrain, int foyers, int objectifTotal,
                         int jourCourant, Integer joursPrevus, Integer rendement, int objectifCalcule,
                         int objectifJourEquipe) {
        public boolean objectifSaisi() {
            return campagne.getObjectifTotal() != null;
        }

        public int progression() {
            return objectifTotal == 0 ? 0 : Math.min(100, Math.round(foyers * 100f / objectifTotal));
        }
    }

    /** Tableau de bord complet d'une campagne. */
    public record Tableau(Resume resume, Integer tauxPresence, int quartiersCouverts, int quartiersPrevus,
                          List<Jour> jours, List<Ligne> lignes, List<CampagneMembre> equipe) {
        public int maxGraphique() {
            return Math.max(1, Math.round(jours.stream().mapToInt(j -> Math.max(j.foyers(), j.objectif())).max().orElse(1) * 1.15f));
        }

        /**
         * L'équipe regroupée par superviseur, dans l'ordre : superviseur, puis chaque chef d'équipe suivi
         * de ses agents, puis les agents sans chef membre. Les personnes sans superviseur connu forment
         * un dernier groupe.
         */
        public List<Groupe> groupes() {
            Map<UUID, List<Ligne>> parSup = new LinkedHashMap<>();
            Map<UUID, String> noms = new HashMap<>();
            List<Ligne> sansSup = new ArrayList<>();
            for (Ligne l : lignes) {
                if (l.superviseurId() == null) {
                    sansSup.add(l);
                } else {
                    parSup.computeIfAbsent(l.superviseurId(), k -> new ArrayList<>()).add(l);
                    noms.put(l.superviseurId(), l.superviseurNom());
                }
            }
            List<Groupe> out = new ArrayList<>();
            parSup.entrySet().stream()
                    .sorted(Comparator.comparing(e -> noms.get(e.getKey()), String.CASE_INSENSITIVE_ORDER))
                    .forEach(e -> out.add(groupe(e.getKey(), noms.get(e.getKey()), e.getValue())));
            if (!sansSup.isEmpty()) {
                out.add(groupe(null, null, sansSup));
            }
            return out;
        }

        private static Groupe groupe(UUID supId, String supNom, List<Ligne> ls) {
            Comparator<Ligne> parNom = Comparator.comparing(l -> l.agent().getFullName(), String.CASE_INSENSITIVE_ORDER);
            List<Ligne> ordre = new ArrayList<>();
            ls.stream().filter(l -> l.agent().getId().equals(supId)).forEach(ordre::add);
            List<Ligne> chefs = ls.stream().filter(l -> l.agent().getRole() == AgentRole.CHEF_EQUIPE).sorted(parNom).toList();
            Set<UUID> chefIds = new HashSet<>();
            for (Ligne chef : chefs) {
                chefIds.add(chef.agent().getId());
                ordre.add(chef);
                ls.stream().filter(l -> chef.agent().getId().equals(l.chefId()) && l.agent().getRole() != AgentRole.CHEF_EQUIPE)
                        .sorted(parNom).forEach(ordre::add);
            }
            ls.stream().filter(l -> !ordre.contains(l)).sorted(parNom).forEach(ordre::add);
            int agents = (int) ls.stream().filter(l -> l.agent().getRole() == AgentRole.AGENT).count();
            int foyers = ls.stream().mapToInt(Ligne::foyers).sum();
            int jours = ls.stream().mapToInt(Ligne::joursTravailles).sum();
            boolean membre = supId != null && ls.stream().anyMatch(l -> l.agent().getId().equals(supId));
            return new Groupe(supId, supNom, membre, ordre, chefs.size(), agents, foyers, jours == 0 ? null : Math.round((float) foyers / jours));
        }
    }

    /** Formulaire de création / modification. */
    public record Formulaire(String nom, String description, LocalDate dateDebut, LocalDate dateFin,
                             BigDecimal budget, List<UUID> zoneIds,
                             Integer menagesEstimes, Integer estimationExterne, String sourceEstimation,
                             Integer objectifTotal, Integer objectifJour) {
        public Formulaire(String nom, String description, LocalDate dateDebut, LocalDate dateFin,
                          BigDecimal budget, List<UUID> zoneIds) {
            this(nom, description, dateDebut, dateFin, budget, zoneIds, null, null, null, null, null);
        }

        public Formulaire(String nom, String description, LocalDate dateDebut, LocalDate dateFin,
                          BigDecimal budget, List<UUID> zoneIds,
                          Integer menagesEstimes, Integer estimationExterne, String sourceEstimation) {
            this(nom, description, dateDebut, dateFin, budget, zoneIds, menagesEstimes, estimationExterne, sourceEstimation, null, null);
        }
    }

    /** Objectif journalier d'une personne : de 0 à OBJECTIF_JOUR_MAX foyers. */
    public static final int OBJECTIF_JOUR_MAX = 500;

    private final CampagneRepository repository;
    private final CampagneMembreRepository membres;
    private final AgentRepository agentRepository;
    private final ZoneRepository zoneRepository;
    private final AttendanceRepository attendanceRepository;
    private final NamedParameterJdbcTemplate jdbc;

    private final com.onip.facm01.contrat.BaremeRepository baremes;

    public CampagneService(CampagneRepository repository, CampagneMembreRepository membres, AgentRepository agentRepository,
                           ZoneRepository zoneRepository, AttendanceRepository attendanceRepository,
                           NamedParameterJdbcTemplate jdbc, com.onip.facm01.contrat.BaremeRepository baremes) {
        this.baremes = baremes;
        this.repository = repository;
        this.membres = membres;
        this.agentRepository = agentRepository;
        this.zoneRepository = zoneRepository;
        this.attendanceRepository = attendanceRepository;
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- droits

    public static boolean peutGerer(AgentRole role) {
        return role == AgentRole.SUPER_ADMIN || role == AgentRole.ADMIN || role == AgentRole.DGA_TECH;
    }

    /** Le superviseur et le chef d'équipe ne voient que les campagnes dont ils sont membres. */
    private static boolean voitTout(AgentRole role) {
        return role != AgentRole.SUPERVISEUR && role != AgentRole.CHEF_EQUIPE && role != AgentRole.AGENT;
    }

    @Transactional(readOnly = true)
    public List<Campagne> visibles(Agent viewer) {
        if (voitTout(viewer.getRole())) {
            return repository.findAllByOrderByDateDebutDesc();
        }
        if (viewer.getRole() == AgentRole.AGENT) {
            return List.of();
        }
        // Campagnes chargées ici : la page les lit après la transaction (open-in-view désactivé).
        return membres.findByAgent_Id(viewer.getId()).stream().map(CampagneMembre::getCampagne)
                .map(c -> (Campagne) org.hibernate.Hibernate.unproxy(c))
                .sorted(Comparator.comparing(Campagne::getDateDebut).reversed()).toList();
    }

    /** La campagne, si ce compte peut la voir ; sinon null (404). */
    @Transactional(readOnly = true)
    public Campagne visible(Agent viewer, UUID id) {
        Campagne c = repository.findById(id).orElse(null);
        if (c == null || viewer.getRole() == AgentRole.AGENT) {
            return null;
        }
        if (voitTout(viewer.getRole()) || membres.findByCampagne_IdAndAgent_Id(id, viewer.getId()).isPresent()) {
            return c;
        }
        return null;
    }

    public Campagne get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Campagne introuvable."));
    }

    // ---------------------------------------------------------------- création et cycle de vie

    @Transactional
    public Campagne creer(Formulaire f, String par) {
        verifier(f);
        Campagne c = new Campagne(UUID.randomUUID(), f.nom().strip(), f.dateDebut(), par);
        appliquer(c, f);
        return repository.save(c);
    }

    @Transactional
    public Campagne modifier(UUID id, Formulaire f) {
        Campagne c = get(id);
        if (!c.isOuverte()) {
            throw new IllegalArgumentException("Une campagne clôturée ne peut plus être modifiée.");
        }
        verifier(f);
        c.setNom(f.nom().strip());
        c.setDateDebut(f.dateDebut());
        appliquer(c, f);
        return repository.save(c);
    }

    private void appliquer(Campagne c, Formulaire f) {
        c.setDescription(f.description() == null || f.description().isBlank() ? null : f.description().strip());
        c.setDateFin(f.dateFin());
        c.setBudget(f.budget());
        c.setMenagesEstimes(f.menagesEstimes());
        c.setEstimationExterne(f.estimationExterne());
        c.setSourceEstimation(f.estimationExterne() == null || f.sourceEstimation() == null || f.sourceEstimation().isBlank()
                ? null : f.sourceEstimation().strip());
        c.setObjectifTotal(f.objectifTotal());
        if (f.objectifJour() != null) {
            c.setObjectifJour(f.objectifJour());
        }
        c.getZones().clear();
        if (f.zoneIds() != null && !f.zoneIds().isEmpty()) {
            c.getZones().addAll(zoneRepository.findAllById(f.zoneIds()));
        }
    }

    private static void verifier(Formulaire f) {
        if (f.nom() == null || f.nom().isBlank()) {
            throw new IllegalArgumentException("Le nom de la campagne est obligatoire.");
        }
        if (f.nom().strip().length() > 120) {
            throw new IllegalArgumentException("Le nom de la campagne est trop long (120 caractères au plus).");
        }
        if (f.dateDebut() == null) {
            throw new IllegalArgumentException("La date de début est obligatoire.");
        }
        if (f.dateFin() != null && f.dateFin().isBefore(f.dateDebut())) {
            throw new IllegalArgumentException("La date de fin doit être après la date de début.");
        }
        if (f.budget() != null && f.budget().signum() < 0) {
            throw new IllegalArgumentException("Le budget ne peut pas être négatif.");
        }
        if (f.menagesEstimes() != null && f.menagesEstimes() < 0) {
            throw new IllegalArgumentException("Le nombre estimatif de ménages ne peut pas être négatif.");
        }
        if (f.estimationExterne() != null && f.estimationExterne() < 0) {
            throw new IllegalArgumentException("L'estimation externe ne peut pas être négative.");
        }
        if (f.objectifTotal() != null && f.objectifTotal() < 0) {
            throw new IllegalArgumentException("L'objectif de foyers de la campagne ne peut pas être négatif.");
        }
        if (f.objectifJour() != null && (f.objectifJour() < 1 || f.objectifJour() > OBJECTIF_JOUR_MAX)) {
            throw new IllegalArgumentException("L'objectif par jour et par agent doit être entre 1 et " + OBJECTIF_JOUR_MAX + ".");
        }
        if (f.sourceEstimation() != null && f.sourceEstimation().strip().length() > 120) {
            throw new IllegalArgumentException("La source de l'estimation est trop longue (120 caractères au plus).");
        }
    }

    @Transactional
    public Campagne demarrer(UUID id) {
        Campagne c = get(id);
        if (c.getStatut() != CampagneStatut.PREPARATION) {
            throw new IllegalArgumentException("Seule une campagne en préparation peut être démarrée.");
        }
        if (c.getDateDebut().isAfter(AttendanceService.today())) {
            throw new IllegalArgumentException("La date de début (" + c.getDateDebut() + ") n'est pas encore arrivée.");
        }
        c.setStatut(CampagneStatut.EN_COURS);
        return repository.save(c);
    }

    @Transactional
    public Campagne cloturer(UUID id, String par) {
        Campagne c = get(id);
        if (c.getStatut() != CampagneStatut.EN_COURS) {
            throw new IllegalArgumentException("Seule une campagne en cours peut être clôturée.");
        }
        LocalDate today = AttendanceService.today();
        if (c.getDateFin() == null || c.getDateFin().isAfter(today)) {
            c.setDateFin(today);
        }
        c.cloturer(par);
        return repository.save(c);
    }

    // ---------------------------------------------------------------- équipe

    @Transactional(readOnly = true)
    public List<CampagneMembre> membres(UUID campagneId) {
        return membres.findByCampagne_Id(campagneId);
    }

    /** Catégories de la grille de rémunération de la campagne, dans l'ordre alphabétique. */
    @Transactional(readOnly = true)
    public List<String> categories(UUID campagneId) {
        return baremes.findByCampagne_IdOrderByFonctionAsc(campagneId).stream()
                .map(com.onip.facm01.contrat.Bareme::getFonction).toList();
    }

    /** Catégorie de la grille au libellé exact (null si vide) ; refusée si elle n'est pas dans la grille. */
    private String categorieDeLaGrille(UUID campagneId, String categorie) {
        if (categorie == null || categorie.isBlank()) {
            return null;
        }
        String k = com.onip.facm01.contrat.GrilleService.cle(categorie);
        return categories(campagneId).stream().filter(x -> com.onip.facm01.contrat.GrilleService.cle(x).equals(k)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("La catégorie « " + categorie.trim()
                        + " » n'est pas dans la grille de rémunération de la campagne."));
    }

    /** Catégorie d'une personne de l'équipe (ligne de la grille selon laquelle elle est payée) ; vide = aucune. */
    @Transactional
    public CampagneMembre fixerCategorie(UUID campagneId, UUID agentId, String categorie) {
        Campagne c = get(campagneId);
        if (c.getStatut() == CampagneStatut.CLOTUREE) {
            throw new IllegalArgumentException("La campagne est clôturée : les catégories ne changent plus.");
        }
        CampagneMembre m = membres.findByCampagne_IdAndAgent_Id(campagneId, agentId)
                .orElseThrow(() -> new IllegalArgumentException("Cette personne n'est pas dans l'équipe de la campagne."));
        m.setCategorie(categorieDeLaGrille(campagneId, categorie));
        return membres.save(m);
    }

    /** Objectif journalier d'une personne de l'équipe ; null = revenir à l'objectif par défaut. */
    @Transactional
    public CampagneMembre fixerObjectif(UUID campagneId, UUID agentId, Integer objectif) {
        Campagne c = get(campagneId);
        if (!c.isOuverte()) {
            throw new IllegalArgumentException("La campagne est clôturée : les objectifs ne changent plus.");
        }
        if (objectif != null && (objectif < 0 || objectif > OBJECTIF_JOUR_MAX)) {
            throw new IllegalArgumentException("L'objectif doit être entre 0 et " + OBJECTIF_JOUR_MAX + " foyers par jour.");
        }
        CampagneMembre m = membres.findByCampagne_IdAndAgent_Id(campagneId, agentId)
                .orElseThrow(() -> new IllegalArgumentException("Cette personne n'est pas dans l'équipe de la campagne."));
        m.setObjectifJour(objectif);
        return membres.save(m);
    }

    /**
     * Comptes qu'on peut ajouter : superviseurs, chefs d'équipe et agents actifs, hors ceux encore
     * pris par une autre campagne ouverte qui ne finit pas avant le début de celle-ci.
     */
    @Transactional(readOnly = true)
    /**
     * Personne proposée pour l'équipe, quelle que soit sa zone. État : NON_AFFECTE (dans aucune
     * campagne ouverte), LIBRE (sa campagne actuelle finit avant le début de celle-ci), BIENTOT (sa
     * campagne actuelle déborde sur le début de celle-ci mais finit avant sa fin : ajoutée tout de
     * suite, elle n'y compte qu'à partir du lendemain) ou PRIS (occupée jusqu'à la fin ou sans date
     * de fin : montrée, pas sélectionnable).
     */
    public record Candidat(Agent agent, String etat, String detail, String zone, String equipe) {
        public boolean selectionnable() {
            return !"PRIS".equals(etat) && !"MEMBRE".equals(etat);
        }
    }

    /** Bloc d'ajout : l'équipe d'un superviseur (superviseur vide = sans superviseur), dans l'ordre
     *  superviseur, chaque chef d'équipe suivi de ses agents, puis les agents sans chef. */
    public record BlocCandidats(String superviseur, List<Candidat> personnes) {
        public long chefs() {
            return personnes.stream().filter(k -> k.agent().getRole() == AgentRole.CHEF_EQUIPE).count();
        }

        public long agents() {
            return personnes.stream().filter(k -> k.agent().getRole() == AgentRole.AGENT).count();
        }

        /** Initiales du superviseur pour la pastille du cadre (« — » sans superviseur). */
        public String initiales() {
            String[] mots = superviseur.trim().split("\\s+");
            if (superviseur.isBlank()) return "—";
            String i = mots[0].substring(0, 1) + (mots.length > 1 ? mots[mots.length - 1].substring(0, 1) : "");
            return i.toUpperCase(java.util.Locale.ROOT);
        }
    }

    /**
     * Candidats regroupés par équipe de superviseur, avec les membres déjà dans la campagne (état
     * MEMBRE, grisés) pour voir l'équipe entière. Seules les équipes qui ont quelqu'un à ajouter
     * ou encore pris ailleurs sont montrées.
     */
    @Transactional(readOnly = true)
    public List<BlocCandidats> blocsCandidats(Campagne c) {
        List<Candidat> tous = new ArrayList<>(candidatsTous(c));
        membres.findByCampagne_Id(c.getId()).forEach(m -> {
            Agent a = m.getAgent();
            Agent sup = superviseurDe(a);
            tous.add(new Candidat(a, "MEMBRE", "Déjà dans cette campagne", zoneLibelle(a), sup == null ? "" : sup.getFullName()));
        });
        Map<UUID, List<Candidat>> parSup = new java.util.LinkedHashMap<>();
        Map<UUID, String> noms = new HashMap<>();
        List<Candidat> sansSup = new ArrayList<>();
        for (Candidat k : tous) {
            Agent sup = superviseurDe(k.agent());
            if (sup == null) {
                sansSup.add(k);
            } else {
                parSup.computeIfAbsent(sup.getId(), x -> new ArrayList<>()).add(k);
                noms.put(sup.getId(), sup.getFullName());
            }
        }
        List<BlocCandidats> out = new ArrayList<>();
        parSup.forEach((id, liste) -> out.add(new BlocCandidats(noms.get(id), ordonner(liste))));
        out.sort(Comparator.comparing(BlocCandidats::superviseur, String.CASE_INSENSITIVE_ORDER));
        if (!sansSup.isEmpty()) {
            out.add(new BlocCandidats("", ordonner(sansSup)));
        }
        out.removeIf(b -> b.personnes().stream().allMatch(k -> "MEMBRE".equals(k.etat())));
        return out;
    }

    /** Superviseur, puis chaque chef d'équipe suivi de ses agents, puis les autres (par nom). */
    private static List<Candidat> ordonner(List<Candidat> liste) {
        Comparator<Candidat> parNom = Comparator.comparing(k -> k.agent().getFullName(), String.CASE_INSENSITIVE_ORDER);
        List<Candidat> out = new ArrayList<>();
        liste.stream().filter(k -> k.agent().getRole() == AgentRole.SUPERVISEUR).sorted(parNom).forEach(out::add);
        Set<UUID> places = new HashSet<>();
        out.forEach(k -> places.add(k.agent().getId()));
        liste.stream().filter(k -> k.agent().getRole() == AgentRole.CHEF_EQUIPE).sorted(parNom).forEach(chef -> {
            out.add(chef);
            places.add(chef.agent().getId());
            liste.stream().filter(k -> k.agent().getRole() == AgentRole.AGENT && chefDe(k.agent()) != null
                            && chefDe(k.agent()).getId().equals(chef.agent().getId()))
                    .sorted(parNom).forEach(k -> { out.add(k); places.add(k.agent().getId()); });
        });
        liste.stream().filter(k -> !places.contains(k.agent().getId())).sorted(parNom).forEach(out::add);
        return out;
    }

    private static String zoneLibelle(Agent a) {
        List<Zone> zs = a.getRole() == AgentRole.AGENT || a.getSupervisedZones().isEmpty()
                ? (a.getZone() == null ? List.of() : List.of(a.getZone())) : a.getSupervisedZones();
        return zs.isEmpty() ? "Sans zone" : "Zone " + String.join(", ", zs.stream()
                .map(z -> z.getCode() == null ? z.getName() : z.getCode()).toList());
    }

    @Transactional(readOnly = true)
    public List<Candidat> candidatsTous(Campagne c) {
        Set<UUID> deja = new HashSet<>();
        membres.findByCampagne_Id(c.getId()).forEach(m -> deja.add(m.getAgent().getId()));
        List<Agent> tous = agentRepository.findAll().stream()
                .filter(a -> a.isActive() && ROLES_EQUIPE.contains(a.getRole()) && !deja.contains(a.getId()))
                .toList();
        Map<UUID, List<CampagneMembre>> ailleurs = new HashMap<>();
        membres.findOuvertesForAgents(tous.stream().map(Agent::getId).toList()).stream()
                .filter(m -> !m.getCampagne().getId().equals(c.getId()))
                .forEach(m -> ailleurs.computeIfAbsent(m.getAgent().getId(), k -> new ArrayList<>()).add(m));
        java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
        List<Candidat> out = new ArrayList<>();
        for (Agent a : tous) {
            List<CampagneMembre> siennes = ailleurs.getOrDefault(a.getId(), List.of());
            // Campagne qui retient le plus longtemps (sans date de fin d'abord) : c'est elle qui décide.
            CampagneMembre pris = siennes.stream().filter(m -> chevauche(m.getCampagne(), c))
                    .max(Comparator.comparing(m -> m.getCampagne().getDateFin() == null ? LocalDate.MAX : m.getCampagne().getDateFin()))
                    .orElse(null);
            String etat, detail;
            if (siennes.isEmpty()) {
                etat = "NON_AFFECTE";
                detail = "Non affecté à une campagne";
            } else if (pris != null) {
                LocalDate arrivee = arrivee(siennes, c);
                etat = arrivee == null ? "PRIS" : "BIENTOT";
                detail = resteDans(pris.getCampagne()) + (arrivee == null ? "" : " : arrivée le " + arrivee.format(f));
            } else {
                Campagne actuelle = siennes.get(0).getCampagne();
                etat = "LIBRE";
                detail = "Sa campagne « " + actuelle.getNom() + " » finit le " + actuelle.getDateFin().format(f) + ", avant le début";
            }
            String zone = zoneLibelle(a);
            Agent sup = superviseurDe(a);
            out.add(new Candidat(a, etat, detail, zone, sup == null ? "" : sup.getFullName()));
        }
        out.sort(Comparator.comparing(Candidat::zone)
                .thenComparing(Candidat::equipe, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(x -> x.agent().getRole().ordinal())
                .thenComparing(x -> x.agent().getFullName(), String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /** Chef d'équipe d'une zone de la campagne, avec le nombre de ses agents membres de la campagne. */
    public record ChefZone(Agent chef, long agents) {
    }

    /**
     * Zone de la campagne : quartiers couverts (foyers enregistrés par l'équipe pendant la campagne,
     * nombre par quartier), quartiers restants, superviseurs et chefs d'équipe de la campagne qui y
     * sont affectés.
     */
    public record ZoneCampagne(Zone zone, Map<String, Integer> couverts, List<String> restants,
                               List<Agent> superviseurs, List<ChefZone> chefs) {
        public int total() {
            return couverts.size() + restants.size();
        }
    }

    @Transactional(readOnly = true)
    public List<ZoneCampagne> zonesCampagne(Campagne c) {
        List<CampagneMembre> equipe = membres.findByCampagne_Id(c.getId());
        // Foyers de l'équipe pendant la campagne, par quartier (en majuscules).
        Map<String, Integer> parQuartier = new HashMap<>();
        LocalDate auj = com.onip.facm01.attendance.AttendanceService.today();
        if (!equipe.isEmpty() && !c.getDateDebut().isAfter(auj)) {
            LocalDate fin = c.getDateFin() != null && c.getDateFin().isBefore(auj) ? c.getDateFin() : auj;
            MapSqlParameterSource p = new MapSqlParameterSource()
                    .addValue("ids", equipe.stream().map(m -> m.getAgent().getId()).toList())
                    .addValue("from", Timestamp.from(c.getDateDebut().atStartOfDay(DashboardService.ZONE).toInstant()))
                    .addValue("to", Timestamp.from(fin.plusDays(1).atStartOfDay(DashboardService.ZONE).toInstant()));
            for (Map<String, Object> r : jdbc.queryForList("select upper(trim(quartier)) as q, count(*) as n from households "
                    + "where archived = false and agent_id in (:ids) and created_at >= :from and created_at < :to "
                    + "and quartier is not null and trim(quartier) <> '' group by upper(trim(quartier))", p)) {
                parQuartier.put((String) r.get("q"), ((Number) r.get("n")).intValue());
            }
        }
        List<ZoneCampagne> out = new ArrayList<>();
        for (Zone z : c.getZones().stream().sorted(Comparator.comparing(Zone::getCode, Comparator.nullsLast(String::compareTo))).toList()) {
            Map<String, Integer> couverts = new java.util.LinkedHashMap<>();
            List<String> restants = new ArrayList<>();
            for (String q : z.getQuartiers()) {
                Integer n = parQuartier.get(q.strip().toUpperCase(Locale.ROOT));
                if (n != null) couverts.put(q, n); else restants.add(q);
            }
            List<Agent> sups = new ArrayList<>();
            List<ChefZone> chefs = new ArrayList<>();
            for (CampagneMembre m : equipe) {
                Agent a = m.getAgent();
                boolean ici = (a.getZone() != null && a.getZone().getId().equals(z.getId()))
                        || a.getSupervisedZones().stream().anyMatch(x -> x.getId().equals(z.getId()));
                if (!ici) continue;
                if (a.getRole() == AgentRole.SUPERVISEUR) {
                    sups.add(a);
                } else if (a.getRole() == AgentRole.CHEF_EQUIPE) {
                    long n = equipe.stream().filter(x -> x.getAgent().getRole() == AgentRole.AGENT
                            && x.getAgent().getSuperviseur() != null && x.getAgent().getSuperviseur().getId().equals(a.getId())).count();
                    chefs.add(new ChefZone(a, n));
                }
            }
            sups.sort(Comparator.comparing(Agent::getFullName, String.CASE_INSENSITIVE_ORDER));
            chefs.sort(Comparator.comparing((ChefZone x) -> x.chef().getFullName(), String.CASE_INSENSITIVE_ORDER));
            out.add(new ZoneCampagne(z, couverts, restants, sups, chefs));
        }
        return out;
    }

    /** Personnes sélectionnables pour l'équipe : non affectées, ou libres à la date de début. */
    @Transactional(readOnly = true)
    public List<Agent> candidats(Campagne c) {
        return candidatsTous(c).stream().filter(Candidat::selectionnable).map(Candidat::agent).toList();
    }

    /**
     * L'autre campagne occupe encore la personne au début de la nouvelle : elle n'a pas de date de
     * fin, ou elle finit le jour où la nouvelle commence ou après.
     */
    static boolean chevauche(Campagne actuelle, Campagne nouvelle) {
        return !actuelle.getId().equals(nouvelle.getId())
                && (actuelle.getDateFin() == null || !actuelle.getDateFin().isBefore(nouvelle.getDateDebut()));
    }

    /**
     * Jour d'arrivée dans la nouvelle campagne d'une personne encore prise ailleurs à son début :
     * lendemain de la fin de ses autres campagnes, si elles ont toutes une date de fin, qu'il lui
     * reste moins de {@value #JOURS_FIN_PROCHE} jours à y faire au début de la nouvelle (ou aujourd'hui si
     * elle a déjà commencé), et que ce
     * jour tombe avant la fin de la nouvelle. Null : la personne reste prise.
     */
    /** Une personne qui finit sa campagne moins de 7 jours après le début de la nouvelle peut y être ajoutée. */
    static final int JOURS_FIN_PROCHE = 7;

    static LocalDate arrivee(Collection<CampagneMembre> siennes, Campagne nouvelle) {
        LocalDate fin = null;
        for (CampagneMembre m : siennes) {
            Campagne a = m.getCampagne();
            if (!chevauche(a, nouvelle)) {
                continue;
            }
            if (a.getDateFin() == null) {
                return null;
            }
            fin = fin == null || a.getDateFin().isAfter(fin) ? a.getDateFin() : fin;
        }
        if (fin == null) {
            return null;
        }
        // Jours restants comptés depuis le début de la nouvelle campagne, ou depuis aujourd'hui si elle
        // a déjà commencé (une campagne en cours accueille qui finit la sienne dans les prochains jours).
        LocalDate auj = com.onip.facm01.attendance.AttendanceService.today();
        LocalDate depuis = nouvelle.getDateDebut().isAfter(auj) ? nouvelle.getDateDebut() : auj;
        long reste = java.time.temporal.ChronoUnit.DAYS.between(depuis, fin) + 1;
        if (reste >= JOURS_FIN_PROCHE) {
            return null;
        }
        LocalDate j = fin.plusDays(1);
        return nouvelle.getDateFin() != null && j.isAfter(nouvelle.getDateFin()) ? null : j;
    }

    /** « Il lui reste 12 jour(s) dans « Y » (jusqu'au 31/01/2027) », pour la liste des personnes à ajouter. */
    static String resteDans(Campagne a) {
        if (a.getDateFin() == null) {
            return "Pris par « " + a.getNom() + " », sans date de fin";
        }
        LocalDate auj = com.onip.facm01.attendance.AttendanceService.today();
        LocalDate depuis = a.getDateDebut().isAfter(auj) ? a.getDateDebut() : auj;
        long jours = java.time.temporal.ChronoUnit.DAYS.between(depuis, a.getDateFin()) + 1;
        return "Il lui reste " + Math.max(jours, 0) + " jour(s) dans « " + a.getNom() + " » (jusqu'au "
                + a.getDateFin().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ")";
    }

    /** « X a encore 12 jour(s) dans sa campagne actuelle « Y » (jusqu'au 31/01/2027) ». */
    static String encorePris(CampagneMembre m) {
        Campagne a = m.getCampagne();
        String qui = m.getAgent().getFullName();
        if (a.getDateFin() == null) {
            return qui + " est dans la campagne « " + a.getNom() + " », sans date de fin";
        }
        LocalDate auj = com.onip.facm01.attendance.AttendanceService.today();
        LocalDate depuis = a.getDateDebut().isAfter(auj) ? a.getDateDebut() : auj;
        long jours = java.time.temporal.ChronoUnit.DAYS.between(depuis, a.getDateFin()) + 1;
        return qui + " a encore " + Math.max(jours, 0) + " jour(s) dans sa campagne actuelle « " + a.getNom()
                + " » (jusqu'au " + a.getDateFin().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ")";
    }

    private static Set<UUID> zoneIds(Campagne c) {
        Set<UUID> zones = new HashSet<>();
        c.getZones().forEach(z -> zones.add(z.getId()));
        return zones;
    }

    /**
     * Compte affecté à l'une des zones de la campagne : sa zone, ou l'une des zones qu'il encadre
     * (superviseur, chef d'équipe). Une campagne sans zone n'impose aucun filtre.
     */
    static boolean dansLesZones(Agent a, Set<UUID> zones) {
        if (zones.isEmpty()) {
            return true;
        }
        if (a.getZone() != null && zones.contains(a.getZone().getId())) {
            return true;
        }
        return a.getSupervisedZones().stream().anyMatch(z -> zones.contains(z.getId()));
    }

    /** Résultat d'un ajout : nombre de personnes ajoutées, superviseurs laissés de côté (déjà ailleurs). */
    public record Ajout(int ajoutes, List<String> superviseursIgnores, List<String> arrivees) {
        public Ajout(int ajoutes, List<String> superviseursIgnores) {
            this(ajoutes, superviseursIgnores, List.of());
        }
    }

    /** Comme {@link #ajouter}, en ne rendant que le nombre de comptes ajoutés. */
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public int ajouterMembres(UUID id, Collection<UUID> agentIds, boolean equipes, String par) {
        return ajouter(id, agentIds, equipes, par).ajoutes();
    }

    /**
     * Ajoute des personnes à l'équipe de la campagne. Avec « équipes » : les chefs d'équipe et agents
     * d'un superviseur, les agents d'un chef d'équipe, et le superviseur de chaque chef d'équipe choisi
     * (une équipe part avec son superviseur). Un superviseur déjà pris par une autre campagne ouverte
     * est laissé de côté sans bloquer l'équipe ; il est signalé. Tout autre compte encore pris par une
     * autre campagne ouverte est refusé, sauf si celle-ci finit avant le début de la nouvelle : une
     * même journée ne doit pas compter pour deux campagnes.
     * Les refus arrivent avant toute écriture : ils n'annulent pas la transaction de l'appelant
     * (un contrat enregistré reste enregistré si la personne ne peut pas rejoindre l'équipe).
     */
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public Ajout ajouter(UUID id, Collection<UUID> agentIds, boolean equipes, String par) {
        return ajouter(id, agentIds, equipes, null, par);
    }

    /** Avec la catégorie (ligne de la grille) donnée à toutes les personnes ajoutées. */
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public Ajout ajouter(UUID id, Collection<UUID> agentIds, boolean equipes, String categorie, String par) {
        return ajouter(id, agentIds, equipes, categorie, null, par);
    }

    /**
     * Les personnes venant d'une autre zone (ou sans zone) passent dans une zone de la campagne :
     * la seule, ou celle choisie (zoneId) quand la campagne en a plusieurs. L'équipe d'une personne
     * venant d'ailleurs la suit ; celle d'une personne déjà dans les zones de la campagne ne part que
     * pour ses membres déjà dans ces zones.
     */
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public Ajout ajouter(UUID id, Collection<UUID> agentIds, boolean equipes, String categorie, UUID zoneId, String par) {
        Campagne c = get(id);
        String cat = categorieDeLaGrille(id, categorie);
        List<String> categoriesGrille = categories(id);
        if (!c.isOuverte()) {
            throw new IllegalArgumentException("Une campagne clôturée ne peut plus changer d'équipe.");
        }
        if (agentIds == null || agentIds.isEmpty()) {
            throw new IllegalArgumentException("Choisissez au moins une personne à ajouter.");
        }
        Set<UUID> zones = zoneIds(c);
        Set<Agent> choisis = new LinkedHashSet<>(agentRepository.findAllById(agentIds));
        Set<UUID> superieurs = new HashSet<>();
        Set<UUID> restent = new HashSet<>();
        if (equipes) {
            for (Agent a : List.copyOf(choisis)) {
                // Venu d'une autre zone : toute son équipe le suit.
                boolean suit = !dansLesZones(a, zones);
                List<Agent> equipe = new ArrayList<>();
                Agent sup = a.getRole() == AgentRole.CHEF_EQUIPE ? a.getSuperviseur() : null;
                if (sup != null && sup.getRole() == AgentRole.SUPERVISEUR && !choisis.contains(sup)) {
                    equipe.add(sup);
                    superieurs.add(sup.getId());
                }
                for (Agent sub : agentRepository.findBySuperviseur_Id(a.getId())) {
                    equipe.add(sub);
                    if (sub.getRole() == AgentRole.CHEF_EQUIPE) {
                        equipe.addAll(agentRepository.findBySuperviseur_Id(sub.getId()));
                    }
                }
                for (Agent x : equipe) {
                    if (!choisis.contains(x)) {
                        choisis.add(x);
                        if (!suit && !dansLesZones(x, zones)) {
                            restent.add(x.getId());
                        }
                    }
                }
            }
        }
        Set<UUID> deja = new HashSet<>();
        membres.findByCampagne_Id(id).forEach(m -> deja.add(m.getAgent().getId()));
        List<Agent> aAjouter = choisis.stream()
                .filter(a -> a.isActive() && ROLES_EQUIPE.contains(a.getRole()) && !deja.contains(a.getId())
                        && !restent.contains(a.getId()))
                .toList();
        if (aAjouter.isEmpty()) {
            throw new IllegalArgumentException("Personne à ajouter : ces comptes sont déjà dans l'équipe ou inactifs.");
        }
        // Zone d'arrivée des personnes venant d'ailleurs.
        Zone cible = null;
        if (!zones.isEmpty() && aAjouter.stream().anyMatch(a -> !dansLesZones(a, zones))) {
            if (zoneId != null) {
                cible = zoneDeLaCampagne(c, zoneId);
            } else if (c.getZones().size() == 1) {
                cible = c.getZones().iterator().next();
            } else {
                throw new IllegalArgumentException("Choisissez la zone de la campagne où vont les personnes venant d'une autre zone.");
            }
        }
        List<CampagneMembre> touts = membres.findOuvertesForAgents(aAjouter.stream().map(Agent::getId).toList()).stream()
                .filter(m -> chevauche(m.getCampagne(), c))
                .toList();
        // Encore pris au début mais libre avant la fin : ajouté, il arrive le lendemain de sa fin.
        Map<UUID, LocalDate> arrivees = new HashMap<>();
        Map<UUID, List<CampagneMembre>> parAgent = new HashMap<>();
        touts.forEach(m -> parAgent.computeIfAbsent(m.getAgent().getId(), k -> new ArrayList<>()).add(m));
        parAgent.forEach((agentId, liste) -> {
            LocalDate j = arrivee(liste, c);
            if (j != null) {
                arrivees.put(agentId, j);
            }
        });
        List<CampagneMembre> ailleurs = touts.stream().filter(m -> !arrivees.containsKey(m.getAgent().getId())).toList();
        // Superviseur ajouté d'office avec une équipe mais déjà pris ailleurs : on le laisse de côté.
        List<String> ignores = ailleurs.stream().filter(m -> superieurs.contains(m.getAgent().getId()))
                .map(CampagneService::encorePris).distinct().toList();
        Set<UUID> ignoresIds = new HashSet<>();
        ailleurs.stream().filter(m -> superieurs.contains(m.getAgent().getId())).forEach(m -> ignoresIds.add(m.getAgent().getId()));
        List<String> conflits = ailleurs.stream().filter(m -> !superieurs.contains(m.getAgent().getId()))
                .map(CampagneService::encorePris)
                .toList();
        if (!conflits.isEmpty()) {
            throw new IllegalArgumentException(String.join(" ; ", conflits) + ". La nouvelle campagne commence le "
                    + c.getDateDebut().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                    + " : affectation possible quand la campagne actuelle finit moins de " + JOURS_FIN_PROCHE
                    + " jours après ce début (la personne arrive alors le lendemain de sa fin).");
        }
        List<Agent> retenus = aAjouter.stream().filter(a -> !ignoresIds.contains(a.getId())).toList();
        Zone z = cible;
        java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
        List<String> arrivent = new ArrayList<>();
        retenus.forEach(a -> {
            LocalDate arrivee = arrivees.get(a.getId());
            // Celui qui finit encore sa campagne garde sa zone jusqu'à son arrivée : elle change alors toute seule.
            boolean change = z != null && !dansLesZones(a, zones);
            if (change && arrivee == null) {
                appliquerZone(c, a, z);
                agentRepository.save(a);
            }
            CampagneMembre m = new CampagneMembre(c, a, par);
            // Sans catégorie choisie : celle de la grille qui correspond à son rôle.
            m.setCategorie(cat != null ? cat : com.onip.facm01.contrat.GrilleService.categorieAffectation(categoriesGrille, a.getRole()));
            m.setDateArrivee(arrivee);
            if (change && arrivee != null) {
                m.setZoneArrivee(z);
            }
            membres.save(m);
            if (arrivee != null) {
                arrivent.add(a.getFullName() + " le " + arrivee.format(f));
            }
        });
        return new Ajout(retenus.size(), ignores, arrivent);
    }

    @Transactional
    public void retirerMembre(UUID id, UUID agentId) {
        Campagne c = get(id);
        if (!c.isOuverte()) {
            throw new IllegalArgumentException("Une campagne clôturée ne peut plus changer d'équipe.");
        }
        membres.findByCampagne_IdAndAgent_Id(id, agentId).ifPresent(membres::delete);
    }

    /** Chef d'équipe d'un agent (null si l'agent n'est pas rattaché à un chef). */
    public static Agent chefDe(Agent a) {
        return a.getRole() == AgentRole.AGENT && a.getSuperviseur() != null
                && a.getSuperviseur().getRole() == AgentRole.CHEF_EQUIPE ? a.getSuperviseur() : null;
    }

    /** Superviseur de l'équipe d'une personne : lui-même, celui du chef, ou null s'il n'y en a pas. */
    static Agent superviseurDe(Agent a) {
        Agent chef = chefDe(a);
        Agent sup = a.getRole() == AgentRole.SUPERVISEUR ? a
                : a.getRole() == AgentRole.CHEF_EQUIPE ? a.getSuperviseur()
                : chef != null ? chef.getSuperviseur() : a.getSuperviseur();
        return sup != null && sup.getRole() == AgentRole.SUPERVISEUR ? sup : null;
    }

    // ---------------------------------------------------------------- zones de l'équipe

    /**
     * Zone d'une personne de l'équipe, choisie parmi les zones de la campagne (administrateurs) :
     * - superviseur : zone encadrée (ses zones hors de cette campagne sont gardées) ;
     * - chef d'équipe : zone de travail (idem), ses communes / quartiers confiés sont remis à « toute la zone » ;
     * - agent : sa zone, communes / quartiers remis à « toute la zone ».
     * Une personne déjà dans cette zone n'est pas touchée. Renvoie true si quelque chose a changé.
     */
    @Transactional
    public boolean affecterZone(UUID id, UUID agentId, UUID zoneId) {
        Campagne c = get(id);
        Zone z = zoneDeLaCampagne(c, zoneId);
        CampagneMembre m = membres.findByCampagne_IdAndAgent_Id(id, agentId)
                .orElseThrow(() -> new IllegalArgumentException("Cette personne ne fait pas partie de l'équipe de la campagne."));
        m.setZoneArrivee(null);
        return appliquerZone(c, m.getAgent(), z);
    }

    /**
     * Arrivées différées arrivées à échéance : la personne passe dans la zone de la campagne prévue à
     * son ajout. Lancé chaque nuit et au démarrage. Renvoie le nombre de personnes déplacées.
     */
    @Transactional
    public int appliquerArrivees(LocalDate jour) {
        int n = 0;
        for (CampagneMembre m : membres.findArriveesDues(jour)) {
            if (appliquerZone(m.getCampagne(), m.getAgent(), m.getZoneArrivee())) {
                n++;
            }
            m.setZoneArrivee(null);
        }
        return n;
    }

    /**
     * Même zone pour toute une équipe de la campagne : le superviseur (s'il est membre), ses chefs
     * d'équipe et leurs agents. superviseurId null = les membres sans superviseur. Renvoie le nombre
     * de personnes dont la zone a changé.
     */
    @Transactional
    public int affecterZoneEquipe(UUID id, UUID superviseurId, UUID zoneId) {
        Campagne c = get(id);
        Zone z = zoneDeLaCampagne(c, zoneId);
        int n = 0;
        for (CampagneMembre m : membres.findByCampagne_Id(id)) {
            Agent sup = superviseurDe(m.getAgent());
            UUID supId = sup == null ? null : sup.getId();
            if (java.util.Objects.equals(supId, superviseurId)) {
                m.setZoneArrivee(null);
                if (appliquerZone(c, m.getAgent(), z)) {
                    n++;
                }
            }
        }
        return n;
    }

    /** Zone affichée pour une personne de l'équipe : libellé, et zone de la campagne actuelle (pour le choix). */
    public record ZoneMembre(String libelle, UUID zoneCampagne, boolean horsCampagne) {
    }

    /** Zones actuelles des membres de l'équipe, par compte. */
    @Transactional(readOnly = true)
    public Map<UUID, ZoneMembre> zonesEquipe(Campagne c) {
        Set<UUID> zonesCampagne = new HashSet<>();
        c.getZones().forEach(x -> zonesCampagne.add(x.getId()));
        Map<UUID, ZoneMembre> out = new HashMap<>();
        for (CampagneMembre m : membres.findByCampagne_Id(c.getId())) {
            Agent a = m.getAgent();
            List<Zone> zs = a.getRole() == AgentRole.AGENT
                    ? (a.getZone() == null ? List.of() : List.of(a.getZone()))
                    : a.getSupervisedZones();
            UUID dans = zs.stream().map(Zone::getId).filter(zonesCampagne::contains).findFirst().orElse(null);
            String libelle = zs.isEmpty() ? null : String.join(", ", zs.stream().map(z -> z.getCode() == null ? z.getName() : z.getCode()).toList());
            out.put(a.getId(), new ZoneMembre(libelle, dans, !zs.isEmpty() && dans == null));
        }
        return out;
    }

    private Zone zoneDeLaCampagne(Campagne c, UUID zoneId) {
        if (!c.isOuverte()) {
            throw new IllegalArgumentException("Une campagne clôturée ne peut plus changer les zones de son équipe.");
        }
        if (zoneId == null) {
            throw new IllegalArgumentException("Choisissez une zone.");
        }
        return c.getZones().stream().filter(z -> z.getId().equals(zoneId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Cette zone n'est pas une zone de la campagne."));
    }

    private boolean appliquerZone(Campagne c, Agent a, Zone z) {
        Set<UUID> zonesCampagne = new HashSet<>();
        c.getZones().forEach(x -> zonesCampagne.add(x.getId()));
        switch (a.getRole()) {
            case SUPERVISEUR, CHEF_EQUIPE -> {
                List<Zone> actuelles = a.getSupervisedZones();
                List<Zone> dansCampagne = actuelles.stream().filter(x -> zonesCampagne.contains(x.getId())).toList();
                if (dansCampagne.size() == 1 && dansCampagne.get(0).getId().equals(z.getId())
                        && (a.getRole() == AgentRole.SUPERVISEUR || a.getZone() != null && a.getZone().getId().equals(z.getId()))) {
                    return false;
                }
                List<Zone> nouvelles = new ArrayList<>();
                nouvelles.add(z);
                actuelles.stream().filter(x -> !zonesCampagne.contains(x.getId())).forEach(nouvelles::add);
                a.setSupervisedZones(nouvelles);
                if (a.getRole() == AgentRole.CHEF_EQUIPE) {
                    a.setZone(z);
                    a.setAssignedTerritory(List.of(), List.of());
                }
            }
            case AGENT -> {
                if (a.getZone() != null && a.getZone().getId().equals(z.getId())) {
                    return false;
                }
                a.setZone(z);
                a.setAssignedTerritory(List.of(), List.of());
            }
            default -> {
                return false;
            }
        }
        agentRepository.save(a);
        return true;
    }

    // ---------------------------------------------------------------- chiffres

    /** Jours ouvrables (lundi à samedi) entre deux dates incluses. */
    static int joursOuvrables(LocalDate from, LocalDate to) {
        int n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SUNDAY) n++;
        }
        return n;
    }

    @Transactional(readOnly = true)
    public Resume resume(Campagne c) {
        return tableau(c).resume();
    }

    @Transactional(readOnly = true)
    public List<Resume> enCours() {
        return repository.findAllByOrderByDateDebutDesc().stream()
                .filter(c -> c.getStatut() == CampagneStatut.EN_COURS)
                .map(this::resume).toList();
    }

    @Transactional(readOnly = true)
    public Tableau tableau(Campagne c) {
        LocalDate today = AttendanceService.today();
        LocalDate debut = c.getDateDebut();
        boolean commencee = !debut.isAfter(today) && c.getStatut() != CampagneStatut.PREPARATION;
        LocalDate fin = c.finEffective(today);
        List<CampagneMembre> equipe = membres.findByCampagne_Id(c.getId()).stream()
                .sorted(Comparator.comparing((CampagneMembre m) -> m.getAgent().getRole().ordinal())
                        .thenComparing(m -> m.getAgent().getFullName(), String.CASE_INSENSITIVE_ORDER))
                .toList();
        Map<UUID, Agent> byId = new HashMap<>();
        equipe.forEach(m -> byId.put(m.getAgent().getId(), m.getAgent()));
        // Arrivée différée (personne qui finissait une autre campagne) : rien ne compte avant.
        Map<UUID, LocalDate> arriveeDe = new HashMap<>();
        equipe.forEach(m -> arriveeDe.put(m.getAgent().getId(), m.debutPourLui()));
        int agentsTerrain = (int) equipe.stream().filter(m -> m.getAgent().getRole() == AgentRole.AGENT).count();
        Integer joursPrevus = c.getDateFin() == null ? null : joursOuvrables(debut, c.getDateFin());
        int jourCourant = commencee ? joursOuvrables(debut, fin) : 0;
        Map<UUID, Integer> objectifs = new HashMap<>();
        equipe.forEach(m -> objectifs.put(m.getAgent().getId(), m.objectifEffectif(c.getObjectifJour())));
        int objectifJourEquipe = objectifs.values().stream().mapToInt(Integer::intValue).sum();
        int objectifCalcule = objectifJourEquipe * (joursPrevus != null ? joursPrevus : jourCourant);
        int objectifTotal = c.getObjectifTotal() != null ? c.getObjectifTotal() : objectifCalcule;

        int nbJours = commencee ? (int) (fin.toEpochDay() - debut.toEpochDay()) + 1 : 0;
        Map<UUID, int[]> parAgent = new HashMap<>();
        Set<String> quartiers = new HashSet<>();
        if (commencee && !byId.isEmpty()) {
            MapSqlParameterSource p = new MapSqlParameterSource()
                    .addValue("ids", byId.keySet())
                    .addValue("from", Timestamp.from(debut.atStartOfDay(DashboardService.ZONE).toInstant()))
                    .addValue("to", Timestamp.from(fin.plusDays(1).atStartOfDay(DashboardService.ZONE).toInstant()));
            for (Map<String, Object> r : jdbc.queryForList("select agent_id, created_at, quartier from households "
                    + "where archived = false and agent_id in (:ids) and created_at >= :from and created_at < :to", p)) {
                LocalDate d = DashboardService.jour(r.get("created_at"));
                if (d.isBefore(arriveeDe.getOrDefault((UUID) r.get("agent_id"), debut))) continue;
                int i = (int) (d.toEpochDay() - debut.toEpochDay());
                if (i >= 0 && i < nbJours) {
                    parAgent.computeIfAbsent((UUID) r.get("agent_id"), k -> new int[nbJours])[i]++;
                }
                Object q = r.get("quartier");
                if (q != null && !q.toString().isBlank()) quartiers.add(q.toString().strip().toUpperCase(Locale.ROOT));
            }
        }

        // Graphique : les JOURS_GRAPHIQUE_MAX derniers jours de la période.
        List<Jour> jours = new ArrayList<>();
        for (int i = Math.max(0, nbJours - JOURS_GRAPHIQUE_MAX); i < nbJours; i++) {
            int foyers = 0, objectifDuJour = 0;
            for (Map.Entry<UUID, int[]> e : parAgent.entrySet()) {
                int[] d = e.getValue();
                foyers += d[i];
                if (d[i] > 0) objectifDuJour += objectifs.getOrDefault(e.getKey(), 0);
            }
            jours.add(new Jour(LABEL.format(debut.plusDays(i)), foyers, objectifDuJour));
        }

        // Présences de l'équipe sur la période.
        Map<UUID, int[]> presences = new HashMap<>(); // [venus, comptés]
        if (commencee && !byId.isEmpty()) {
            for (Attendance a : attendanceRepository.findForAgents(byId.keySet(), debut, fin)) {
                if (a.getStatus() == AttendanceStatus.EXCUSE
                        || a.getJour().isBefore(arriveeDe.getOrDefault(a.getAgent().getId(), debut))) continue;
                int[] v = presences.computeIfAbsent(a.getAgent().getId(), k -> new int[2]);
                v[1]++;
                if (a.getStatus().venu()) v[0]++;
            }
        }

        int foyersTotal = 0, joursAgent = 0, venus = 0, comptes = 0;
        List<Ligne> lignes = new ArrayList<>();
        for (CampagneMembre m : equipe) {
            Agent a = m.getAgent();
            int[] d = parAgent.getOrDefault(a.getId(), new int[0]);
            int obj = objectifs.getOrDefault(a.getId(), 0);
            int f = 0, travailles = 0, atteints = 0;
            for (int x : d) {
                f += x;
                if (x > 0) travailles++;
                if (obj > 0 && x >= obj) atteints++;
            }
            int[] pr = presences.get(a.getId());
            Integer taux = pr == null || pr[1] == 0 ? null : Math.round(pr[0] * 100f / pr[1]);
            if (pr != null) {
                venus += pr[0];
                comptes += pr[1];
            }
            foyersTotal += f;
            joursAgent += travailles;
            Agent chef = chefDe(a);
            Agent sup = superviseurDe(a);
            lignes.add(new Ligne(a, a.getSuperviseur() == null ? "" : a.getSuperviseur().getFullName(), f, travailles,
                    travailles == 0 ? null : Math.round((float) f / travailles), atteints, taux,
                    sup == null ? null : sup.getId(), sup == null ? null : sup.getFullName(), chef == null ? null : chef.getId(),
                    obj, m.getObjectifJour() != null, m.getDateArrivee()));
        }
        int quartiersPrevus = (int) c.getZones().stream().flatMap(z -> z.getQuartiers().stream())
                .map(q -> q.strip().toUpperCase(Locale.ROOT)).distinct().count();
        Resume resume = new Resume(c, equipe.size(), agentsTerrain, foyersTotal, objectifTotal, jourCourant, joursPrevus,
                joursAgent == 0 ? null : Math.round((float) foyersTotal / joursAgent), objectifCalcule, objectifJourEquipe);
        return new Tableau(resume, comptes == 0 ? null : Math.round(venus * 100f / comptes), quartiers.size(),
                quartiersPrevus, jours, lignes, equipe);
    }

    /**
     * Données d'avant les campagnes : si aucune campagne n'existe encore et que des foyers ont déjà
     * été enregistrés, crée une première campagne « en cours » qui les regroupe — nommée d'après la
     * commune la plus représentée (ex. « Campagne NGIRI-NGIRI »), débutant au premier foyer, avec les
     * zones et les équipes (agents, chefs d'équipe, superviseurs) qui ont enregistré ces foyers.
     * Retourne la campagne créée, ou null s'il n'y avait rien à faire.
     */
    @Transactional
    public Campagne initialiserExistant() {
        if (repository.count() > 0) {
            return null;
        }
        List<Map<String, Object>> agents = jdbc.queryForList(
                "select agent_id, min(created_at) as debut from households where archived = false and agent_id is not null group by agent_id",
                new MapSqlParameterSource());
        if (agents.isEmpty()) {
            return null;
        }
        LocalDate debut = agents.stream()
                .map(r -> DashboardService.jour(r.get("debut")))
                .min(LocalDate::compareTo).orElseThrow();
        List<String> communes = jdbc.queryForList(
                "select commune from households where archived = false and commune is not null and commune <> '' "
                        + "group by commune order by count(*) desc limit 1", new MapSqlParameterSource(), String.class);
        String nom = "Campagne " + (communes.isEmpty() ? "initiale" : communes.get(0).strip().toUpperCase(Locale.ROOT));
        Campagne c = new Campagne(UUID.randomUUID(), nom, debut, "système");
        c.setDescription("Créée automatiquement : regroupe les foyers enregistrés avant la mise en place des campagnes.");
        c.setStatut(CampagneStatut.EN_COURS);
        Set<Agent> equipe = new LinkedHashSet<>();
        for (Agent a : agentRepository.findAllById(agents.stream().map(r -> (UUID) r.get("agent_id")).toList())) {
            equipe.add(a);
            for (Agent chef = a.getSuperviseur(); chef != null && equipe.add(chef); chef = chef.getSuperviseur()) {
                // remonte la hiérarchie : chef d'équipe, puis superviseur
            }
        }
        equipe.removeIf(a -> !ROLES_EQUIPE.contains(a.getRole()));
        equipe.stream().map(Agent::getZone).filter(z -> z != null).forEach(c.getZones()::add);
        repository.save(c);
        equipe.forEach(a -> membres.save(new CampagneMembre(c, a, "système")));
        return c;
    }

    public List<Zone> zones() {
        return zoneRepository.findAll().stream()
                .sorted(Comparator.comparing(Zone::getCode, Comparator.nullsLast(String::compareTo))).toList();
    }
}
