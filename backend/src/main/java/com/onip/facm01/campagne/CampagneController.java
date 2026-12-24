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

    public CampagneController(CampagneService service, AgentRepository agentRepository,
                              com.onip.facm01.contrat.GrilleService grilles,
                              com.onip.facm01.contrat.ContratService contrats,
                              com.onip.facm01.agent.AccountGuard accountGuard) {
        this.service = service;
        this.agentRepository = agentRepository;
        this.contrats = contrats;
        this.grilles = grilles;
        this.accountGuard = accountGuard;
    }

    private Agent viewer(Authentication auth, Model model) {
        Agent agent = agentRepository.findByUsername(auth.getName()).orElseThrow();
        model.addAttribute("currentAgent", AgentDto.from(agent));
        model.addAttribute("peutGerer", CampagneService.peutGerer(agent.getRole()));
        return agent;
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
                        Authentication auth, RedirectAttributes ra) {
        try {
            Campagne c = service.creer(new CampagneService.Formulaire(nom, description, dateDebut, dateFin, budget, zones), auth.getName());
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
        // Situation contractuelle de chaque membre : seulement pour qui voit les dossiers du personnel.
        model.addAttribute("contrats", accountGuard.voitPersonnel(viewer) ? contrats.situationParCompte(c.getId()) : null);
        if (CampagneService.peutGerer(viewer.getRole()) && c.isOuverte()) {
            model.addAttribute("candidats", service.candidats(c));
        }
        model.addAttribute("zonesEquipe", service.zonesEquipe(c));
        // Grille de rémunération : montants visibles par qui voit la paie, modifiables par le RH et
        // les administrateurs tant que la campagne n'est pas clôturée.
        if (accountGuard.voitPaie(viewer)) {
            model.addAttribute("grille", grilles.lignes(c.getId()));
            model.addAttribute("peutGererGrille", com.onip.facm01.contrat.GrilleService.peutGerer(viewer.getRole())
                    && c.getStatut() != CampagneStatut.CLOTUREE);
            model.addAttribute("modes", com.onip.facm01.contrat.ModeRemuneration.values());
            model.addAttribute("devises", com.onip.facm01.contrat.ContratService.DEVISES);
        }
        return "campagne-detail";
    }

    @PostMapping({"/{id}/grille", "/{id}/grille/{rid}"})
    public String enregistrerGrille(@PathVariable UUID id, @PathVariable(required = false) UUID rid,
                                    @RequestParam(required = false) String fonction,
                                    @RequestParam(required = false) com.onip.facm01.contrat.ModeRemuneration mode,
                                    @RequestParam(required = false) String montant, @RequestParam(required = false) String devise,
                                    Authentication auth, RedirectAttributes ra) {
        exigerGrille(auth);
        try {
            BigDecimal m;
            try {
                m = montant == null || montant.isBlank() ? null : new BigDecimal(montant.trim().replace(" ", "").replace(',', '.'));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Montant invalide.");
            }
            com.onip.facm01.contrat.Bareme b = grilles.enregistrer(id, rid, fonction, mode, m, devise, auth.getName());
            ra.addFlashAttribute("success", "Grille : « " + b.getFonction() + " » à " + b.getLisible()
                    + ". Les nouveaux contrats de cette catégorie prennent ce montant ; les contrats déjà enregistrés gardent le leur.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/campagnes/" + id + "#grille";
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
        if (!com.onip.facm01.contrat.GrilleService.peutGerer(a.getRole())) {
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
                           @RequestParam(required = false) List<UUID> zones, RedirectAttributes ra) {
        try {
            service.modifier(id, new CampagneService.Formulaire(nom, description, dateDebut, dateFin, budget, zones));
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
                                 Authentication auth, RedirectAttributes ra) {
        try {
            CampagneService.Ajout r = service.ajouter(id, agents, equipes, auth.getName());
            ra.addFlashAttribute("success", r.ajoutes() + " personne(s) ajoutée(s) à l'équipe."
                    + (r.superviseursIgnores().isEmpty() ? "" : " Superviseur non ajouté, déjà dans une autre campagne : "
                    + String.join(", ", r.superviseursIgnores()) + "."));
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
