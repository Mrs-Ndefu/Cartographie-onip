package com.onip.facm01.campagne;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.dto.AgentDto;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// Campagnes d'adressage : liste et tableau de bord de chaque campagne pour tous les rôles du web
// (le superviseur et le chef d'équipe : leurs campagnes) ; création, démarrage, clôture et équipe
// réservés à l'ADMIN et au SUPER_ADMIN (cf. SecurityConfig).
@Controller
@RequestMapping("/dashboard/campagnes")
public class CampagneController {

    private final CampagneService service;
    private final AgentRepository agentRepository;
    private final com.onip.facm01.contrat.ContratService contrats;
    private final com.onip.facm01.contrat.GrilleService grilles;
    private final com.onip.facm01.agent.AccountGuard accountGuard;
    private final com.onip.facm01.paie.RemunerationCampagneService remunerations;

    public CampagneController(CampagneService service, AgentRepository agentRepository,
                              com.onip.facm01.contrat.GrilleService grilles,
                              com.onip.facm01.contrat.ContratService contrats,
                              com.onip.facm01.agent.AccountGuard accountGuard,
                              com.onip.facm01.paie.RemunerationCampagneService remunerations) {
        this.remunerations = remunerations;
        this.service = service;
        this.agentRepository = agentRepository;
        this.contrats = contrats;
        this.grilles = grilles;
        this.accountGuard = accountGuard;
    }

    private Agent viewer(Authentication auth, Model model) {
        Agent agent = agentRepository.findByUsername(auth.getName()).orElseThrow();
        model.addAttribute("currentAgent", AgentDto.from(agent));
        model.addAttribute("peutGerer", peutGerer(agent));
        // Équipe d'une campagne : l'administrateur l'affecte aussi, même en lecture seule ailleurs.
        model.addAttribute("peutAffecter", CampagneService.peutGerer(agent.getRole()));
        return agent;
    }

    /** Gérer les campagnes : DGA Tech (et le super admin principal) ; les administrateurs consultent. */
    private boolean peutGerer(Agent a) {
        return CampagneService.peutGerer(a.getRole()) && !accountGuard.lectureSeule(a);
    }

    @GetMapping
    public String liste(Authentication auth, Model model) {
        Agent viewer = viewer(auth, model);
        model.addAttribute("resumes", service.visibles(viewer).stream().map(service::resume).toList());
        return "campagnes";
    }

    @GetMapping("/new")
    public String nouvelle(Authentication auth, Model model) {
        viewer(auth, model);
        model.addAttribute("campagne", null);
        model.addAttribute("zones", service.zones());
        model.addAttribute("today", LocalDate.now(com.onip.facm01.dashboard.DashboardService.ZONE));
        return "campagne-form";
    }

    @PostMapping
    public String creer(@RequestParam String nom, @RequestParam(required = false) String description,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDebut,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFin,
                        @RequestParam(required = false) BigDecimal budget,
                        @RequestParam(required = false) List<UUID> zones,
                        @RequestParam(required = false) Integer menagesEstimes,
                        @RequestParam(required = false) Integer estimationExterne,
                        @RequestParam(required = false) String sourceEstimation,
                        @RequestParam(required = false) Integer objectifTotal,
                        @RequestParam(required = false) Integer objectifJour,
                        Authentication auth, RedirectAttributes ra) {
        try {
            Campagne c = service.creer(new CampagneService.Formulaire(nom, description, dateDebut, dateFin, budget, zones,
                    menagesEstimes, estimationExterne, sourceEstimation, objectifTotal, objectifJour), auth.getName());
            ra.addFlashAttribute("success", "Campagne créée : " + c.getNom() + ". Ajoutez maintenant son équipe.");
            return "redirect:/dashboard/campagnes/" + c.getId();
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/dashboard/campagnes/new";
        }
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable UUID id, Authentication auth, Model model) {
        Agent viewer = viewer(auth, model);
        Campagne c = service.visible(viewer, id);
        if (c == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        model.addAttribute("t", service.tableau(c));
        model.addAttribute("c", c);
        // Catégorie de chaque membre (ligne de la grille selon laquelle il est payé).
        java.util.Map<UUID, String> categories = new java.util.HashMap<>();
        service.membres(c.getId()).forEach(m -> {
            if (m.getCategorie() != null) {
                categories.put(m.getAgent().getId(), m.getCategorie());
            }
        });
        model.addAttribute("categoriesMembres", categories);
        model.addAttribute("categoriesGrille", service.categories(c.getId()));
        if (CampagneService.peutGerer(viewer.getRole()) && c.isOuverte()) {
            model.addAttribute("candidats", service.candidatsTous(c));
            model.addAttribute("blocsCandidats", service.blocsCandidats(c));
        }
        model.addAttribute("zonesEquipe", service.zonesEquipe(c));
        model.addAttribute("zonesCampagne", service.zonesCampagne(c));
        // Coût des présences à ce jour face au budget prévisionnel : pour qui voit la paie.
        if (accountGuard.voitPaie(viewer)) {
            model.addAttribute("cout", remunerations.etat(c, LocalDate.now(com.onip.facm01.dashboard.DashboardService.ZONE)));
        }
        // Grille de rémunération : visible par les rôles qui consultent la paie (administrateurs compris),
        // modifiable par le DGA Tech, le DGA Finances et RH et le principal tant que la campagne est ouverte.
        if (viewer.getRole().canViewPaie()) {
            model.addAttribute("grille", grilles.lignes(c.getId()));
            model.addAttribute("peutGererGrille", accountGuard.peutSaisirMontants(viewer)
                    && c.getStatut() != CampagneStatut.CLOTUREE);
            model.addAttribute("modes", com.onip.facm01.contrat.ModeRemuneration.values());
            model.addAttribute("profils", com.onip.facm01.contrat.GrilleService.PROFILS);
            model.addAttribute("devises", com.onip.facm01.contrat.ContratService.DEVISES);
        }
        return "campagne-detail";
    }

    @PostMapping({"/{id}/grille", "/{id}/grille/{rid}"})
    public String enregistrerGrille(@PathVariable UUID id, @PathVariable(required = false) UUID rid,
                                    @RequestParam(required = false) String fonction,
                                    @RequestParam(required = false) com.onip.facm01.contrat.ModeRemuneration mode,
                                    @RequestParam(required = false) String montant, @RequestParam(required = false) String devise,
                                    @RequestParam(required = false) String transport, @RequestParam(required = false) String prime,
                                    @RequestParam(required = false) String extra,
                                    Authentication auth, RedirectAttributes ra) {
        exigerGrille(auth);
        try {
            com.onip.facm01.contrat.Bareme b = grilles.enregistrer(id, rid, fonction, mode, nombre(montant, "Montant"),
                    nombre(transport, "Transport"), nombre(prime, "Prime"), nombre(extra, "Extra"), devise, auth.getName());
            ra.addFlashAttribute("success", "Grille : « " + b.getFonction() + " » à " + b.getLisible()
                    + ". Tous les membres de l'équipe classés dans cette catégorie sont payés ainsi (les états de paie déjà validés ne changent pas).");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id + "#grille";
    }

    // ---------------------------------------------------------------- rémunération des agents

    private Campagne pourRemuneration(UUID id, Agent viewer) {
        Campagne c = service.visible(viewer, id);
        if (c == null || !accountGuard.voitPaie(viewer)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return c;
    }

    private static LocalDate jourOuAujourdhui(LocalDate jour) {
        return jour != null ? jour : LocalDate.now(com.onip.facm01.dashboard.DashboardService.ZONE);
    }

    @GetMapping("/{id}/remuneration")
    public String remuneration(@PathVariable UUID id,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate jour,
                               Authentication auth, Model model) {
        Agent viewer = viewer(auth, model);
        Campagne c = pourRemuneration(id, viewer);
        model.addAttribute("c", c);
        model.addAttribute("e", remunerations.etat(c, jourOuAujourdhui(jour)));
        return "campagne-remuneration";
    }

    @GetMapping("/{id}/remuneration/jour.csv")
    public org.springframework.http.ResponseEntity<byte[]> remunerationCsv(@PathVariable UUID id,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate jour,
                               Authentication auth, Model model) {
        Agent viewer = viewer(auth, model);
        Campagne c = pourRemuneration(id, viewer);
        com.onip.facm01.paie.RemunerationCampagneService.Etat e = remunerations.etat(c, jourOuAujourdhui(jour));
        StringBuilder out = new StringBuilder("\uFEFF");
        out.append("Matricule;Nom;Catégorie;Transport;Prime;Extra;Par jour;Devise;Présence du jour;Dû le ")
                .append(e.jour()).append(";Présences cumulées;Cumul dû\n");
        for (var l : e.lignes()) {
            var b = l.bareme();
            out.append(csv(l.matricule())).append(';').append(csv(l.nom())).append(';').append(csv(b.getFonction())).append(';')
                    .append(n(b.getTransport())).append(';').append(n(b.getPrime())).append(';')
                    .append(n(b.getExtra())).append(';').append(n(l.parJour())).append(';').append(b.getDevise()).append(';')
                    .append(csv(l.statutJour())).append(';').append(n(l.duJour())).append(';').append(l.presences()).append(';')
                    .append(n(l.cumul())).append('\n');
        }
        String nom = ("paiement-" + c.getNom() + "-" + e.jour()).toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "") + ".csv";
        return org.springframework.http.ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"" + nom + "\"")
                .contentType(org.springframework.http.MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String n(BigDecimal v) {
        return v == null ? "" : v.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static String csv(String v) {
        if (v == null) {
            return "";
        }
        String t = v.replace("\"", "\"\"");
        // Pas de formule dans le tableur.
        if (!t.isEmpty() && "=+-@".indexOf(t.charAt(0)) >= 0) {
            t = "'" + t;
        }
        return "\"" + t + "\"";
    }

    static BigDecimal nombre(String v, String champ) {
        try {
            return v == null || v.isBlank() ? null : new BigDecimal(v.trim().replace(" ", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(champ + " invalide.");
        }
    }

    @PostMapping("/{id}/grille/{rid}/supprimer")
    public String supprimerGrille(@PathVariable UUID id, @PathVariable UUID rid, Authentication auth, RedirectAttributes ra) {
        exigerGrille(auth);
        try {
            grilles.supprimer(id, rid);
            ra.addFlashAttribute("success", "Catégorie retirée de la grille. Les contrats déjà enregistrés gardent leur montant.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id + "#grille";
    }

    private void exigerGrille(Authentication auth) {
        Agent a = agentRepository.findByUsername(auth.getName()).orElseThrow();
        if (!accountGuard.peutSaisirMontants(a)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    @GetMapping("/{id}/edit")
    public String modifierForm(@PathVariable UUID id, Authentication auth, Model model) {
        viewer(auth, model);
        model.addAttribute("campagne", service.get(id));
        model.addAttribute("zones", service.zones());
        model.addAttribute("today", LocalDate.now(com.onip.facm01.dashboard.DashboardService.ZONE));
        return "campagne-form";
    }

    @PostMapping("/{id}/edit")
    public String modifier(@PathVariable UUID id, @RequestParam String nom, @RequestParam(required = false) String description,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDebut,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFin,
                           @RequestParam(required = false) BigDecimal budget,
                           @RequestParam(required = false) List<UUID> zones,
                           @RequestParam(required = false) Integer menagesEstimes,
                           @RequestParam(required = false) Integer estimationExterne,
                           @RequestParam(required = false) String sourceEstimation,
                           @RequestParam(required = false) Integer objectifTotal,
                           @RequestParam(required = false) Integer objectifJour, RedirectAttributes ra) {
        try {
            service.modifier(id, new CampagneService.Formulaire(nom, description, dateDebut, dateFin, budget, zones,
                    menagesEstimes, estimationExterne, sourceEstimation, objectifTotal, objectifJour));
            ra.addFlashAttribute("success", "Campagne modifiée.");
            return "redirect:/dashboard/campagnes/" + id;
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/dashboard/campagnes/" + id + "/edit";
        }
    }

    @PostMapping("/{id}/demarrer")
    public String demarrer(@PathVariable UUID id, RedirectAttributes ra) {
        try {
            ra.addFlashAttribute("success", "Campagne démarrée : " + service.demarrer(id).getNom() + ".");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id;
    }

    @PostMapping("/{id}/cloturer")
    public String cloturer(@PathVariable UUID id, Authentication auth, RedirectAttributes ra) {
        try {
            ra.addFlashAttribute("success", "Campagne clôturée : " + service.cloturer(id, auth.getName()).getNom()
                    + ". Ses chiffres sont désormais figés.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id;
    }

    @PostMapping("/{id}/membres")
    public String ajouterMembres(@PathVariable UUID id, @RequestParam(required = false) List<UUID> agents,
                                 @RequestParam(defaultValue = "false") boolean equipes,
                                 @RequestParam(required = false) String categorie,
                                 @RequestParam(required = false) UUID zone,
                                 Authentication auth, RedirectAttributes ra) {
        try {
            CampagneService.Ajout r = service.ajouter(id, agents, equipes, categorie, zone, auth.getName());
            ra.addFlashAttribute("success", r.ajoutes() + " personne(s) ajoutée(s) à l'équipe."
                    + (r.superviseursIgnores().isEmpty() ? "" : " Superviseur non ajouté : "
                    + String.join(", ", r.superviseursIgnores()) + ".")
                    + (r.arrivees().isEmpty() ? "" : " Arrivée après la fin de leur campagne actuelle : "
                    + String.join(", ", r.arrivees()) + " (zone changée automatiquement ce jour-là)."));
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id + "#equipe";
    }

    @PostMapping("/{id}/membres/{agentId}/retirer")
    public String retirerMembre(@PathVariable UUID id, @PathVariable UUID agentId, RedirectAttributes ra) {
        try {
            service.retirerMembre(id, agentId);
            ra.addFlashAttribute("success", "Personne retirée de l'équipe.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id + "#equipe";
    }

    // Objectif journalier d'une personne de l'équipe ; vide = objectif par défaut de la campagne
    // (administrateurs, cf. SecurityConfig : POST /dashboard/campagnes/**).
    @PostMapping("/{id}/membres/{agentId}/categorie")
    public String categorieMembre(@PathVariable UUID id, @PathVariable UUID agentId,
                                  @RequestParam(required = false) String categorie, RedirectAttributes ra) {
        try {
            CampagneMembre m = service.fixerCategorie(id, agentId, categorie);
            ra.addFlashAttribute("success", "Catégorie de " + m.getAgent().getFullName() + " : "
                    + (m.getCategorie() == null ? "aucune (pas payé par la campagne)." : m.getCategorie() + "."));
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id + "#equipe";
    }

    @PostMapping("/{id}/membres/{agentId}/objectif")
    public String objectifMembre(@PathVariable UUID id, @PathVariable UUID agentId,
                                 @RequestParam(required = false) Integer objectif, RedirectAttributes ra) {
        try {
            CampagneMembre m = service.fixerObjectif(id, agentId, objectif);
            ra.addFlashAttribute("success", "Objectif de " + m.getAgent().getFullName() + " : "
                    + (objectif == null ? "objectif par défaut de la campagne." : objectif + " foyer(s) par jour."));
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id + "#equipe";
    }

    // Zone d'une personne de l'équipe, parmi les zones de la campagne (administrateurs, cf. SecurityConfig).
    @PostMapping("/{id}/membres/{agentId}/zone")
    public String zoneMembre(@PathVariable UUID id, @PathVariable UUID agentId,
                             @org.springframework.web.bind.annotation.RequestParam(required = false) UUID zoneId, RedirectAttributes ra) {
        try {
            boolean change = service.affecterZone(id, agentId, zoneId);
            ra.addFlashAttribute("success", change ? "Zone enregistrée." : "Cette personne était déjà dans cette zone.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id + "#equipe";
    }

    // Même zone pour toute une équipe (superviseur, chefs d'équipe et agents) ; sans superviseurId :
    // les membres sans superviseur.
    @PostMapping("/{id}/equipes/zone")
    public String zoneEquipe(@PathVariable UUID id,
                             @org.springframework.web.bind.annotation.RequestParam(required = false) UUID superviseurId,
                             @org.springframework.web.bind.annotation.RequestParam(required = false) UUID zoneId, RedirectAttributes ra) {
        try {
            int n = service.affecterZoneEquipe(id, superviseurId, zoneId);
            ra.addFlashAttribute("success", n == 0 ? "Toute l'équipe était déjà dans cette zone." : n + " personne(s) affectée(s) à la zone.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id + "#equipe";
    }
}
