package com.onip.facm01.personnel;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.agent.Identifiers;
import com.onip.facm01.campagne.CampagneMembre;
import com.onip.facm01.campagne.CampagneMembreRepository;
import com.onip.facm01.dashboard.DashboardService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Dossiers du personnel (SIRH) : création et mise à jour (formulaire ou import Excel, cf.
 * PersonnelImportService), contrôles de cohérence, liaison avec les comptes de l'application,
 * pièces jointes et journal. La gestion est réservée aux ressources humaines et aux
 * administrateurs ; la Direction générale et le super-superviseur consultent (cf. AgentRole).
 */
@Service
public class PersonnelService {

    public static final int TAILLE_PAGE = 25;
    /** Grades de l'ONIP proposés pour un agent ONIP ; « Autre » permet d'en saisir un autre. */
    public static final List<String> GRADES_ONIP = List.of("DG", "DGA", "Directeur", "Sous-directeur", "Chef de service",
            "CD", "CB", "Chef de cellule", "Commis");
    public static final long PIECE_MAX_OCTETS = 10L * 1024 * 1024;
    private static final Pattern TELEPHONE = Pattern.compile("^\\+?[0-9 ]{9,20}$");
    private static final Pattern MATRICULE = Pattern.compile("^[A-Z0-9][A-Z0-9/._ -]{0,39}$");
    public static final List<String> ETATS_CIVILS = List.of("Célibataire", "Marié(e)", "Divorcé(e)", "Veuf / veuve");

    /** Champs d'un dossier, saisis dans le formulaire ou lus dans une ligne du fichier Excel. */
    public record Formulaire(String matricule, String nom, String postnom, String prenom, String sexe,
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateNaissance,
                             String lieuNaissance, String etatCivil, Integer nombreEnfants, String nationalite,
                             String pieceType, String pieceNumero, String telephone, String email, String adresse,
                             String niveauEtudes, TypePersonnel type, String fonction, String grade,
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateEntree,
                             StatutPersonnel statut,
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateSortie,
                             String motifSortie, String urgenceNom, String urgenceTelephone, String observations) {

        public static Formulaire vide() {
            return new Formulaire(null, null, null, null, null, null, null, null, null, "Congolaise", null, null,
                    null, null, null, null, TypePersonnel.RECRUE_CAMPAGNE, null, null, null, StatutPersonnel.ACTIF,
                    null, null, null, null, null);
        }

        public static Formulaire de(Dossier d) {
            return new Formulaire(d.getMatricule(), d.getNom(), d.getPostnom(), d.getPrenom(), d.getSexe(),
                    d.getDateNaissance(), d.getLieuNaissance(), d.getEtatCivil(), d.getNombreEnfants(), d.getNationalite(),
                    d.getPieceType(), d.getPieceNumero(), d.getTelephone(), d.getEmail(), d.getAdresse(),
                    d.getNiveauEtudes(), d.getType(), d.getFonction(), d.getGrade(), d.getDateEntree(), d.getStatut(),
                    d.getDateSortie(), d.getMotifSortie(), d.getUrgenceNom(), d.getUrgenceTelephone(), d.getObservations());
        }
    }

    public record Ligne(Dossier dossier, long pieces) {
    }

    public record Resultat(List<Ligne> lignes, int page, int pages, long total) {
    }

    public record Effectifs(long onipActifs, long recruesActives, long suspendus, long sortis, long sansCompte,
                            long dossiers) {
    }

    private final DossierRepository repository;
    private final PieceJointeRepository pieces;
    private final JournalDossierRepository journal;
    private final AgentRepository agentRepository;
    private final CampagneMembreRepository campagneMembres;
    private final com.onip.facm01.agent.AccountGuard accountGuard;

    public PersonnelService(DossierRepository repository, PieceJointeRepository pieces, JournalDossierRepository journal,
                            AgentRepository agentRepository, CampagneMembreRepository campagneMembres,
                            com.onip.facm01.agent.AccountGuard accountGuard) {
        this.accountGuard = accountGuard;
        this.repository = repository;
        this.pieces = pieces;
        this.journal = journal;
        this.agentRepository = agentRepository;
        this.campagneMembres = campagneMembres;
    }

    public static LocalDate today() {
        return LocalDate.now(DashboardService.ZONE);
    }

    // ---------------------------------------------------------------- consultation

    public Dossier get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Dossier introuvable."));
    }

    public Resultat rechercher(String q, TypePersonnel type, StatutPersonnel statut, String compte, int page) {
        return rechercher(q, type, statut, compte, null, page);
    }

    /** campagne : "affecte" (compte dans une campagne non clôturée), "non", ou null pour tous. */
    public Resultat rechercher(String q, TypePersonnel type, StatutPersonnel statut, String compte, String campagne, int page) {
        String cle = cle(q);
        Set<UUID> affectes = "affecte".equals(campagne) || "non".equals(campagne) ? campagneMembres.agentsEnCampagne() : Set.of();
        Map<UUID, Long> nbPieces = new HashMap<>();
        pieces.compteParDossier().forEach(r -> nbPieces.put((UUID) r[0], (Long) r[1]));
        List<Dossier> tous = repository.findAll().stream()
                .filter(d -> type == null || d.getType() == type)
                .filter(d -> statut == null || d.getStatut() == statut)
                .filter(d -> !"avec".equals(compte) || d.getAgent() != null)
                .filter(d -> !"sans".equals(compte) || d.getAgent() == null)
                .filter(d -> !"affecte".equals(campagne) || d.getAgent() != null && affectes.contains(d.getAgent().getId()))
                .filter(d -> !"non".equals(campagne) || d.getAgent() == null || !affectes.contains(d.getAgent().getId()))
                .filter(d -> cle.isEmpty() || cle(String.join(" ", d.getNomComplet(), d.getMatricule(),
                        Objects.toString(d.getTelephone(), ""), Objects.toString(d.getFonction(), ""),
                        Objects.toString(d.getEmail(), ""))).contains(cle))
                .sorted(Comparator.comparing(Dossier::getNomComplet, String.CASE_INSENSITIVE_ORDER))
                .toList();
        int pages = Math.max(1, (tous.size() + TAILLE_PAGE - 1) / TAILLE_PAGE);
        int p = Math.min(Math.max(page, 0), pages - 1);
        List<Ligne> lignes = tous.subList(p * TAILLE_PAGE, Math.min(tous.size(), (p + 1) * TAILLE_PAGE)).stream()
                .map(d -> new Ligne(d, nbPieces.getOrDefault(d.getId(), 0L))).toList();
        return new Resultat(lignes, p, pages, tous.size());
    }

    public Effectifs effectifs() {
        List<Dossier> tous = repository.findAll();
        return new Effectifs(
                tous.stream().filter(d -> d.getType() == TypePersonnel.AGENT_ONIP && d.getStatut() == StatutPersonnel.ACTIF).count(),
                tous.stream().filter(d -> d.getType() == TypePersonnel.RECRUE_CAMPAGNE && d.getStatut() == StatutPersonnel.ACTIF).count(),
                tous.stream().filter(d -> d.getStatut() == StatutPersonnel.SUSPENDU).count(),
                tous.stream().filter(d -> d.getStatut() == StatutPersonnel.SORTI).count(),
                tous.stream().filter(d -> d.getAgent() == null && d.getStatut() != StatutPersonnel.SORTI).count(),
                tous.size());
    }

    /** Comptes de terrain (superviseur, chef d'équipe, agent) qui n'ont pas encore de dossier. */
    public List<Agent> comptesSansDossier() {
        Set<UUID> lies = repository.findAll().stream().filter(d -> d.getAgent() != null)
                .map(d -> d.getAgent().getId()).collect(Collectors.toSet());
        return agentRepository.findAll().stream()
                .filter(a -> a.getRole() == AgentRole.AGENT || a.getRole() == AgentRole.CHEF_EQUIPE
                        || a.getRole() == AgentRole.SUPERVISEUR)
                .filter(a -> !lies.contains(a.getId()))
                .sorted(Comparator.comparing(Agent::getFullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public List<PieceJointeRepository.Info> pieces(UUID dossierId) {
        return pieces.infos(dossierId);
    }

    public List<JournalDossier> journal(UUID dossierId) {
        return journal.findTop50ByDossierIdOrderByAtDesc(dossierId);
    }

    /** Campagnes dont le compte lié fait (ou a fait) partie de l'équipe. */
    @Transactional(readOnly = true)
    public List<com.onip.facm01.campagne.Campagne> campagnes(Dossier d) {
        if (d.getAgent() == null) {
            return List.of();
        }
        List<com.onip.facm01.campagne.Campagne> out = campagneMembres.findByAgent_Id(d.getAgent().getId()).stream()
                .map(CampagneMembre::getCampagne).toList();
        out.forEach(org.hibernate.Hibernate::initialize);
        return out;
    }

    /** Comptes qu'on peut lier à ce dossier : ceux sans dossier, les plus probables en premier. */
    public List<Agent> comptesLiables(Dossier d) {
        Set<UUID> lies = repository.findAll().stream().filter(x -> x.getAgent() != null)
                .map(x -> x.getAgent().getId()).collect(Collectors.toSet());
        // Le compte du super admin principal n'a pas de dossier et n'est proposé à personne.
        return agentRepository.findAll().stream()
                .filter(a -> !lies.contains(a.getId()) && !accountGuard.isPrincipal(a))
                .sorted(Comparator.comparing((Agent a) -> correspond(d, a) ? 0 : 1)
                        .thenComparing(Agent::getFullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    // ---------------------------------------------------------------- écriture

    @Transactional
    public Dossier creer(Formulaire f, String par) {
        Formulaire n = normaliser(f, null);
        Dossier d = new Dossier(UUID.randomUUID(), n.matricule(), n.nom(), par);
        appliquer(d, n);
        repository.save(d);
        noter(d.getId(), par, "Création du dossier (" + d.getType().label() + ")");
        return d;
    }

    @Transactional
    public Dossier modifier(UUID id, Formulaire f, String par) {
        Dossier d = get(id);
        Formulaire avant = Formulaire.de(d);
        Formulaire n = normaliser(f, d);
        appliquer(d, n);
        d.touch(par);
        List<String> changes = differences(avant, n);
        if (!changes.isEmpty()) {
            noter(id, par, "Modification : " + String.join(", ", changes));
        }
        return d;
    }

    /**
     * Contrôle et met en forme une saisie (sans rien enregistrer). existant = dossier modifié
     * (null pour une création) : sert au contrôle d'unicité du matricule.
     */
    public Formulaire normaliser(Formulaire f, Dossier existant) {
        String nom = texte(f.nom(), 80, "Le nom");
        if (nom == null) {
            throw new IllegalArgumentException("Le nom est obligatoire.");
        }
        TypePersonnel type = f.type() == null ? TypePersonnel.RECRUE_CAMPAGNE : f.type();
        StatutPersonnel statut = f.statut() == null ? StatutPersonnel.ACTIF : f.statut();

        String matricule = matricule(f.matricule());
        if (matricule == null) {
            if (existant != null) {
                matricule = existant.getMatricule();
            } else if (type == TypePersonnel.AGENT_ONIP) {
                throw new IllegalArgumentException("Le matricule est obligatoire pour un agent de l'ONIP.");
            } else {
                matricule = prochainMatriculeRecrue();
            }
        }
        if (!MATRICULE.matcher(matricule).matches()) {
            throw new IllegalArgumentException("Matricule « " + matricule + " » invalide (lettres, chiffres, tirets ; 40 caractères au plus).");
        }
        String m = matricule;
        repository.findByMatriculeIgnoreCase(m)
                .filter(autre -> existant == null || !autre.getId().equals(existant.getId()))
                .ifPresent(autre -> {
                    throw new IllegalArgumentException("Le matricule " + m + " est déjà celui de " + autre.getNomComplet() + ".");
                });

        String sexe = sexe(f.sexe());
        LocalDate today = today();
        if (f.dateNaissance() != null) {
            int age = java.time.Period.between(f.dateNaissance(), today).getYears();
            if (age < 16 || age > 100) {
                throw new IllegalArgumentException("Date de naissance invalide (" + f.dateNaissance() + ") : l'âge doit être entre 16 et 100 ans.");
            }
        }
        if (f.nombreEnfants() != null && (f.nombreEnfants() < 0 || f.nombreEnfants() > 30)) {
            throw new IllegalArgumentException("Nombre d'enfants invalide.");
        }
        String telephone = telephone(f.telephone(), "Le téléphone");
        String urgenceTel = telephone(f.urgenceTelephone(), "Le téléphone du contact d'urgence");
        String email = f.email() == null || f.email().isBlank() ? null : Identifiers.normalize(f.email());
        if (email != null && !Identifiers.isEmail(email)) {
            throw new IllegalArgumentException("Adresse e-mail invalide : " + f.email());
        }
        if (f.dateEntree() != null && f.dateEntree().isAfter(today.plusYears(1))) {
            throw new IllegalArgumentException("La date d'entrée est trop loin dans le futur.");
        }
        LocalDate dateSortie = f.dateSortie();
        String motif = texte(f.motifSortie(), 300, "Le motif de sortie");
        if (statut == StatutPersonnel.SORTI && dateSortie == null) {
            throw new IllegalArgumentException("Indiquez la date de sortie.");
        }
        if (statut != StatutPersonnel.SORTI) {
            dateSortie = null;
            motif = null;
        }
        if (dateSortie != null && f.dateEntree() != null && dateSortie.isBefore(f.dateEntree())) {
            throw new IllegalArgumentException("La date de sortie est avant la date d'entrée.");
        }
        return new Formulaire(matricule, nom, texte(f.postnom(), 80, "Le postnom"), texte(f.prenom(), 80, "Le prénom"),
                sexe, f.dateNaissance(), texte(f.lieuNaissance(), 120, "Le lieu de naissance"),
                texte(f.etatCivil(), 30, "L'état civil"), f.nombreEnfants(), texte(f.nationalite(), 60, "La nationalité"),
                texte(f.pieceType(), 60, "Le type de pièce"), texte(f.pieceNumero(), 60, "Le numéro de pièce"),
                telephone, email, texte(f.adresse(), 300, "L'adresse"), texte(f.niveauEtudes(), 80, "Le niveau d'études"),
                type, texte(f.fonction(), 120, "La fonction"), texte(f.grade(), 80, "Le grade"), f.dateEntree(), statut,
                dateSortie, motif, texte(f.urgenceNom(), 120, "Le contact d'urgence"), urgenceTel,
                texte(f.observations(), 2000, "Les observations"));
    }

    void appliquer(Dossier d, Formulaire n) {
        d.setMatricule(n.matricule());
        d.setNom(n.nom());
        d.setPostnom(n.postnom());
        d.setPrenom(n.prenom());
        d.setSexe(n.sexe());
        d.setDateNaissance(n.dateNaissance());
        d.setLieuNaissance(n.lieuNaissance());
        d.setEtatCivil(n.etatCivil());
        d.setNombreEnfants(n.nombreEnfants());
        d.setNationalite(n.nationalite());
        d.setPieceType(n.pieceType());
        d.setPieceNumero(n.pieceNumero());
        d.setTelephone(n.telephone());
        d.setEmail(n.email());
        d.setAdresse(n.adresse());
        d.setNiveauEtudes(n.niveauEtudes());
        d.setType(n.type());
        d.setFonction(n.fonction());
        d.setGrade(n.grade());
        d.setDateEntree(n.dateEntree());
        d.setStatut(n.statut());
        d.setDateSortie(n.dateSortie());
        d.setMotifSortie(n.motifSortie());
        d.setUrgenceNom(n.urgenceNom());
        d.setUrgenceTelephone(n.urgenceTelephone());
        d.setObservations(n.observations());
    }

    // ---------------------------------------------------------------- comptes de l'application

    @Transactional
    public void lier(UUID dossierId, UUID agentId, String par) {
        Dossier d = get(dossierId);
        Agent a = agentRepository.findById(agentId).orElseThrow(() -> new IllegalArgumentException("Compte introuvable."));
        repository.findByAgent_Id(agentId).filter(autre -> !autre.getId().equals(dossierId)).ifPresent(autre -> {
            throw new IllegalArgumentException("Ce compte est déjà lié au dossier de " + autre.getNomComplet() + ".");
        });
        d.setAgent(a);
        d.touch(par);
        noter(dossierId, par, "Lié au compte " + a.getUsername() + " (" + a.getRole().label() + ")");
    }

    @Transactional
    public void delier(UUID dossierId, String par) {
        Dossier d = get(dossierId);
        if (d.getAgent() != null) {
            noter(dossierId, par, "Délié du compte " + d.getAgent().getUsername());
            d.setAgent(null);
            d.touch(par);
        }
    }

    /**
     * Lie chaque dossier sans compte au compte qui lui correspond sans ambiguïté : même matricule,
     * même e-mail, ou même nom (un seul compte possible). Renvoie le nombre de liaisons faites.
     */
    @Transactional
    public int lierAutomatiquement(String par) {
        Set<UUID> lies = new HashSet<>();
        repository.findAll().stream().filter(d -> d.getAgent() != null).forEach(d -> lies.add(d.getAgent().getId()));
        List<Agent> libres = new ArrayList<>(agentRepository.findAll().stream()
                .filter(a -> !lies.contains(a.getId()) && !accountGuard.isPrincipal(a)).toList());
        int n = 0;
        for (Dossier d : repository.findByAgentIsNull()) {
            List<Agent> candidats = libres.stream().filter(a -> correspondFort(d, a)).toList();
            if (candidats.isEmpty()) {
                candidats = libres.stream().filter(a -> memeNom(d, a)).toList();
            }
            if (candidats.size() == 1) {
                Agent a = candidats.get(0);
                d.setAgent(a);
                d.touch(par);
                libres.remove(a);
                noter(d.getId(), par, "Lié automatiquement au compte " + a.getUsername());
                n++;
            }
        }
        return n;
    }

    private static boolean correspond(Dossier d, Agent a) {
        return correspondFort(d, a) || memeNom(d, a);
    }

    private static boolean correspondFort(Dossier d, Agent a) {
        String m = d.getMatricule();
        if (m != null && (m.equalsIgnoreCase(Objects.toString(a.getMatricule(), "")) || m.equalsIgnoreCase(a.getUsername()))) {
            return true;
        }
        return d.getEmail() != null && d.getEmail().equalsIgnoreCase(a.getUsername());
    }

    // Même nom, quel que soit l'ordre des mots, les accents et les majuscules.
    private static boolean memeNom(Dossier d, Agent a) {
        return !motsDuNom(d.getNomComplet()).isEmpty() && motsDuNom(d.getNomComplet()).equals(motsDuNom(a.getFullName()));
    }

    static List<String> motsDuNom(String nom) {
        return Arrays.stream(cle(nom).split(" ")).filter(s -> !s.isBlank()).sorted().toList();
    }

    // ---------------------------------------------------------------- pièces jointes

    @Transactional
    public PieceJointe ajouterPiece(UUID dossierId, CategoriePiece categorie, MultipartFile fichier, String par) {
        Dossier d = get(dossierId);
        if (fichier == null || fichier.isEmpty()) {
            throw new IllegalArgumentException("Choisissez un fichier.");
        }
        if (fichier.getSize() > PIECE_MAX_OCTETS) {
            throw new IllegalArgumentException("Fichier trop lourd (10 Mo au plus).");
        }
        byte[] contenu;
        try {
            contenu = fichier.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String type = typeReel(contenu);
        if (type == null) {
            throw new IllegalArgumentException("Format refusé : seuls les PDF, JPEG et PNG sont acceptés.");
        }
        PieceJointe p = pieces.save(new PieceJointe(d, categorie == null ? CategoriePiece.AUTRE : categorie,
                nomFichier(fichier.getOriginalFilename(), type), type, contenu, par));
        noter(dossierId, par, "Pièce ajoutée : " + p.getCategorie().label() + " (" + p.getNomFichier() + ")");
        return p;
    }

    public PieceJointe piece(UUID dossierId, UUID pieceId) {
        PieceJointe p = pieces.findById(pieceId).orElseThrow(() -> new IllegalArgumentException("Pièce introuvable."));
        if (!p.getDossier().getId().equals(dossierId)) {
            throw new IllegalArgumentException("Pièce introuvable.");
        }
        return p;
    }

    @Transactional
    public void supprimerPiece(UUID dossierId, UUID pieceId, String par) {
        PieceJointe p = piece(dossierId, pieceId);
        pieces.delete(p);
        noter(dossierId, par, "Pièce supprimée : " + p.getCategorie().label() + " (" + p.getNomFichier() + ")");
    }

    // Le type est lu dans les premiers octets du fichier, jamais dans ce que le navigateur annonce.
    static String typeReel(byte[] b) {
        if (b.length >= 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F') {
            return "application/pdf";
        }
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "image/png";
        }
        return null;
    }

    private static String nomFichier(String original, String type) {
        String base = original == null ? "" : original.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1).replaceAll("[^\\p{L}\\p{N} ._()-]", "_").trim();
        if (base.isEmpty() || base.startsWith(".")) {
            base = "piece";
        }
        if (base.length() > 150) {
            base = base.substring(0, 150);
        }
        String ext = switch (type) {
            case "application/pdf" -> ".pdf";
            case "image/png" -> ".png";
            default -> ".jpg";
        };
        String lower = base.toLowerCase(Locale.ROOT);
        return lower.endsWith(ext) || (ext.equals(".jpg") && lower.endsWith(".jpeg")) ? base : base + ext;
    }

    // ---------------------------------------------------------------- outils

    public void noter(UUID dossierId, String par, String action) {
        journal.save(new JournalDossier(dossierId, par, action));
    }

    /** Prochain matricule libre pour un recruté : REC-2026-0001, REC-2026-0002... */
    String prochainMatriculeRecrue() {
        String prefixe = "REC-" + Year.now(DashboardService.ZONE).getValue() + "-";
        int max = repository.matriculesCommencantPar(prefixe).stream()
                .map(s -> s.substring(prefixe.length()))
                .filter(s -> s.matches("\\d{1,6}"))
                .mapToInt(Integer::parseInt).max().orElse(0);
        return prefixe + String.format("%04d", max + 1);
    }

    static String matricule(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String onip = Identifiers.matricule(raw);
        return onip != null ? onip : raw.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    static String sexe(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String k = cle(raw);
        if (k.equals("m") || k.equals("h") || k.startsWith("masc") || k.startsWith("homme")) {
            return "M";
        }
        if (k.equals("f") || k.startsWith("fem") || k.startsWith("femme")) {
            return "F";
        }
        throw new IllegalArgumentException("Sexe « " + raw + " » non reconnu (M ou F).");
    }

    private static String telephone(String raw, String champ) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String t = raw.trim().replaceAll("[.\\-()/]", " ").replaceAll("\\s+", " ");
        // Numéro saisi comme nombre dans Excel : le 0 initial d'un portable congolais a disparu.
        if (t.matches("[89]\\d{8}")) {
            t = "0" + t;
        }
        if (!TELEPHONE.matcher(t).matches()) {
            throw new IllegalArgumentException(champ + " « " + raw + " » est invalide (9 chiffres au moins).");
        }
        return t;
    }

    /** Les chiffres seuls d'un numéro, sans le 0 ou l'indicatif +243 du début (pour comparer). */
    static String chiffres(String tel) {
        String c = tel == null ? "" : tel.replaceAll("\\D", "");
        if (c.startsWith("243") && c.length() == 12) {
            c = c.substring(3);
        }
        return c.startsWith("0") ? c.substring(1) : c;
    }

    private static String texte(String raw, int max, String champ) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String t = raw.trim().replaceAll("[\\t\\r]+", " ");
        if (t.length() > max) {
            throw new IllegalArgumentException(champ + " est trop long (" + max + " caractères au plus).");
        }
        return t;
    }

    /** Minuscules, sans accents ni ponctuation : pour comparer et chercher. */
    static String cle(String s) {
        if (s == null) {
            return "";
        }
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9@.+-]+", " ").trim();
    }

    private static List<String> differences(Formulaire a, Formulaire b) {
        Map<String, Function<Formulaire, Object>> champs = new java.util.LinkedHashMap<>();
        champs.put("matricule", Formulaire::matricule);
        champs.put("nom", Formulaire::nom);
        champs.put("postnom", Formulaire::postnom);
        champs.put("prénom", Formulaire::prenom);
        champs.put("sexe", Formulaire::sexe);
        champs.put("date de naissance", Formulaire::dateNaissance);
        champs.put("lieu de naissance", Formulaire::lieuNaissance);
        champs.put("état civil", Formulaire::etatCivil);
        champs.put("enfants", Formulaire::nombreEnfants);
        champs.put("nationalité", Formulaire::nationalite);
        champs.put("pièce d'identité", f -> f.pieceType() + "|" + f.pieceNumero());
        champs.put("téléphone", Formulaire::telephone);
        champs.put("e-mail", Formulaire::email);
        champs.put("adresse", Formulaire::adresse);
        champs.put("niveau d'études", Formulaire::niveauEtudes);
        champs.put("type", Formulaire::type);
        champs.put("fonction", Formulaire::fonction);
        champs.put("grade", Formulaire::grade);
        champs.put("date d'entrée", Formulaire::dateEntree);
        champs.put("statut", Formulaire::statut);
        champs.put("sortie", f -> f.dateSortie() + "|" + f.motifSortie());
        champs.put("contact d'urgence", f -> f.urgenceNom() + "|" + f.urgenceTelephone());
        champs.put("observations", Formulaire::observations);
        List<String> out = new ArrayList<>();
        champs.forEach((nom, get) -> {
            if (!Objects.equals(get.apply(a), get.apply(b))) {
                out.add(nom + (nom.equals("statut") ? " → " + b.statut().label() : ""));
            }
        });
        return out;
    }
}
