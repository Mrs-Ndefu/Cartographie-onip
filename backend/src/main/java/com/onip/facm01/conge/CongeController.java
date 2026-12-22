package com.onip.facm01.conge;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.contrat.ContratService;
import com.onip.facm01.personnel.PersonnelService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.UUID;

// Congés et permissions : saisis et décidés par les RH et les administrateurs ; consultés par la
// Direction générale, la DGA Finances et le super-superviseur. Un congé approuvé et payé compte comme
// présence pour un contrat payé à la journée.
@Controller
public class CongeController {

    private final CongeService service;
    private final ContratService contrats;
    private final AgentRepository agentRepository;

    public CongeController(CongeService service, ContratService contrats, AgentRepository agentRepository) {
        this.service = service;
        this.contrats = contrats;
        this.agentRepository = agentRepository;
    }

    private Agent viewer(Authentication auth, Model model, boolean gerer) {
        Agent agent = agentRepository.findByUsername(auth.getName()).orElseThrow();
        if (!agent.getRole().canViewPersonnel() || (gerer && !agent.getRole().canManagePersonnel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (model != null) {
            model.addAttribute("currentAgent", AgentDto.from(agent));
            model.addAttribute("peutGerer", agent.getRole().canManagePersonnel());
        }
        return agent;
    }

    @GetMapping("/dashboard/conges")
    public String liste(@RequestParam(required = false) StatutConge statut, @RequestParam(defaultValue = "false") boolean enCours,
                        Authentication auth, Model model) {
        viewer(auth, model, false);
        model.addAttribute("conges", service.lister(statut, enCours));
        model.addAttribute("statuts", StatutConge.values());
        model.addAttribute("statut", statut);
        model.addAttribute("enCours", enCours);
        model.addAttribute("enAttente", service.enAttente());
        model.addAttribute("enCongeAujourdhui", service.enCongeAujourdhui());
        return "conges";
    }

    @GetMapping("/dashboard/conges/new")
    public String nouveau(@RequestParam(required = false) UUID dossier, Authentication auth, Model model) {
        viewer(auth, model, true);
        model.addAttribute("dossiers", contrats.dossiersActifs());
        model.addAttribute("types", TypeConge.values());
        model.addAttribute("dossierId", dossier);
        model.addAttribute("type", TypeConge.CONGE_ANNUEL);
        model.addAttribute("debut", PersonnelService.today());
        model.addAttribute("fin", PersonnelService.today());
        model.addAttribute("paye", null);
        model.addAttribute("motif", "");
        return "conge-form";
    }

    @PostMapping("/dashboard/conges")
    public String creer(@RequestParam(required = false) UUID dossierId, @RequestParam(required = false) TypeConge type,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate debut,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fin,
                        @RequestParam(required = false) String paye, @RequestParam(required = false) String motif,
                        @RequestParam(defaultValue = "false") boolean approuver,
                        Authentication auth, Model model, RedirectAttributes ra) {
        viewer(auth, model, true);
        Boolean p = paye == null || paye.isBlank() ? null : Boolean.valueOf(paye);
        try {
            Conge c = service.creer(dossierId, type, debut, fin, p, motif, auth.getName());
            if (approuver) {
                service.decider(c.getId(), true, null, auth.getName());
            }
            ra.addFlashAttribute("success", c.getType().label() + " de " + c.getDossier().getNomComplet()
                    + (approuver ? " enregistré et approuvé." : " enregistré : il attend une décision."));
            return "redirect:/dashboard/personnel/" + c.getDossier().getId() + "#conges";
        } catch (IllegalArgumentException e) {
            model.addAttribute("error", e.getMessage());
            model.addAttribute("dossiers", contrats.dossiersActifs());
            model.addAttribute("types", TypeConge.values());
            model.addAttribute("dossierId", dossierId);
            model.addAttribute("type", type);
            model.addAttribute("debut", debut);
            model.addAttribute("fin", fin);
            model.addAttribute("paye", p);
            model.addAttribute("motif", motif == null ? "" : motif);
            return "conge-form";
        }
    }

    private String retour(String depuis, Conge c) {
        return "dossier".equals(depuis) ? "redirect:/dashboard/personnel/" + c.getDossier().getId() + "#conges" : "redirect:/dashboard/conges";
    }

    @PostMapping("/dashboard/conges/{id}/decider")
    public String decider(@PathVariable UUID id, @RequestParam boolean approuve, @RequestParam(required = false) String motif,
                          @RequestParam(required = false) String depuis, Authentication auth, RedirectAttributes ra) {
        viewer(auth, null, true);
        Conge c;
        try {
            c = service.get(id);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            service.decider(id, approuve, motif, auth.getName());
            ra.addFlashAttribute("success", approuve ? "Congé approuvé." : "Congé refusé.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return retour(depuis, c);
    }

    @PostMapping("/dashboard/conges/{id}/annuler")
    public String annuler(@PathVariable UUID id, @RequestParam(required = false) String depuis, Authentication auth, RedirectAttributes ra) {
        viewer(auth, null, true);
        Conge c;
        try {
            c = service.get(id);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            service.annuler(id, auth.getName());
            ra.addFlashAttribute("success", "Congé annulé.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return retour(depuis, c);
    }
}
