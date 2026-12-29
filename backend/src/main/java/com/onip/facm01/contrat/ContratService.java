package com.onip.facm01.contrat;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.campagne.CampagneMembre;
import com.onip.facm01.campagne.CampagneMembreRepository;
import com.onip.facm01.campagne.CampagneRepository;
import com.onip.facm01.campagne.CampagneService;
import com.onip.facm01.campagne.CampagneStatut;
import com.onip.facm01.personnel.Dossier;
import com.onip.facm01.personnel.DossierRepository;
import com.onip.facm01.personnel.PersonnelService;
import com.onip.facm01.personnel.StatutPersonnel;
import com.onip.facm01.personnel.TypePersonnel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Contrats et affectations (SIRH). Un contrat engage une personne (son dossier) pour une période,
 * en général pour une campagne, avec une fonction et une rémunération (par jour de présence, au
 * rendement ou forfait mensuel) — base de la future paie. Les affectations (« qui est où ») croisent
 * les contrats avec les équipes des campagnes, l'encadrant et la zone des comptes, et signalent les
 * anomalies : membre d'une campagne sans contrat, contrat sans place dans l'équipe, fin proche...
 */
@Service
public class ContratService {

    public static final int ALERTE_FIN_JOURS = 15;
    public static final List<String> DEVISES = List.of("CDF", "USD");
    private static final DateTimeFormatter JJ_MM = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public record Formulaire(UUID dossierId, TypeContrat type, UUID campagneId, String fonction, String lieuAffectation,
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDebut,
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFin,
                             ModeRemuneration modeRemuneration, BigDecimal montant, String devise, String conditions,
                             String motifDerogation, String grade) {

        public static Formulaire pour(Dossier d, Campagne campagneProposee) {
            LocalDate today = PersonnelService.today();
            LocalDate debut = campagneProposee != null && campagneProposee.getDateDebut().isAfter(today)
                    ? campagneProposee.getDateDebut() : today;
            LocalDate fin = campagneProposee != null && campagneProposee.getDateFin() != null
                    ? campagneProposee.getDateFin() : debut.plusMonths(1).minusDays(1);
            return new Formulaire(d.getId(), d.getType() == TypePersonnel.AGENT_ONIP ? TypeContrat.ORDRE_MISSION : TypeContrat.CONTRAT_CAMPAGNE,
                    campagneProposee == null ? null : campagneProposee.getId(), d.getFonction(), null, debut, fin,
                    ModeRemuneration.JOURNALIER, null, "CDF", null, null,
                    d.getType() == TypePersonnel.AGENT_ONIP ? d.getGrade() : null);
        }

        public static Formulaire de(Contrat c) {
            return new Formulaire(c.getDossier().getId(), c.getType(), c.getCampagne() == null ? null : c.getCampagne().getId(),
                    c.getFonction(), c.getLieuAffectation(), c.getDateDebut(), c.getDateFin(), c.getModeRemuneration(),
                    c.getMontant(), c.getDevise(), c.getConditions(), c.getDerogation(), c.getGrade());
        }
    }

    public record Creation(Contrat contrat, String message) {
    }

    /** Une personne et sa situation aujourd'hui ; anomalies = points à régulariser. */
    public record Affectation(Dossier dossier, Agent compte, Contrat contrat, Campagne campagne, String fonction,
                              String encadrant, String zone, List<String> anomalies) {
        public String nom() {
            return dossier != null ? dossier.getNomComplet() : compte.getFullName();
        }
    }

    public record Synthese(long sousContrat, long sansContrat, long anomalies, long finProche) {
    }

    private final ContratRepository repository;
    private final DossierRepository dossiers;
    private final CampagneRepository campagnes;
    private final CampagneMembreRepository membres;
    private final CampagneService campagneService;
    private final PersonnelService personnel;
    private final AgentRepository agentRepository;
    private final GrilleService grille;

    public ContratService(ContratRepository repository, DossierRepository dossiers, CampagneRepository campagnes,
                          CampagneMembreRepository membres, CampagneService campagneService, PersonnelService personnel,
                          AgentRepository agentRepository, GrilleService grille) {
        this.grille = grille;
        this.repository = repository;
        this.dossiers = dossiers;
        this.campagnes = campagnes;
        this.membres = membres;
        this.campagneService = campagneService;
        this.personnel = personnel;
        this.agentRepository = agentRepository;
    }

    static LocalDate today() {
        return PersonnelService.today();
    }

    // ---------------------------------------------------------------- consultation

    public Contrat get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Contrat introuvable."));
    }

    public List<Contrat> deDossier(UUID dossierId) {
        return repository.findByDossier_IdOrderByDateDebutDesc(dossierId);
    }

    public List<Campagne> campagnesOuvertes() {
        return campagnes.findAllByOrderByDateDebutDesc().stream().filter(Campagne::isOuverte).toList();
    }

    public List<Campagne> toutesCampagnes() {
        return campagnes.findAllByOrderByDateDebutDesc();
    }

    public List<Contrat> lister(StatutContrat statut, UUID campagneId, String q, boolean finProche) {
        LocalDate today = today();
        String cle = cle(q);
        return repository.findAll().stream()
                .filter(c -> statut == null || c.statut(today) == statut)
                .filter(c -> campagneId == null || (c.getCampagne() != null && c.getCampagne().getId().equals(campagneId)))
                .filter(c -> !finProche || finitBientot(c, today))
                .filter(c -> cle.isEmpty() || cle(c.getDossier().getNomComplet() + " " + c.getDossier().getMatricule() + " "
                        + c.getNumero() + " " + c.getFonction()).contains(cle))
                .sorted(Comparator.comparing(Contrat::getDateDebut).reversed()
                        .thenComparing(c -> c.getDossier().getNomComplet()))
                .toList();
    }

    public static boolean finitBientot(Contrat c, LocalDate today) {
        return c.statut(today) == StatutContrat.EN_COURS && !c.getDateFin().isAfter(today.plusDays(ALERTE_FIN_JOURS));
    }

    public long nombreFinProche() {
        LocalDate today = today();
        return repository.findAll().stream().filter(c -> finitBientot(c, today)).count();
    }

    /** Contrat qui couvre aujourd'hui, sinon le prochain à venir, sinon null. */
    public Contrat actuel(List<Contrat> contratsDuDossier, LocalDate today) {
        return contratsDuDossier.stream().filter(c -> c.getResilieLe() == null || !c.getResilieLe().isBefore(today))
                .filter(c -> c.couvre(today)).findFirst()
                .orElseGet(() -> contratsDuDossier.stream().filter(c -> c.statut(today) == StatutContrat.A_VENIR)
                        .min(Comparator.comparing(Contrat::getDateDebut)).orElse(null));
    }

    // ---------------------------------------------------------------- écriture

    @Transactional
    public Creation creer(Formulaire f, String par) {
        Dossier d = dossiers.findById(f.dossierId() == null ? new UUID(0, 0) : f.dossierId())
                .orElseThrow(() -> new IllegalArgumentException("Choisissez la personne."));
        if (d.getStatut() == StatutPersonnel.SORTI) {
            throw new IllegalArgumentException(d.getNomComplet() + " est sorti(e) du personnel : pas de nouveau contrat.");
        }
        Contrat c = new Contrat(UUID.randomUUID(), prochainNumero(), d, par);
        appliquer(c, f, true);
        repository.save(c);
        personnel.noter(d.getId(), par, "Contrat " + c.getNumero() + " : " + c.getType().label() + " du "
                + c.getDateDebut().format(JJ_MM) + " au " + c.getDateFin().format(JJ_MM)
                + (c.getCampagne() != null ? " (" + c.getCampagne().getNom() + ")" : ""));
        return new Creation(c, ajouterAEquipe(c, par));
    }

    // Le compte de la personne rejoint l'équipe de la campagne du contrat, s'il n'y est pas déjà.
    private String ajouterAEquipe(Contrat c, String par) {
        Campagne camp = c.getCampagne();
        Agent compte = c.getDossier().getAgent();
        if (camp == null || !camp.isOuverte()) {
            return null;
        }
        if (compte == null) {
            return "Pas de compte lié à ce dossier : la personne n'a pas été ajoutée à l'équipe de la campagne.";
        }
        if (membres.findByCampagne_IdAndAgent_Id(camp.getId(), compte.getId()).isPresent()) {
            return null;
        }
        try {
            campagneService.ajouterMembres(camp.getId(), List.of(compte.getId()), false, par);
            return "Ajouté(e) à l'équipe de la campagne " + camp.getNom() + ".";
        } catch (IllegalArgumentException e) {
            return "Pas ajouté(e) à l'équipe de la campagne : " + e.getMessage();
        }
    }

    @Transactional
    public Contrat modifier(UUID id, Formulaire f, String par) {
        Contrat c = get(id);
        if (c.getResilieLe() != null) {
            throw new IllegalArgumentException("Un contrat résilié ne peut plus être modifié.");
        }
        appliquer(c, f, false);
        c.touch(par);
        personnel.noter(c.getDossier().getId(), par, "Contrat " + c.getNumero() + " modifié");
        return c;
    }

    @Transactional
    public Contrat resilier(UUID id, LocalDate date, String motif, String par) {
        Contrat c = get(id);
        if (c.getResilieLe() != null) {
            throw new IllegalArgumentException("Ce contrat est déjà résilié.");
        }
        if (date == null) {
            throw new IllegalArgumentException("Indiquez la date de fin du contrat.");
        }
        if (date.isAfter(c.getDateFin())) {
            throw new IllegalArgumentException("La date de résiliation est après la fin prévue du contrat.");
        }
        if (motif == null || motif.isBlank()) {
            throw new IllegalArgumentException("Indiquez le motif de la résiliation.");
        }
        c.setResilieLe(date);
        c.setMotifResiliation(motif.trim().length() > 300 ? motif.trim().substring(0, 300) : motif.trim());
        c.touch(par);
        personnel.noter(c.getDossier().getId(), par, "Contrat " + c.getNumero() + " résilié au " + date.format(JJ_MM) + " : " + c.getMotifResiliation());
        return c;
    }

    /** Formulaire pré-rempli pour prolonger un contrat : même affectation, à partir du lendemain de sa fin. */
    public Formulaire renouvellement(UUID id) {
        Contrat c = get(id);
        LocalDate debut = c.getFinEffective().plusDays(1);
        LocalDate fin = debut.plusDays(c.dureeJours() - 1);
        Campagne camp = c.getCampagne();
        if (camp != null && camp.getDateFin() != null && fin.isAfter(camp.getDateFin()) && !debut.isAfter(camp.getDateFin())) {
            fin = camp.getDateFin();
        }
        return new Formulaire(c.getDossier().getId(), c.getType(), camp == null || !camp.isOuverte() ? null : camp.getId(),
                c.getFonction(), c.getLieuAffectation(), debut, fin, c.getModeRemuneration(), c.getMontant(), c.getDevise(),
                c.getConditions(), c.getDerogation(), c.getGrade());
    }

    @Transactional
    public Creation renouveler(UUID ancienId, Formulaire f, String par) {
        Contrat ancien = get(ancienId);
        Creation r = creer(new Formulaire(ancien.getDossier().getId(), f.type(), f.campagneId(), f.fonction(), f.lieuAffectation(),
                f.dateDebut(), f.dateFin(), f.modeRemuneration(), f.montant(), f.devise(), f.conditions(), f.motifDerogation(), f.grade()), par);
        r.contrat().setRenouvelleId(ancienId);
        return r;
    }

    /** Campagne à laquelle la personne est affectée, avec la catégorie choisie à l'affectation. */
    /**
     * Campagne de la personne : sa catégorie, son lieu d'affectation (sa zone si elle est dans la
     * campagne, sinon les zones de la campagne) et la ligne de la grille qui fixe sa rémunération.
     */
    public record CampagneAffectee(Campagne campagne, String categorie, String lieu, Bareme bareme) {
        public String remuneration() {
            if (bareme == null) {
                return null;
            }
            String d = bareme.getDecomposition();
            return bareme.getLisible() + (d == null ? "" : " (" + d + ")");
        }
    }

    /**
     * Campagnes de la personne du contrat pendant sa période (affichées sur le contrat) : celles
     * auxquelles son compte est affecté et dont les dates croisent celles du contrat.
     */
    @Transactional(readOnly = true)
    public List<CampagneAffectee> campagnesDe(Contrat c) {
        Dossier d = c.getDossier();
        if (d.getAgent() == null) {
            return List.of();
        }
        return membres.findByAgent_Id(d.getAgent().getId()).stream()
                .filter(m -> !m.getCampagne().getDateDebut().isAfter(c.getFinEffective())
                        && (m.getCampagne().getDateFin() == null || !m.getCampagne().getDateFin().isBefore(c.getDateDebut())))
                .sorted(Comparator.comparing((CampagneMembre m) -> m.getCampagne().getDateDebut()))
                .map(m -> new CampagneAffectee(m.getCampagne(), m.getCategorie(), lieu(m), baremeDe(m)))
                .toList();
    }

    /** Campagnes non clôturées de la personne du dossier (la plus récente d'abord), avec catégorie, lieu et grille. */
    @Transactional(readOnly = true)
    public List<CampagneAffectee> campagnesActuelles(Dossier d) {
        if (d.getAgent() == null) {
            return List.of();
        }
        return membres.findByAgent_Id(d.getAgent().getId()).stream()
                .filter(m -> m.getCampagne().getStatut() != CampagneStatut.CLOTUREE)
                .sorted(Comparator.comparing((CampagneMembre m) -> m.getCampagne().getDateDebut()).reversed())
                .map(m -> new CampagneAffectee(m.getCampagne(), m.getCategorie(), lieu(m), baremeDe(m)))
                .toList();
    }

    private static String lieu(CampagneMembre m) {
        com.onip.facm01.zone.Zone z = m.getAgent().getZone();
        java.util.Set<com.onip.facm01.zone.Zone> zones = m.getCampagne().getZones();
        if (z != null && zones.stream().anyMatch(x -> x.getId().equals(z.getId()))) {
            return z.getLieu();
        }
        String toutes = zones.stream().sorted(Comparator.comparing(com.onip.facm01.zone.Zone::getLieu))
                .map(com.onip.facm01.zone.Zone::getLieu).collect(java.util.stream.Collectors.joining(" ; "));
        return toutes.isEmpty() ? null : toutes;
    }

    private Bareme baremeDe(CampagneMembre m) {
        if (m.getCategorie() == null) {
            return null;
        }
        String k = GrilleService.cle(m.getCategorie());
        return grille.grille(m.getCampagne().getId()).stream()
                .filter(b -> GrilleService.cle(b.getFonction()).equals(k)).findFirst().orElse(null);
    }

    void appliquer(Contrat c, Formulaire f, boolean creation) {
        Dossier d = c.getDossier();
        TypeContrat type = f.type() == null ? TypeContrat.CONTRAT_CAMPAGNE : f.type();
        if (type == TypeContrat.ORDRE_MISSION && d.getType() != TypePersonnel.AGENT_ONIP) {
            throw new IllegalArgumentException("L'ordre de mission est réservé aux agents de l'ONIP ; un recruté a un contrat.");
        }
        String fonction = f.fonction() == null || f.fonction().isBlank() ? d.getFonction() : f.fonction().trim();
        if (fonction == null || fonction.isBlank()) {
            throw new IllegalArgumentException("Indiquez la fonction.");
        }
        if (fonction.length() > 120) {
            throw new IllegalArgumentException("La fonction est trop longue (120 caractères au plus).");
        }
        if (f.dateDebut() == null || f.dateFin() == null) {
            throw new IllegalArgumentException("Les dates de début et de fin sont obligatoires.");
        }
        if (f.dateFin().isBefore(f.dateDebut())) {
            throw new IllegalArgumentException("La date de fin est avant la date de début.");
        }
        if (f.dateFin().isAfter(f.dateDebut().plusYears(2))) {
            throw new IllegalArgumentException("Un contrat dure deux ans au plus.");
        }

        Campagne camp = null;
        if (f.campagneId() != null) {
            camp = campagnes.findById(f.campagneId()).orElseThrow(() -> new IllegalArgumentException("Campagne introuvable."));
            boolean memeCampagne = c.getCampagne() != null && c.getCampagne().getId().equals(camp.getId());
            if (camp.getStatut() == CampagneStatut.CLOTUREE && !memeCampagne) {
                throw new IllegalArgumentException("La campagne " + camp.getNom() + " est clôturée.");
            }
            if (f.dateDebut().isBefore(camp.getDateDebut())) {
                throw new IllegalArgumentException("Le contrat commence avant la campagne (" + camp.getDateDebut().format(JJ_MM) + ").");
            }
            if (camp.getDateFin() != null && f.dateFin().isAfter(camp.getDateFin())) {
                throw new IllegalArgumentException("Le contrat finit après la campagne (" + camp.getDateFin().format(JJ_MM) + ").");
            }
        }

        ModeRemuneration mode = f.modeRemuneration();
        BigDecimal montant = f.montant();
        String devisePrevue = f.devise();
        String derogation = null;
        BigDecimal transport = null;
        BigDecimal prime = null;
        // Grille de rémunération de la campagne : la catégorie fixe le mode et le montant. Un autre
        // montant est une dérogation (motif obligatoire). Un contrat déjà enregistré garde ses
        // conditions même si la grille a changé depuis.
        java.util.List<Bareme> baremes = camp == null ? java.util.List.of() : grille.grille(camp.getId());
        if (!baremes.isEmpty() && !(type == TypeContrat.ORDRE_MISSION && montant == null)) {
            final String saisie = fonction;
            String k = GrilleService.cle(saisie);
            Bareme b = baremes.stream().filter(x -> GrilleService.cle(x.getFonction()).equals(k)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("La fonction « " + saisie + " » n'est pas dans la grille de "
                            + "rémunération de la campagne. Catégories : " + String.join(", ", baremes.stream().map(Bareme::getFonction).toList())
                            + ". Ajoutez-la à la grille (page de la campagne) si besoin."));
            fonction = b.getFonction();
            boolean inchange = !creation && montant != null && c.getMontant() != null && montant.compareTo(c.getMontant()) == 0
                    && mode == c.getModeRemuneration() && Objects.equals(normDevise(devisePrevue), c.getDevise());
            boolean conforme = montant == null || (montant.compareTo(b.getMontant()) == 0 && mode == b.getMode()
                    && b.getDevise().equals(normDevise(devisePrevue)));
            if (conforme) {
                mode = b.getMode();
                montant = b.getMontant();
                devisePrevue = b.getDevise();
                transport = b.getTransport();
                prime = b.getPrime();
                if (inchange && transport == null && prime == null) {
                    transport = c.getTransport();
                    prime = c.getPrime();
                }
            } else if (inchange) {
                derogation = c.getDerogation();
                transport = c.getTransport();
                prime = c.getPrime();
            } else {
                String motif = f.motifDerogation() == null ? "" : f.motifDerogation().trim();
                if (motif.isEmpty()) {
                    throw new IllegalArgumentException("La grille fixe « " + b.getFonction() + " » à " + b.getLisible()
                            + ". Pour un autre montant, indiquez le motif de la dérogation.");
                }
                derogation = motif.substring(0, Math.min(500, motif.length()));
            }
        }
        // Le montant est facultatif : les membres d'une campagne sont payés selon la grille et leur catégorie.
        boolean remunerationObligatoire = false;
        if (montant == null && remunerationObligatoire) {
            throw new IllegalArgumentException("Indiquez le montant de la rémunération.");
        }
        String devise = null;
        if (montant != null) {
            if (montant.signum() <= 0) {
                throw new IllegalArgumentException("Le montant doit être positif.");
            }
            if (montant.compareTo(new BigDecimal("1000000000")) > 0 || montant.scale() > 2) {
                throw new IllegalArgumentException("Montant invalide.");
            }
            if (mode == null) {
                throw new IllegalArgumentException("Choisissez le mode de rémunération.");
            }
            if (mode == ModeRemuneration.OBJECTIF && camp == null) {
                throw new IllegalArgumentException("La rémunération selon le target demande une campagne : le target journalier est celui de la campagne.");
            }
            devise = normDevise(devisePrevue);
            if (!DEVISES.contains(devise)) {
                throw new IllegalArgumentException("Devise : CDF ou USD.");
            }
        } else {
            mode = null;
        }

        // Une seule période couverte à la fois pour une même personne.
        for (Contrat autre : repository.findByDossier_IdOrderByDateDebutDesc(d.getId())) {
            if (autre.getId().equals(c.getId()) || autre.getResilieLe() != null && autre.getFinEffective().isBefore(autre.getDateDebut())) {
                continue;
            }
            if (!f.dateDebut().isAfter(autre.getFinEffective()) && !f.dateFin().isBefore(autre.getDateDebut())) {
                throw new IllegalArgumentException("Cette période chevauche le contrat " + autre.getNumero() + " ("
                        + autre.getDateDebut().format(JJ_MM) + " – " + autre.getFinEffective().format(JJ_MM)
                        + ") : résiliez-le ou changez les dates.");
            }
        }

        c.setType(type);
        c.setCampagne(camp);
        c.setFonction(fonction);
        c.setLieuAffectation(f.lieuAffectation() == null || f.lieuAffectation().isBlank() ? null
                : f.lieuAffectation().trim().substring(0, Math.min(200, f.lieuAffectation().trim().length())));
        String grade = f.grade() == null || f.grade().isBlank() ? null : f.grade().trim().replaceAll("\\s+", " ");
        if (grade != null && grade.length() > 80) {
            throw new IllegalArgumentException("Le grade est trop long (80 caractères au plus).");
        }
        // Le grade ne concerne que l'agent ONIP envoyé en mission.
        c.setGrade(type == TypeContrat.ORDRE_MISSION ? grade : null);
        c.setDateDebut(f.dateDebut());
        c.setDateFin(f.dateFin());
        c.setModeRemuneration(mode);
        c.setMontant(montant);
        c.setDevise(devise);
        c.setDerogation(montant == null ? null : derogation);
        // Transport et prime : par jour (journalier) ou par mois (mensuel), repris de la grille.
        boolean decompose = montant != null && (mode == ModeRemuneration.JOURNALIER || mode == ModeRemuneration.FORFAIT);
        c.setTransport(decompose ? transport : null);
        c.setPrime(decompose ? prime : null);
        String cond = f.conditions() == null || f.conditions().isBlank() ? null : f.conditions().trim();
        if (cond != null && cond.length() > 2000) {
            throw new IllegalArgumentException("Les conditions sont trop longues (2000 caractères au plus).");
        }
        c.setConditions(cond);
    }

    private static String normDevise(String d) {
        return d == null || d.isBlank() ? "CDF" : d.trim().toUpperCase();
    }

    String prochainNumero() {
        String prefixe = "CTR-" + Year.now(com.onip.facm01.dashboard.DashboardService.ZONE).getValue() + "-";
        int max = repository.numerosCommencantPar(prefixe).stream().map(s -> s.substring(prefixe.length()))
                .filter(s -> s.matches("\\d{1,6}")).mapToInt(Integer::parseInt).max().orElse(0);
        return prefixe + String.format("%04d", max + 1);
    }

    // ---------------------------------------------------------------- affectations

    @Transactional(readOnly = true)
    public List<Affectation> affectations(UUID campagneId) {
        LocalDate today = today();
        Map<UUID, List<Contrat>> parDossier = repository.findAll().stream()
                .collect(Collectors.groupingBy(c -> c.getDossier().getId()));
        List<CampagneMembre> ouverts = membres.findAll().stream().filter(m -> m.getCampagne().isOuverte()).toList();
        Map<UUID, List<CampagneMembre>> equipesParAgent = ouverts.stream().collect(Collectors.groupingBy(m -> m.getAgent().getId()));

        List<Affectation> out = new ArrayList<>();
        java.util.Set<UUID> comptesVus = new java.util.HashSet<>();
        for (Dossier d : dossiers.findAll()) {
            if (d.getStatut() == StatutPersonnel.SORTI) {
                continue;
            }
            List<Contrat> contrats = parDossier.getOrDefault(d.getId(), List.of());
            Contrat actuel = actuel(contrats, today);
            Agent compte = d.getAgent();
            if (compte != null) {
                comptesVus.add(compte.getId());
            }
            List<CampagneMembre> equipes = compte == null ? List.of() : equipesParAgent.getOrDefault(compte.getId(), List.of());
            Campagne camp = actuel != null && actuel.getCampagne() != null ? actuel.getCampagne()
                    : equipes.isEmpty() ? null : equipes.get(0).getCampagne();

            List<String> anomalies = new ArrayList<>();
            boolean couvert = actuel != null && actuel.couvre(today);
            for (CampagneMembre m : equipes) {
                if (!couvert && m.getCampagne().getStatut() == CampagneStatut.EN_COURS) {
                    anomalies.add("Dans l'équipe de « " + m.getCampagne().getNom() + " » sans contrat en cours");
                } else if (couvert && actuel.getCampagne() != null && !actuel.getCampagne().getId().equals(m.getCampagne().getId())) {
                    anomalies.add("Dans l'équipe de « " + m.getCampagne().getNom() + " » mais sous contrat pour « " + actuel.getCampagne().getNom() + " »");
                }
            }
            if (couvert && actuel.getCampagne() != null && actuel.getCampagne().isOuverte() && compte != null
                    && equipes.stream().noneMatch(m -> m.getCampagne().getId().equals(actuel.getCampagne().getId()))) {
                anomalies.add("Sous contrat pour « " + actuel.getCampagne().getNom() + " » mais absent(e) de son équipe");
            }
            if (couvert && compte == null && actuel.getCampagne() != null) {
                anomalies.add("Pas de compte dans l'application : ne peut pas enregistrer de foyers");
            }
            if (actuel != null && finitBientot(actuel, today)) {
                anomalies.add("Contrat jusqu'au " + actuel.getDateFin().format(JJ_MM) + " : à renouveler ou à clore");
            }
            if (d.getStatut() == StatutPersonnel.SUSPENDU && couvert) {
                anomalies.add("Suspendu(e) alors que son contrat est en cours");
            }
            if (campagneId != null && (camp == null || !camp.getId().equals(campagneId))) {
                continue;
            }
            out.add(new Affectation(d, compte, actuel, camp, actuel != null ? actuel.getFonction() : d.getFonction(),
                    compte == null || compte.getSuperviseur() == null ? null : compte.getSuperviseur().getFullName(),
                    compte == null || compte.getZone() == null ? null : compte.getZone().getLabel(), anomalies));
        }
        // Membres d'une campagne ouverte qui n'ont même pas de dossier du personnel.
        for (CampagneMembre m : ouverts) {
            Agent a = m.getAgent();
            if (comptesVus.contains(a.getId()) || (campagneId != null && !m.getCampagne().getId().equals(campagneId))) {
                continue;
            }
            comptesVus.add(a.getId());
            out.add(new Affectation(null, a, null, m.getCampagne(), a.getRole().label(),
                    a.getSuperviseur() == null ? null : a.getSuperviseur().getFullName(),
                    a.getZone() == null ? null : a.getZone().getLabel(),
                    List.of("Pas de dossier du personnel (ni contrat)")));
        }
        out.sort(Comparator.comparing((Affectation x) -> x.anomalies().isEmpty() ? 1 : 0)
                .thenComparing(Affectation::nom, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    public Synthese synthese(List<Affectation> liste) {
        LocalDate today = today();
        return new Synthese(
                liste.stream().filter(a -> a.contrat() != null && a.contrat().couvre(today)).count(),
                liste.stream().filter(a -> a.contrat() == null || !a.contrat().couvre(today)).count(),
                liste.stream().filter(a -> !a.anomalies().isEmpty()).count(),
                liste.stream().filter(a -> a.contrat() != null && finitBientot(a.contrat(), today)).count());
    }

    /** Pour la page d'une campagne : situation contractuelle de chaque compte de l'équipe. */
    @Transactional(readOnly = true)
    public Map<UUID, String> situationParCompte(UUID campagneId) {
        LocalDate today = today();
        Map<UUID, String> out = new HashMap<>();
        Map<UUID, Dossier> dossierParCompte = dossiers.findAll().stream().filter(d -> d.getAgent() != null)
                .collect(Collectors.toMap(d -> d.getAgent().getId(), d -> d, (a, b) -> a));
        for (CampagneMembre m : membres.findByCampagne_Id(campagneId)) {
            Dossier d = dossierParCompte.get(m.getAgent().getId());
            if (d == null) {
                out.put(m.getAgent().getId(), "Pas de dossier");
                continue;
            }
            Contrat c = actuel(repository.findByDossier_IdOrderByDateDebutDesc(d.getId()), today);
            if (c == null || !c.couvre(today)) {
                out.put(m.getAgent().getId(), c == null ? "Sans contrat" : "Contrat à venir (" + c.getDateDebut().format(JJ_MM) + ")");
            } else if (c.getCampagne() == null || !c.getCampagne().getId().equals(campagneId)) {
                out.put(m.getAgent().getId(), "Contrat pour une autre campagne");
            } else {
                out.put(m.getAgent().getId(), "OK " + c.getNumero() + " → " + c.getDateFin().format(JJ_MM));
            }
        }
        return out;
    }

    public List<Dossier> dossiersActifs() {
        return dossiers.findAll().stream().filter(d -> d.getStatut() != StatutPersonnel.SORTI)
                .sorted(Comparator.comparing(Dossier::getNomComplet, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    private static String cle(String s) {
        return s == null ? "" : java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(java.util.Locale.ROOT).trim();
    }
}
