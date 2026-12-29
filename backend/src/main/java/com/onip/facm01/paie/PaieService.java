package com.onip.facm01.paie;

import com.onip.facm01.attendance.Attendance;
import com.onip.facm01.attendance.AttendanceRepository;
import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.conge.Conge;
import com.onip.facm01.conge.CongeService;
import com.onip.facm01.contrat.Contrat;
import com.onip.facm01.contrat.ContratRepository;
import com.onip.facm01.contrat.ModeRemuneration;
import com.onip.facm01.dashboard.DashboardService;
import com.onip.facm01.personnel.Dossier;
import com.onip.facm01.personnel.DossierRepository;
import com.onip.facm01.personnel.PersonnelService;
import com.onip.facm01.personnel.StatutPersonnel;
import com.onip.facm01.personnel.TypePersonnel;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.text.NumberFormat;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Paie de l'opération. Un état par mois, pour tout le personnel, calculé automatiquement :
 * <ul>
 *   <li>salaire de base des agents de l'ONIP (profil de paie), au prorata des jours en service ;</li>
 *   <li>chaque contrat du mois selon son mode : jours de présence (présent ou en retard, plus les
 *       jours ouvrables des congés approuvés et payés) × taux ; foyers enregistrés × taux ; forfait
 *       mensuel au prorata des jours couverts ;</li>
 *   <li>primes et retenues saisies par les RH (avec motif, conservées d'un recalcul à l'autre) ;</li>
 *   <li>retenues configurées par la DGA Finances, en % du brut.</li>
 * </ul>
 * Circuit : brouillon (RH : calcul, ajustements) → soumis → validé par la DGA Finances (ou rejeté,
 * retour en brouillon avec le motif) → payé. Tout est tracé dans le journal de la paie.
 */
@Service
public class PaieService {

    public static final List<String> DEVISES = List.of("CDF", "USD");
    private static final BigDecimal CENT = new BigDecimal("100");

    public record Total(String devise, BigDecimal brut, BigDecimal retenues, BigDecimal net, int lignes) {
        public String brutLisible() { return montant(brut) + " " + devise; }
        public String retenuesLisible() { return montant(retenues) + " " + devise; }
        public String netLisible() { return montant(net) + " " + devise; }
    }

    public record LigneRapport(String mois, String campagne, String devise, BigDecimal net, String statut) {
        public String netLisible() { return montant(net) + " " + devise; }
    }

    public record LigneHistorique(UUID etatId, LocalDate mois, String libelleMois, StatutPaie statut, String element, String net) {
    }

    public record BudgetCampagne(Campagne campagne, BigDecimal budget, BigDecimal payeCdf, BigDecimal payeUsd, Integer pourcentage) {
        public String budgetLisible() { return budget == null ? "—" : montant(budget) + " CDF"; }
        public String payeLisible() {
            String s = montant(payeCdf) + " CDF";
            return payeUsd.signum() == 0 ? s : s + " + " + montant(payeUsd) + " USD";
        }
    }

    private final EtatPaieRepository etats;
    private final LignePaieRepository lignes;
    private final RetenueRepository retenues;
    private final ProfilPaieRepository profils;
    private final JournalPaieRepository journal;
    private final DossierRepository dossiers;
    private final ContratRepository contrats;
    private final AttendanceRepository presences;
    private final CongeService conges;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectifJournalierService objectifs;
    private final com.onip.facm01.notification.NotificationService notifications;
    private final com.onip.facm01.agent.AgentRepository comptes;
    private final com.onip.facm01.campagne.CampagneMembreRepository membres;
    private final com.onip.facm01.contrat.BaremeRepository baremes;

    public PaieService(EtatPaieRepository etats, LignePaieRepository lignes, RetenueRepository retenues,
                       ProfilPaieRepository profils, JournalPaieRepository journal, DossierRepository dossiers,
                       ContratRepository contrats, AttendanceRepository presences, CongeService conges,
                       NamedParameterJdbcTemplate jdbc, ObjectifJournalierService objectifs,
                       com.onip.facm01.notification.NotificationService notifications, com.onip.facm01.agent.AgentRepository comptes,
                       com.onip.facm01.campagne.CampagneMembreRepository membres, com.onip.facm01.contrat.BaremeRepository baremes) {
        this.membres = membres;
        this.baremes = baremes;
        this.etats = etats;
        this.lignes = lignes;
        this.retenues = retenues;
        this.profils = profils;
        this.journal = journal;
        this.dossiers = dossiers;
        this.contrats = contrats;
        this.presences = presences;
        this.conges = conges;
        this.jdbc = jdbc;
        this.objectifs = objectifs;
        this.notifications = notifications;
        this.comptes = comptes;
    }

    // ---------------------------------------------------------------- consultation

    public EtatPaie get(UUID id) {
        return etats.findById(id).orElseThrow(() -> new IllegalArgumentException("État de paie introuvable."));
    }

    public List<EtatPaie> etats() {
        return etats.findAllByOrderByMoisDesc();
    }

    @Transactional(readOnly = true)
    public List<LignePaie> lignes(UUID etatId) {
        return lignes.findByEtat_Id(etatId).stream()
                .sorted(Comparator.comparing((LignePaie l) -> l.getDossier().getNomComplet(), String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(l -> l.getContrat() == null ? "" : l.getContrat().getNumero()))
                .toList();
    }

    public static List<Total> totaux(List<LignePaie> ls) {
        Map<String, List<LignePaie>> parDevise = ls.stream().collect(Collectors.groupingBy(LignePaie::getDevise, TreeMap::new, Collectors.toList()));
        List<Total> out = new ArrayList<>();
        parDevise.forEach((dev, l) -> out.add(new Total(dev,
                l.stream().map(LignePaie::getBrut).reduce(BigDecimal.ZERO, BigDecimal::add),
                l.stream().map(x -> x.getRetenuesLegales().add(x.getRetenuesManuelles())).reduce(BigDecimal.ZERO, BigDecimal::add),
                l.stream().map(LignePaie::getNet).reduce(BigDecimal.ZERO, BigDecimal::add), l.size())));
        return out;
    }

    @Transactional(readOnly = true)
    public Map<UUID, List<Total>> totauxParEtat() {
        Map<UUID, List<Total>> out = new HashMap<>();
        lignes.findAll().stream().collect(Collectors.groupingBy(l -> l.getEtat().getId()))
                .forEach((id, l) -> out.put(id, totaux(l)));
        return out;
    }

    public List<JournalPaie> journal(UUID etatId) {
        return journal.findTop100ByEtatIdOrderByAtDesc(etatId);
    }

    public long aValider() {
        return etats.countByStatut(StatutPaie.SOUMIS);
    }

    /** Agents de l'ONIP actifs sans salaire de base renseigné (rappel sur la page d'un état). */
    public long onipSansSalaire() {
        Set<UUID> avecSalaire = profils.findAll().stream().filter(p -> p.getSalaireBase() != null)
                .map(ProfilPaie::getDossierId).collect(Collectors.toSet());
        return dossiers.findAll().stream().filter(d -> d.getType() == TypePersonnel.AGENT_ONIP)
                .filter(d -> d.getStatut() != StatutPersonnel.SORTI).filter(d -> !avecSalaire.contains(d.getId())).count();
    }

    // ---------------------------------------------------------------- profil de paie d'une personne

    /** Paie d'une personne, mois par mois (page du dossier). */
    @Transactional(readOnly = true)
    public List<LigneHistorique> historique(UUID dossierId) {
        return lignes.findByDossier_Id(dossierId).stream()
                .map(l -> new LigneHistorique(l.getEtat().getId(), l.getEtat().getMois(), l.getEtat().getLibelle(), l.getEtat().getStatut(),
                        l.getLibelle(), l.getNetLisible()))
                .sorted(Comparator.comparing(LigneHistorique::mois).reversed())
                .toList();
    }

    public ProfilPaie profil(UUID dossierId) {
        return profils.findById(dossierId).orElse(null);
    }

    @Transactional
    public ProfilPaie enregistrerProfil(UUID dossierId, BigDecimal salaireBase, String devise, String mode, String operateur,
                                        String numero, String par) {
        Dossier d = dossiers.findById(dossierId).orElseThrow(() -> new IllegalArgumentException("Dossier introuvable."));
        if (salaireBase != null && (salaireBase.signum() < 0 || salaireBase.scale() > 2 || salaireBase.compareTo(new BigDecimal("1000000000")) > 0)) {
            throw new IllegalArgumentException("Salaire de base invalide.");
        }
        if (salaireBase != null && d.getType() != TypePersonnel.AGENT_ONIP) {
            throw new IllegalArgumentException("Le salaire de base concerne les agents de l'ONIP ; un recruté est payé selon son contrat.");
        }
        String dev = devise == null || devise.isBlank() ? "CDF" : devise.trim().toUpperCase();
        if (!DEVISES.contains(dev)) {
            throw new IllegalArgumentException("Devise : CDF ou USD.");
        }
        String m = mode == null || mode.isBlank() ? null : mode.trim();
        if (m != null && !ProfilPaie.MODES.contains(m)) {
            throw new IllegalArgumentException("Moyen de paiement : la banque ou Mobile Money.");
        }
        String num = numero == null || numero.isBlank() ? null : numero.trim();
        String op = operateur == null || operateur.isBlank() ? null : operateur.trim().replaceAll("\\s+", " ");
        if (m == null) {
            op = null;
            num = null;
        } else if ("Mobile Money".equals(m)) {
            String saisi = op;
            op = ProfilPaie.OPERATEURS_MOBILE.stream().filter(o -> o.equalsIgnoreCase(saisi)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Opérateur Mobile Money : "
                            + String.join(", ", ProfilPaie.OPERATEURS_MOBILE) + "."));
            if (num == null) {
                throw new IllegalArgumentException("Indiquez le numéro Mobile Money.");
            }
            num = num.replaceAll("[\\s.-]", "");
            if (!num.matches("(\\+243|0)?[89][0-9]{8}")) {
                throw new IllegalArgumentException("Numéro Mobile Money invalide (ex. 0812345678 ou +243812345678).");
            }
        } else {
            if (op == null) {
                throw new IllegalArgumentException("Indiquez le nom de la banque.");
            }
            if (op.length() > 60) {
                throw new IllegalArgumentException("Nom de la banque : 60 caractères au plus.");
            }
            if (num == null) {
                throw new IllegalArgumentException("Indiquez le numéro de compte bancaire.");
            }
            if (num.length() > 40 || !num.matches("[0-9A-Za-z +./-]+")) {
                throw new IllegalArgumentException("Numéro de compte invalide.");
            }
        }
        ProfilPaie p = profils.findById(dossierId).orElseGet(() -> new ProfilPaie(dossierId));
        p.setSalaireBase(salaireBase);
        p.setDeviseSalaire(salaireBase == null ? null : dev);
        p.setModePaiement(m);
        p.setOperateur(op);
        p.setNumeroPaiement(num);
        p.touch(par);
        profils.save(p);
        return p;
    }

    // ---------------------------------------------------------------- calcul

    @Transactional
    public EtatPaie creer(LocalDate mois, String par) {
        if (mois == null) {
            throw new IllegalArgumentException("Choisissez le mois.");
        }
        LocalDate m = mois.withDayOfMonth(1);
        if (m.isAfter(PersonnelService.today().withDayOfMonth(1))) {
            throw new IllegalArgumentException("On ne prépare pas la paie d'un mois qui n'a pas commencé.");
        }
        if (etats.findByMois(m).isPresent()) {
            throw new IllegalArgumentException("L'état de paie de ce mois existe déjà.");
        }
        EtatPaie e = etats.save(new EtatPaie(m, par));
        calculer(e);
        noter(e.getId(), par, "État créé et calculé (" + lignes.findByEtat_Id(e.getId()).size() + " ligne(s))");
        return e;
    }

    @Transactional
    public EtatPaie recalculer(UUID id, String par) {
        EtatPaie e = get(id);
        exigerBrouillon(e);
        calculer(e);
        noter(id, par, "Recalcul (" + lignes.findByEtat_Id(id).size() + " ligne(s))");
        return e;
    }

    private void calculer(EtatPaie e) {
        LocalDate debut = e.getMois();
        LocalDate fin = e.getFinMois();
        int joursMois = debut.lengthOfMonth();

        // Primes et retenues saisies : gardées d'un calcul à l'autre.
        Map<String, LignePaie> anciennes = lignes.findByEtat_Id(e.getId()).stream()
                .collect(Collectors.toMap(LignePaie::cle, l -> l, (a, b) -> a));
        lignes.deleteByEtat_Id(e.getId());
        lignes.flush();

        List<Retenue> actives = retenues.findAll().stream().filter(Retenue::isActif).toList();
        Map<UUID, ProfilPaie> profilsParDossier = profils.findAll().stream().collect(Collectors.toMap(ProfilPaie::getDossierId, p -> p));
        Map<UUID, List<Contrat>> contratsParDossier = contrats.findAll().stream()
                .collect(Collectors.groupingBy(c -> c.getDossier().getId()));
        // Membres d'une campagne avec une catégorie : payés selon la grille de la campagne.
        Map<UUID, List<com.onip.facm01.campagne.CampagneMembre>> membresParCompte = membres.findAll().stream()
                .filter(m -> m.getCategorie() != null)
                .collect(Collectors.groupingBy(m -> m.getAgent().getId()));
        Map<UUID, List<com.onip.facm01.contrat.Bareme>> grilles = baremes.findAll().stream()
                .collect(Collectors.groupingBy(b -> b.getCampagne().getId()));

        List<LignePaie> nouvelles = new ArrayList<>();
        for (Dossier d : dossiers.findAll()) {
            LocalDate entree = d.getDateEntree() != null && d.getDateEntree().isAfter(debut) ? d.getDateEntree() : debut;
            LocalDate sortie = d.getDateSortie() != null && d.getDateSortie().isBefore(fin) ? d.getDateSortie() : fin;
            if (d.getStatut() == StatutPersonnel.SORTI && d.getDateSortie() != null && d.getDateSortie().isBefore(debut)) {
                continue;
            }
            ProfilPaie profil = profilsParDossier.get(d.getId());
            String paiement = profil == null ? null : profil.getPaiementLisible();

            // Salaire de base des agents de l'ONIP.
            if (d.getType() == TypePersonnel.AGENT_ONIP && profil != null && profil.getSalaireBase() != null && !sortie.isBefore(entree)) {
                long jours = ChronoUnit.DAYS.between(entree, sortie) + 1;
                LignePaie l = new LignePaie(e, d, null, null, "Salaire de base", profil.getDeviseSalaire());
                l.setQuantite(BigDecimal.valueOf(jours));
                l.setTaux(profil.getSalaireBase());
                l.setMontantBase(arrondi(profil.getSalaireBase().multiply(BigDecimal.valueOf(jours))
                        .divide(BigDecimal.valueOf(joursMois), 6, RoundingMode.HALF_UP)));
                l.setDetailCalcul(montant(profil.getSalaireBase()) + " " + profil.getDeviseSalaire() + " par mois" + (jours < joursMois ? " × " + jours + "/" + joursMois + " jours" : ""));
                nouvelles.add(finir(l, d, paiement, anciennes, actives));
            }

            // Campagnes du mois : catégorie choisie à l'affectation × grille de la campagne.
            Set<UUID> payeesParCampagne = new HashSet<>();
            UUID compteDossier = d.getAgent() == null ? null : d.getAgent().getId();
            for (com.onip.facm01.campagne.CampagneMembre m : compteDossier == null ? List.<com.onip.facm01.campagne.CampagneMembre>of()
                    : membresParCompte.getOrDefault(compteDossier, List.of())) {
                com.onip.facm01.campagne.Campagne camp = m.getCampagne();
                com.onip.facm01.contrat.Bareme bar = grilles.getOrDefault(camp.getId(), List.of()).stream()
                        .filter(x -> com.onip.facm01.contrat.GrilleService.cle(x.getFonction())
                                .equals(com.onip.facm01.contrat.GrilleService.cle(m.getCategorie())))
                        .findFirst().orElse(null);
                if (bar == null) {
                    continue;
                }
                payeesParCampagne.add(camp.getId());
                LocalDate a = max(max(m.debutPourLui(), debut), entree);
                LocalDate b = min(camp.getDateFin() == null ? fin : min(camp.getDateFin(), fin), sortie);
                if (b.isBefore(a)) {
                    continue;
                }
                LignePaie l = new LignePaie(e, d, null, camp, camp.getNom() + " · " + bar.getFonction(), bar.getDevise());
                ligneCampagne(l, m, bar, compteDossier, d, a, b, joursMois);
                nouvelles.add(finir(l, d, paiement, anciennes, actives));
            }

            // Contrats du mois (sauf ceux d'une campagne déjà payée par la catégorie de la personne).
            for (Contrat c : contratsParDossier.getOrDefault(d.getId(), List.of())) {
                if (c.getMontant() == null || c.getModeRemuneration() == null) {
                    continue;
                }
                if (c.getCampagne() != null && payeesParCampagne.contains(c.getCampagne().getId())) {
                    continue;
                }
                LocalDate a = c.getDateDebut().isAfter(debut) ? c.getDateDebut() : debut;
                LocalDate b = c.getFinEffective().isBefore(fin) ? c.getFinEffective() : fin;
                if (b.isBefore(a)) {
                    continue;
                }
                LignePaie l = new LignePaie(e, d, c, c.getCampagne(), c.getNumero() + " · " + c.getFonction(), c.getDevise());
                l.setTaux(c.getMontant());
                UUID compte = d.getAgent() == null ? null : d.getAgent().getId();
                switch (c.getModeRemuneration()) {
                    case JOURNALIER -> {
                        Set<LocalDate> jours = new HashSet<>();
                        if (compte != null) {
                            presences.findForAgents(List.of(compte), a, b).stream()
                                    .filter(x -> x.getStatus().venu()).map(Attendance::getJour).forEach(jours::add);
                        }
                        int presents = jours.size();
                        for (Conge cg : conges.payesApprouves(d.getId(), a, b)) {
                            for (LocalDate j = cg.getDateDebut().isBefore(a) ? a : cg.getDateDebut();
                                 !j.isAfter(b) && !j.isAfter(cg.getDateFin()); j = j.plusDays(1)) {
                                if (j.getDayOfWeek() != DayOfWeek.SUNDAY) {
                                    jours.add(j);
                                }
                            }
                        }
                        int congesPayes = jours.size() - presents;
                        // (Transport + Prime + Extra) × jours de présence.
                        BigDecimal parJour = c.getTauxJournalier();
                        l.setTaux(parJour);
                        l.setQuantite(BigDecimal.valueOf(jours.size()));
                        l.setMontantBase(arrondi(parJour.multiply(BigDecimal.valueOf(jours.size()))));
                        l.setDetailCalcul(presents + " jour(s) de présence" + (congesPayes > 0 ? " + " + congesPayes + " jour(s) de congé payé" : "")
                                + " × " + montant(parJour) + " " + c.getDevise() + detailJour(c));
                        if (compte == null) {
                            l.setAlerte("Pas de compte dans l'application : présences inconnues (à saisir en prime)");
                        }
                    }
                    case RENDEMENT -> {
                        int foyers = compte == null ? 0 : foyers(compte, a, b);
                        l.setQuantite(BigDecimal.valueOf(foyers));
                        l.setMontantBase(arrondi(c.getMontant().multiply(BigDecimal.valueOf(foyers))));
                        l.setDetailCalcul(foyers + " foyer(s) enregistré(s) × " + montant(c.getMontant()) + " " + c.getDevise());
                        if (compte == null) {
                            l.setAlerte("Pas de compte dans l'application : foyers inconnus (à saisir en prime)");
                        }
                    }
                    case OBJECTIF -> {
                        // Montant × jours où la personne a atteint son target journalier de foyers.
                        if (compte == null) {
                            l.setQuantite(BigDecimal.ZERO);
                            l.setMontantBase(BigDecimal.ZERO);
                            l.setDetailCalcul("Montant par jour où le target est atteint : " + montant(c.getMontant()) + " " + c.getDevise());
                            l.setAlerte("Pas de compte dans l'application : foyers inconnus (à saisir en prime)");
                        } else {
                            ObjectifJournalierService.Jours r = objectifs.jours(c, compte, a, b);
                            l.setQuantite(BigDecimal.valueOf(r.atteints()));
                            l.setMontantBase(arrondi(c.getMontant().multiply(BigDecimal.valueOf(r.atteints()))));
                            l.setDetailCalcul(r.atteints() + " jour(s) avec le target atteint (" + r.objectif() + " foyers par jour ; "
                                    + r.foyers() + " foyer(s) sur la période) × " + montant(c.getMontant()) + " " + c.getDevise());
                            if (r.objectif() <= 0) {
                                l.setAlerte("Target journalier inconnu : aucun jour ne peut être compté");
                            }
                        }
                    }
                    case FORFAIT -> {
                        // (Transport + prime + extra) du mois, au prorata des jours couverts.
                        long jours = ChronoUnit.DAYS.between(a, b) + 1;
                        BigDecimal parMois = c.getTotalMensuel();
                        l.setTaux(parMois);
                        l.setQuantite(BigDecimal.valueOf(jours));
                        l.setMontantBase(arrondi(parMois.multiply(BigDecimal.valueOf(jours))
                                .divide(BigDecimal.valueOf(joursMois), 6, RoundingMode.HALF_UP)));
                        l.setDetailCalcul(montant(parMois) + " " + c.getDevise() + " par mois" + detailJour(c)
                                + (jours < joursMois ? " × " + jours + "/" + joursMois + " jours" : ""));
                    }
                }
                nouvelles.add(finir(l, d, paiement, anciennes, actives));
            }
        }
        lignes.saveAll(nouvelles);
        e.setCalculeAt(Instant.now());
    }

    private LignePaie finir(LignePaie l, Dossier d, String paiement, Map<String, LignePaie> anciennes, List<Retenue> actives) {
        LignePaie ancienne = anciennes.get(l.cle());
        if (ancienne != null) {
            l.setPrimes(ancienne.getPrimes());
            l.setRetenuesManuelles(ancienne.getRetenuesManuelles());
            l.setMotifAjustement(ancienne.getMotifAjustement());
        }
        l.setPaiement(paiement);
        if (paiement == null && l.getAlerte() == null) {
            l.setAlerte("Moyen de paiement non renseigné");
        }
        if (d.getStatut() == StatutPersonnel.SUSPENDU) {
            l.setAlerte("Suspendu(e) : à vérifier avant paiement");
        }
        appliquerRetenues(l, d, actives);
        return l;
    }

    private static void appliquerRetenues(LignePaie l, Dossier d, List<Retenue> actives) {
        BigDecimal total = BigDecimal.ZERO;
        List<String> detail = new ArrayList<>();
        for (Retenue r : actives) {
            boolean concerne = r.getCible() == Retenue.Cible.TOUS
                    || (r.getCible() == Retenue.Cible.AGENT_ONIP && d.getType() == TypePersonnel.AGENT_ONIP)
                    || (r.getCible() == Retenue.Cible.RECRUE_CAMPAGNE && d.getType() == TypePersonnel.RECRUE_CAMPAGNE);
            if (!concerne) {
                continue;
            }
            BigDecimal m = arrondi(l.getBrut().multiply(r.getTaux()).divide(CENT, 6, RoundingMode.HALF_UP));
            total = total.add(m);
            detail.add(r.getLibelle() + " " + r.getTaux().stripTrailingZeros().toPlainString() + " % : " + montant(m));
        }
        l.setRetenuesLegales(total);
        l.setDetailRetenues(detail.isEmpty() ? null : String.join(" ; ", detail));
    }

    private static LocalDate max(LocalDate x, LocalDate y) {
        return x.isAfter(y) ? x : y;
    }

    private static LocalDate min(LocalDate x, LocalDate y) {
        return x.isBefore(y) ? x : y;
    }

    /** Jours payés par présence : présences notées (présent, en retard) et congés payés approuvés, hors dimanches. */
    private int[] joursPayes(Dossier d, UUID compte, LocalDate a, LocalDate b) {
        Set<LocalDate> jours = new HashSet<>();
        if (compte != null) {
            presences.findForAgents(List.of(compte), a, b).stream()
                    .filter(x -> x.getStatus().venu()).map(Attendance::getJour).forEach(jours::add);
        }
        int presents = jours.size();
        for (Conge cg : conges.payesApprouves(d.getId(), a, b)) {
            for (LocalDate j = cg.getDateDebut().isBefore(a) ? a : cg.getDateDebut();
                 !j.isAfter(b) && !j.isAfter(cg.getDateFin()); j = j.plusDays(1)) {
                if (j.getDayOfWeek() != DayOfWeek.SUNDAY) {
                    jours.add(j);
                }
            }
        }
        return new int[]{presents, jours.size() - presents};
    }

    /** Ligne payée selon la catégorie d'un membre de campagne, du jour a au jour b. */
    private void ligneCampagne(LignePaie l, com.onip.facm01.campagne.CampagneMembre m, com.onip.facm01.contrat.Bareme bar,
                               UUID compte, Dossier d, LocalDate a, LocalDate b, int joursMois) {
        BigDecimal taux = bar.getMontant();
        String devise = bar.getDevise();
        String detail = bar.getDecomposition() == null ? "" : " (" + bar.getDecomposition() + ")";
        l.setTaux(taux);
        switch (bar.getMode()) {
            case JOURNALIER -> {
                int[] j = joursPayes(d, compte, a, b);
                int n = j[0] + j[1];
                l.setQuantite(BigDecimal.valueOf(n));
                l.setMontantBase(arrondi(taux.multiply(BigDecimal.valueOf(n))));
                l.setDetailCalcul(j[0] + " jour(s) de présence" + (j[1] > 0 ? " + " + j[1] + " jour(s) de congé payé" : "")
                        + " × " + montant(taux) + " " + devise + detail);
            }
            case FORFAIT -> {
                long jours = ChronoUnit.DAYS.between(a, b) + 1;
                l.setQuantite(BigDecimal.valueOf(jours));
                l.setMontantBase(arrondi(taux.multiply(BigDecimal.valueOf(jours))
                        .divide(BigDecimal.valueOf(joursMois), 6, RoundingMode.HALF_UP)));
                l.setDetailCalcul(montant(taux) + " " + devise + " par mois" + detail
                        + (jours < joursMois ? " × " + jours + "/" + joursMois + " jours" : ""));
            }
            case OBJECTIF -> {
                int objectif = m.objectifEffectif(m.getCampagne().getObjectifJour());
                int atteints = 0, total = 0;
                if (compte != null) {
                    for (Map.Entry<LocalDate, Integer> x : objectifs.foyersParJour(compte, a, b).entrySet()) {
                        total += x.getValue();
                        if (objectif > 0 && x.getValue() >= objectif) {
                            atteints++;
                        }
                    }
                }
                l.setQuantite(BigDecimal.valueOf(atteints));
                l.setMontantBase(arrondi(taux.multiply(BigDecimal.valueOf(atteints))));
                l.setDetailCalcul(atteints + " jour(s) avec le target atteint (" + objectif + " foyers par jour ; "
                        + total + " foyer(s) sur la période) × " + montant(taux) + " " + devise);
                if (objectif <= 0) {
                    l.setAlerte("Target journalier inconnu : aucun jour ne peut être compté");
                }
            }
            case RENDEMENT -> {
                int foyers = compte == null ? 0 : foyers(compte, a, b);
                l.setQuantite(BigDecimal.valueOf(foyers));
                l.setMontantBase(arrondi(taux.multiply(BigDecimal.valueOf(foyers))));
                l.setDetailCalcul(foyers + " foyer(s) enregistré(s) × " + montant(taux) + " " + devise);
            }
        }
        // Prime spéciale : montants saisis par le DGA Tech sur les jours de présence de la personne.
        if (compte != null) {
            List<Attendance> primes = presences.findForAgents(List.of(compte), a, b).stream()
                    .filter(x -> x.getStatus().venu() && x.isPrimeSpeciale()).toList();
            if (!primes.isEmpty()) {
                BigDecimal total = primes.stream().map(Attendance::primeSpeciale).reduce(BigDecimal.ZERO, BigDecimal::add);
                l.setMontantBase(arrondi(l.getMontantBase().add(total)));
                l.setDetailCalcul(l.getDetailCalcul() + " + prime spéciale " + montant(total) + " " + devise
                        + " (" + primes.size() + " jour(s))");
            }
        }
    }

    private int foyers(UUID agentId, LocalDate a, LocalDate b) {
        Integer n = jdbc.queryForObject("select count(*) from households where archived = false and agent_id = :id "
                        + "and created_at >= :du and created_at < :au",
                new MapSqlParameterSource("id", agentId)
                        .addValue("du", Timestamp.from(a.atStartOfDay(DashboardService.ZONE).toInstant()))
                        .addValue("au", Timestamp.from(b.plusDays(1).atStartOfDay(DashboardService.ZONE).toInstant())),
                Integer.class);
        return n == null ? 0 : n;
    }

    // ---------------------------------------------------------------- ajustements et circuit

    @Transactional
    public LignePaie ajuster(UUID etatId, UUID ligneId, BigDecimal primes, BigDecimal retenuesManuelles, String motif, String par) {
        EtatPaie e = get(etatId);
        exigerBrouillon(e);
        LignePaie l = lignes.findById(ligneId).filter(x -> x.getEtat().getId().equals(etatId))
                .orElseThrow(() -> new IllegalArgumentException("Ligne introuvable."));
        BigDecimal p = primes == null ? BigDecimal.ZERO : primes;
        BigDecimal r = retenuesManuelles == null ? BigDecimal.ZERO : retenuesManuelles;
        if (p.signum() < 0 || r.signum() < 0 || p.scale() > 2 || r.scale() > 2) {
            throw new IllegalArgumentException("Montants invalides (positifs, deux décimales au plus).");
        }
        String m = motif == null || motif.isBlank() ? null : motif.trim();
        if ((p.signum() > 0 || r.signum() > 0) && m == null) {
            throw new IllegalArgumentException("Indiquez le motif de la prime ou de la retenue.");
        }
        if (m != null && m.length() > 300) {
            throw new IllegalArgumentException("Motif trop long (300 caractères au plus).");
        }
        l.setPrimes(p);
        l.setRetenuesManuelles(r);
        l.setMotifAjustement(m);
        appliquerRetenues(l, l.getDossier(), retenues.findAll().stream().filter(Retenue::isActif).toList());
        noter(etatId, par, l.getDossier().getNomComplet() + " (" + l.getLibelle() + ") : prime " + montant(p) + ", retenue "
                + montant(r) + " " + l.getDevise() + (m != null ? " — " + m : ""));
        return l;
    }

    private static final List<com.onip.facm01.agent.AgentRole> DGA_FINANCES =
            List.of(com.onip.facm01.agent.AgentRole.DGA_FINANCES, com.onip.facm01.agent.AgentRole.GESTIONNAIRE_RH);
    private static final List<com.onip.facm01.agent.AgentRole> DGA_TECH = List.of(com.onip.facm01.agent.AgentRole.DGA_TECH);
    private static final List<com.onip.facm01.agent.AgentRole> DG = List.of(com.onip.facm01.agent.AgentRole.DIRECTION_GENERALE);

    private static String commentaire(String c, boolean obligatoire, String manque) {
        String t = c == null ? "" : c.trim();
        if (t.isEmpty()) {
            if (obligatoire) {
                throw new IllegalArgumentException(manque);
            }
            return null;
        }
        if (t.length() > 500) {
            throw new IllegalArgumentException("Commentaire trop long (500 caractères au plus).");
        }
        return t;
    }

    private String nom(String username) {
        return comptes.findByUsername(username).map(com.onip.facm01.agent.Agent::getFullName).orElse(username);
    }

    private String resume(UUID id) {
        List<LignePaie> ls = lignes.findByEtat_Id(id);
        return ls.size() + " ligne(s), net à payer " + totaux(ls).stream().map(Total::netLisible).collect(Collectors.joining(" + "));
    }

    /** Le DGA Tech soumet l'état à la DGA Finances et RH, toujours avec un commentaire. */
    @Transactional
    public EtatPaie soumettre(UUID id, String commentaire, String par) {
        EtatPaie e = get(id);
        exigerBrouillon(e);
        if (lignes.findByEtat_Id(id).isEmpty()) {
            throw new IllegalArgumentException("L'état ne contient aucune ligne.");
        }
        String c = commentaire(commentaire, true, "Ajoutez un commentaire pour la DGA Finances avant de soumettre.");
        e.soumettre(par, c);
        noter(id, par, "Soumis à la validation de la DGA Finances : " + c);
        String lien = "/dashboard/paie/" + id;
        notifications.notifierRoles(DGA_FINANCES, "État de paie de " + e.getLibelle() + " à valider",
                resume(id) + ". Soumis par " + nom(par) + " : « " + c + " ».", lien);
        notifications.notifierRoles(DGA_TECH, "État de paie de " + e.getLibelle() + " soumis à la DGA Finances",
                "Soumis par " + nom(par) + ". En attente de validation.", lien);
        return e;
    }

    /** La DGA Finances valide : la Direction générale le voit alors, en lecture seule. */
    @Transactional
    public EtatPaie valider(UUID id, String commentaire, String par) {
        EtatPaie e = get(id);
        if (e.getStatut() != StatutPaie.SOUMIS) {
            throw new IllegalArgumentException("Seul un état soumis peut être validé.");
        }
        String c = commentaire(commentaire, false, null);
        e.valider(par, c);
        noter(id, par, "Validé par la DGA Finances" + (c != null ? " : " + c : ""));
        String lien = "/dashboard/paie/" + id;
        String detail = resume(id) + ". Validé par " + nom(par) + (c != null ? " : « " + c + " »" : "") + ".";
        notifications.notifierRoles(DGA_TECH, "État de paie de " + e.getLibelle() + " validé", detail, lien);
        notifications.notifierRoles(DG, "État de paie de " + e.getLibelle() + " validé par la DGA Finances", detail, lien);
        return e;
    }

    /** La DGA Finances rejette avec un motif : l'état revient en brouillon chez le DGA Tech. */
    @Transactional
    public EtatPaie rejeter(UUID id, String motif, String par) {
        EtatPaie e = get(id);
        if (e.getStatut() != StatutPaie.SOUMIS) {
            throw new IllegalArgumentException("Seul un état soumis peut être rejeté.");
        }
        String m = commentaire(motif, true, "Indiquez le motif du rejet.");
        e.rejeter(m);
        noter(id, par, "Rejeté par la DGA Finances : " + m);
        notifications.notifierRoles(DGA_TECH, "État de paie de " + e.getLibelle() + " rejeté",
                "Rejeté par " + nom(par) + " : « " + m + " ». Corrigez-le puis soumettez-le à nouveau.", "/dashboard/paie/" + id);
        return e;
    }

    @Transactional
    public EtatPaie payer(UUID id, String par) {
        EtatPaie e = get(id);
        if (e.getStatut() != StatutPaie.VALIDE) {
            throw new IllegalArgumentException("Seul un état validé peut être marqué payé.");
        }
        e.payer(par);
        noter(id, par, "Marqué payé");
        String lien = "/dashboard/paie/" + id;
        String detail = resume(id) + ". Marqué payé par " + nom(par) + ".";
        notifications.notifierRoles(List.of(com.onip.facm01.agent.AgentRole.DGA_TECH, com.onip.facm01.agent.AgentRole.DIRECTION_GENERALE),
                "État de paie de " + e.getLibelle() + " payé", detail, lien);
        return e;
    }

    @Transactional
    public void supprimer(UUID id, String par) {
        EtatPaie e = get(id);
        exigerBrouillon(e);
        lignes.deleteByEtat_Id(id);
        etats.delete(e);
        noter(id, par, "Brouillon de " + e.getLibelle() + " supprimé");
    }

    private static void exigerBrouillon(EtatPaie e) {
        if (e.getStatut() != StatutPaie.BROUILLON) {
            throw new IllegalArgumentException("L'état est " + e.getStatut().label().toLowerCase()
                    + " : il ne peut plus être modifié.");
        }
    }

    // ---------------------------------------------------------------- retenues

    public List<Retenue> retenues() {
        return retenues.findAllByOrderByLibelleAsc();
    }

    @Transactional
    public Retenue enregistrerRetenue(UUID id, String libelle, BigDecimal taux, Retenue.Cible cible, boolean actif, String par) {
        String lib = libelle == null ? "" : libelle.trim();
        if (lib.isEmpty() || lib.length() > 80) {
            throw new IllegalArgumentException("Libellé obligatoire (80 caractères au plus).");
        }
        if (taux == null || taux.signum() < 0 || taux.compareTo(CENT) > 0 || taux.scale() > 3) {
            throw new IllegalArgumentException("Taux entre 0 et 100 %.");
        }
        Retenue r = id == null ? new Retenue(lib, taux, cible == null ? Retenue.Cible.TOUS : cible)
                : retenues.findById(id).orElseThrow(() -> new IllegalArgumentException("Retenue introuvable."));
        r.setLibelle(lib);
        r.setTaux(taux);
        r.setCible(cible == null ? Retenue.Cible.TOUS : cible);
        r.setActif(actif);
        retenues.save(r);
        noter(null, par, "Retenue « " + lib + " » : " + taux.stripTrailingZeros().toPlainString() + " %, " + r.getCible().label()
                + (actif ? "" : " (désactivée)") + " — s'applique aux états recalculés ensuite");
        return r;
    }

    // ---------------------------------------------------------------- rapports

    /** Net payé (états validés et payés) par mois, campagne et devise ; les brouillons sont exclus. */
    @Transactional(readOnly = true)
    public List<LigneRapport> masseSalariale() {
        List<LigneRapport> out = new ArrayList<>();
        for (EtatPaie e : etats.findAllByOrderByMoisDesc()) {
            if (e.getStatut() != StatutPaie.VALIDE && e.getStatut() != StatutPaie.PAYE) {
                continue;
            }
            Map<String, BigDecimal> parCle = new LinkedHashMap<>();
            for (LignePaie l : lignes.findByEtat_Id(e.getId())) {
                String camp = l.getCampagne() != null ? l.getCampagne().getNom() : "Salaires ONIP et hors campagne";
                parCle.merge(camp + "|" + l.getDevise(), l.getNet(), BigDecimal::add);
            }
            parCle.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(x -> {
                String[] k = x.getKey().split("\\|");
                out.add(new LigneRapport(e.getLibelle(), k[0], k[1], x.getValue(), e.getStatut().label()));
            });
        }
        return out;
    }

    /** Budget de chaque campagne (en CDF) face au net déjà validé pour elle. */
    @Transactional(readOnly = true)
    public List<BudgetCampagne> budgets(List<Campagne> campagnes) {
        Map<UUID, BigDecimal[]> paye = new HashMap<>();
        for (EtatPaie e : etats.findAll()) {
            if (e.getStatut() != StatutPaie.VALIDE && e.getStatut() != StatutPaie.PAYE) {
                continue;
            }
            for (LignePaie l : lignes.findByEtat_Id(e.getId())) {
                if (l.getCampagne() == null) {
                    continue;
                }
                BigDecimal[] t = paye.computeIfAbsent(l.getCampagne().getId(), k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
                int i = "USD".equals(l.getDevise()) ? 1 : 0;
                t[i] = t[i].add(l.getNet());
            }
        }
        return campagnes.stream().map(c -> {
            BigDecimal[] t = paye.getOrDefault(c.getId(), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            Integer pct = c.getBudget() == null || c.getBudget().signum() == 0 ? null
                    : t[0].multiply(CENT).divide(c.getBudget(), 0, RoundingMode.HALF_UP).intValue();
            return new BudgetCampagne(c, c.getBudget(), t[0], t[1], pct);
        }).toList();
    }

    /** Dernier état validé ou payé : ses totaux nets (tuile de l'accueil). */
    @Transactional(readOnly = true)
    public Map<String, Object> dernierePaie() {
        return etats.findAllByOrderByMoisDesc().stream()
                .filter(e -> e.getStatut() == StatutPaie.VALIDE || e.getStatut() == StatutPaie.PAYE)
                .findFirst().map(e -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("etat", e);
                    m.put("totaux", totaux(lignes.findByEtat_Id(e.getId())));
                    return m;
                }).orElse(null);
    }

    public List<JournalPaie> journalGeneral() {
        return journal.findTop300ByOrderByAtDesc();
    }

    // ---------------------------------------------------------------- outils

    void noter(UUID etatId, String par, String action) {
        journal.save(new JournalPaie(etatId, par, action));
    }

    static BigDecimal arrondi(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    /** « (transport 5 000 + prime 10 000 + extra 2 000) », par jour ou par mois ; vide sans décomposition ni extra. */
    public static String detailJour(Contrat c) {
        boolean extra = c.getExtra().signum() > 0;
        String base = com.onip.facm01.contrat.Bareme.decomposition(c.getTransport(), c.getPrime());
        if (base == null && !extra) {
            return "";
        }
        return " (" + (base == null ? montant(c.getMontant()) : base) + (extra ? " + extra " + montant(c.getExtra()) : "") + ")";
    }

    public static String montant(BigDecimal v) {
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.FRANCE);
        nf.setMinimumFractionDigits(v.stripTrailingZeros().scale() > 0 ? 2 : 0);
        nf.setMaximumFractionDigits(2);
        return nf.format(v).replace('\u202f', ' ').replace('\u00a0', ' ');
    }

    static boolean memeMois(LocalDate a, LocalDate b) {
        return a.withDayOfMonth(1).equals(b.withDayOfMonth(1));
    }

    static ModeRemuneration mode(Contrat c) {
        return c.getModeRemuneration();
    }
}
