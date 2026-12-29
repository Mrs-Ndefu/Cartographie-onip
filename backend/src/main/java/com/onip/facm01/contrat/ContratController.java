package com.onip.facm01.contrat;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.personnel.Dossier;
import com.onip.facm01.personnel.DossierRepository;
import com.onip.facm01.personnel.PersonnelService;
import com.onip.facm01.zone.Zone;
import com.onip.facm01.zone.ZoneRepository;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// Contrats et affectations (SIRH) : mêmes droits que les dossiers du personnel — gestion par les
// RH et les administrateurs, consultation par la Direction générale et le super-superviseur.
@Controller
public class ContratController {

    private final ContratService service;
    private final AgentRepository agentRepository;
    private final DossierRepository dossiers;
    private final GrilleService grilles;
    private final ZoneRepository zones;

    private final com.onip.facm01.agent.AccountGuard accountGuard;

    public ContratController(ContratService service, AgentRepository agentRepository, DossierRepository dossiers,
                             GrilleService grilles, ZoneRepository zones, com.onip.facm01.agent.AccountGuard accountGuard) {
        this.accountGuard = accountGuard;
        this.grilles = grilles;
        this.zones = zones;
        this.service = service;
        this.agentRepository = agentRepository;
        this.dossiers = dossiers;
    }

    private Agent viewer(Authentication auth, Model model) {
        Agent agent = agentRepository.findByUsername(auth.getName()).orElseThrow();
        if (!accountGuard.voitContrats(agent)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        model.addAttribute("currentAgent", AgentDto.from(agent));
        model.addAttribute("peutGerer", agent.getRole().canManagePersonnel());
        return agent;
    }

    private Contrat contrat(UUID id) {
        try {
            return service.get(id);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @GetMapping("/dashboard/contrats")
    public String liste(@RequestParam(required = false) StatutContrat statut, @RequestParam(required = false) UUID campagne,
                        @RequestParam(required = false) String q, @RequestParam(defaultValue = "false") boolean fin,
                        Authentication auth, Model model) {
        viewer(auth, model);
        model.addAttribute("contrats", service.lister(statut, campagne, q, fin));
        model.addAttribute("statuts", StatutContrat.values());
        model.addAttribute("campagnes", service.toutesCampagnes());
        model.addAttribute("statut", statut);
        model.addAttribute("campagne", campagne);
        model.addAttribute("q", q == null ? "" : q);
        model.addAttribute("fin", fin);
        model.addAttribute("finProche", service.nombreFinProche());
        model.addAttribute("today", ContratService.today());
        return "contrats";
    }

    private String formulaire(Model model, ContratService.Formulaire f, Contrat contrat, UUID renouvelle) {
        model.addAttribute("f", f);
        model.addAttribute("contrat", contrat);
        model.addAttribute("renouvelle", renouvelle);
        model.addAttribute("dossierChoisi", f.dossierId() == null ? null : dossiers.findById(f.dossierId()).orElse(null));
        model.addAttribute("dossiers", service.dossiersActifs());
        model.addAttribute("campagnes", service.campagnesOuvertes());
        model.addAttribute("types", TypeContrat.values());
        model.addAttribute("modes", ModeRemuneration.values());
        model.addAttribute("devises", ContratService.DEVISES);
        // Grille de rémunération de chaque campagne proposée (remplissage du mode et du montant).
        List<Campagne> proposees = new java.util.ArrayList<>(service.campagnesOuvertes());
        if (contrat != null && contrat.getCampagne() != null && proposees.stream().noneMatch(x -> x.getId().equals(contrat.getCampagne().getId()))) {
            proposees.add(contrat.getCampagne());
        }
        model.addAttribute("grilles", grilles.pourFormulaire(proposees));
        model.addAttribute("profils", GrilleService.PROFILS);
        model.addAttribute("grades", PersonnelService.GRADES_ONIP);
        // Lieu d'affectation : zones définies avec leurs quartiers, limitées à celles de la campagne choisie.
        model.addAttribute("zones", zones.findAll().stream()
                .sorted(java.util.Comparator.comparing((Zone z) -> z.getCode() == null ? "~" : z.getCode()).thenComparing(Zone::getPlace))
                .toList());
        java.util.Map<String, List<String>> zonesCampagne = new java.util.HashMap<>();
        proposees.forEach(cp -> zonesCampagne.put(cp.getId().toString(), cp.getZones().stream().map(z -> z.getId().toString()).toList()));
        model.addAttribute("zonesCampagne", zonesCampagne);
        return "contrat-form";
    }

    @GetMapping("/dashboard/contrats/new")
    public String nouveau(@RequestParam(required = false) UUID dossier, @RequestParam(required = false) UUID campagne,
                          Authentication auth, Model model) {
        viewer(auth, model);
        List<Campagne> ouvertes = service.campagnesOuvertes();
        Campagne proposee = ouvertes.stream().filter(c -> c.getId().equals(campagne)).findFirst()
                .orElse(ouvertes.size() == 1 ? ouvertes.get(0) : null);
        Dossier d = dossier == null ? null : dossiers.findById(dossier).orElse(null);
        ContratService.Formulaire f = d == null
                ? new ContratService.Formulaire(null, TypeContrat.CONTRAT_CAMPAGNE, proposee == null ? null : proposee.getId(), null, null,
                ContratService.today(), proposee != null && proposee.getDateFin() != null ? proposee.getDateFin() : ContratService.today().plusMonths(1).minusDays(1),
                ModeRemuneration.JOURNALIER, null, "CDF", null, null, null)
                : ContratService.Formulaire.pour(d, proposee);
        return formulaire(model, f, null, null);
    }

    @PostMapping("/dashboard/contrats")
    public String creer(@ModelAttribute("f") ContratService.Formulaire f, BindingResult binding, Authentication auth,
                        Model model, RedirectAttributes ra) {
        viewer(auth, model);
        if (binding.hasErrors()) {
            model.addAttribute("error", "Vérifiez les dates.");
            return formulaire(model, f, null, null);
        }
        try {
            ContratService.Creation r = service.creer(f, auth.getName());
            ra.addFlashAttribute("success", "Contrat " + r.contrat().getNumero() + " enregistré."
                    + (r.message() == null ? "" : " " + r.message()));
            return "redirect:/dashboard/contrats/" + r.contrat().getId();
        } catch (IllegalArgumentException e) {
            model.addAttribute("error", e.getMessage());
            return formulaire(model, f, null, null);
        }
    }

    @GetMapping("/dashboard/contrats/{id}")
    public String detail(@PathVariable UUID id, Authentication auth, Model model) {
        viewer(auth, model);
        Contrat c = contrat(id);
        model.addAttribute("c", c);
        model.addAttribute("statutContrat", c.statut(ContratService.today()));
        model.addAttribute("today", ContratService.today());
        model.addAttribute("autres", service.deDossier(c.getDossier().getId()).stream().filter(x -> !x.getId().equals(id)).toList());
        model.addAttribute("renouvele", c.getRenouvelleId() == null ? null : service.get(c.getRenouvelleId()));
        model.addAttribute("affectations", service.campagnesDe(c));
        return "contrat-detail";
    }

    @GetMapping("/dashboard/contrats/{id}/imprimer")
    public String imprimer(@PathVariable UUID id, Authentication auth, Model model) {
        viewer(auth, model);
        Contrat c = contrat(id);
        model.addAttribute("c", c);
        model.addAttribute("affectations", service.campagnesDe(c));
        return "contrat-imprimer";
    }

    @GetMapping("/dashboard/contrats/{id}/edit")
    public String edition(@PathVariable UUID id, Authentication auth, Model model) {
        viewer(auth, model);
        Contrat c = contrat(id);
        return formulaire(model, ContratService.Formulaire.de(c), c, null);
    }

    @PostMapping("/dashboard/contrats/{id}/edit")
    public String modifier(@PathVariable UUID id, @ModelAttribute("f") ContratService.Formulaire f, BindingResult binding,
                           Authentication auth, Model model, RedirectAttributes ra) {
        viewer(auth, model);
        Contrat c = contrat(id);
        ContratService.Formulaire fixe = new ContratService.Formulaire(c.getDossier().getId(), f.type(), f.campagneId(), f.fonction(),
                f.lieuAffectation(), f.dateDebut(), f.dateFin(), f.modeRemuneration(), f.montant(), f.devise(), f.conditions(), f.motifDerogation(), f.grade());
        if (binding.hasErrors()) {
            model.addAttribute("error", "Vérifiez les dates.");
            return formulaire(model, fixe, c, null);
        }
        try {
            service.modifier(id, fixe, auth.getName());
            ra.addFlashAttribute("success", "Contrat enregistré.");
            return "redirect:/dashboard/contrats/" + id;
        } catch (IllegalArgumentException e) {
            model.addAttribute("error", e.getMessage());
            return formulaire(model, fixe, c, null);
        }
    }

    @PostMapping("/dashboard/contrats/{id}/resilier")
    public String resilier(@PathVariable UUID id, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                           @RequestParam(required = false) String motif, Authentication auth, RedirectAttributes ra) {
        contrat(id);
        try {
            service.resilier(id, date, motif, auth.getName());
            ra.addFlashAttribute("success", "Contrat résilié.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/contrats/" + id;
    }

    @GetMapping("/dashboard/contrats/{id}/renouveler")
    public String renouvellement(@PathVariable UUID id, Authentication auth, Model model) {
        viewer(auth, model);
        Contrat c = contrat(id);
        return formulaire(model, service.renouvellement(id), null, c.getId());
    }

    @PostMapping("/dashboard/contrats/{id}/renouveler")
    public String renouveler(@PathVariable UUID id, @ModelAttribute("f") ContratService.Formulaire f, BindingResult binding,
                             Authentication auth, Model model, RedirectAttributes ra) {
        viewer(auth, model);
        Contrat ancien = contrat(id);
        ContratService.Formulaire fixe = new ContratService.Formulaire(ancien.getDossier().getId(), f.type(), f.campagneId(), f.fonction(),
                f.lieuAffectation(), f.dateDebut(), f.dateFin(), f.modeRemuneration(), f.montant(), f.devise(), f.conditions(), f.motifDerogation(), f.grade());
        if (binding.hasErrors()) {
            model.addAttribute("error", "Vérifiez les dates.");
            return formulaire(model, fixe, null, id);
        }
        try {
            ContratService.Creation r = service.renouveler(id, fixe, auth.getName());
            ra.addFlashAttribute("success", "Contrat " + r.contrat().getNumero() + " enregistré (renouvellement de "
                    + ancien.getNumero() + ")." + (r.message() == null ? "" : " " + r.message()));
            return "redirect:/dashboard/contrats/" + r.contrat().getId();
        } catch (IllegalArgumentException e) {
            model.addAttribute("error", e.getMessage());
            return formulaire(model, fixe, null, id);
        }
    }

    @GetMapping("/dashboard/affectations")
    public String affectations(@RequestParam(required = false) UUID campagne, @RequestParam(defaultValue = "false") boolean anomalies,
                               Authentication auth, Model model) {
        viewer(auth, model);
        List<ContratService.Affectation> toutes = service.affectations(campagne);
        model.addAttribute("synthese", service.synthese(toutes));
        model.addAttribute("lignes", anomalies ? toutes.stream().filter(a -> !a.anomalies().isEmpty()).toList() : toutes);
        model.addAttribute("campagnes", service.toutesCampagnes());
        model.addAttribute("campagne", campagne);
        model.addAttribute("anomalies", anomalies);
        model.addAttribute("today", ContratService.today());
        return "affectations";
    }
}
