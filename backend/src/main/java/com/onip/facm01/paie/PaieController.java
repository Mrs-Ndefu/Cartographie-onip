package com.onip.facm01.paie;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.personnel.PersonnelService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

// Paie (SIRH) : préparée et soumise (avec commentaire) par le DGA Tech, validée, rejetée ou marquée payée
// par la DGA Finances et RH seule ; la Direction générale consulte en lecture seule les états validés.
// Les droits sont aussi fixés dans SecurityConfig.
@Controller
public class PaieController {

    private final PaieService service;
    private final AgentRepository agentRepository;

    private final com.onip.facm01.agent.AccountGuard accountGuard;

    public PaieController(PaieService service, AgentRepository agentRepository, com.onip.facm01.agent.AccountGuard accountGuard) {
        this.service = service;
        this.agentRepository = agentRepository;
        this.accountGuard = accountGuard;
    }

    private Agent viewer(Authentication auth, Model model) {
        Agent agent = agentRepository.findByUsername(auth.getName()).orElseThrow();
        AgentRole role = agent.getRole();
        if (!accountGuard.voitPaie(agent)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (model != null) {
            model.addAttribute("currentAgent", AgentDto.from(agent));
            model.addAttribute("peutPreparer", role.canPreparePaie());
            model.addAttribute("peutValider", role.canValidatePaie());
            model.addAttribute("peutRetenues", role.canManageRetenues());
        }
        return agent;
    }

    private void exigerPreparation(Authentication auth) {
        if (!viewer(auth, null).getRole().canPreparePaie()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private EtatPaie etat(UUID id) {
        try {
            return service.get(id);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** La Direction générale ne voit un état qu'une fois validé par la DGA Finances. */
    static boolean visible(Agent agent, EtatPaie e) {
        return agent.getRole() != AgentRole.DIRECTION_GENERALE
                || e.getStatut() == StatutPaie.VALIDE || e.getStatut() == StatutPaie.PAYE;
    }

    private EtatPaie etatVisible(UUID id, Agent agent) {
        EtatPaie e = etat(id);
        if (!visible(agent, e)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return e;
    }

    @GetMapping("/dashboard/paie")
    public String liste(Authentication auth, Model model) {
        Agent agent = viewer(auth, model);
        model.addAttribute("etats", service.etats().stream().filter(e -> visible(agent, e)).toList());
        model.addAttribute("totaux", service.totauxParEtat());
        model.addAttribute("moisPropose", YearMonth.from(PersonnelService.today()).toString());
        model.addAttribute("moisMax", YearMonth.from(PersonnelService.today()).toString());
        return "paie";
    }

    @PostMapping("/dashboard/paie")
    public String creer(@RequestParam(required = false) String mois, Authentication auth, RedirectAttributes ra) {
        exigerPreparation(auth);
        try {
            LocalDate m;
            try {
                m = mois == null || mois.isBlank() ? null : YearMonth.parse(mois.trim()).atDay(1);
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("Mois invalide.");
            }
            EtatPaie e = service.creer(m, auth.getName());
            ra.addFlashAttribute("success", "État de paie de " + e.getLibelle() + " calculé. Vérifiez les lignes, ajustez si besoin, puis soumettez-le à la DGA Finances.");
            return "redirect:/dashboard/paie/" + e.getId();
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/dashboard/paie";
        }
    }

    @GetMapping("/dashboard/paie/{id}")
    public String detail(@PathVariable UUID id, @RequestParam(required = false) String q, Authentication auth, Model model) {
        EtatPaie e = etatVisible(id, viewer(auth, model));
        List<LignePaie> lignes = service.lignes(id);
        String filtre = q == null ? "" : q.trim().toLowerCase();
        List<LignePaie> affichees = filtre.isEmpty() ? lignes : lignes.stream()
                .filter(l -> (l.getDossier().getNomComplet() + " " + l.getDossier().getMatricule() + " " + l.getLibelle()
                        + " " + (l.getCampagne() == null ? "" : l.getCampagne().getNom())).toLowerCase().contains(filtre))
                .toList();
        Map<String, List<PaieService.Total>> parCampagne = new LinkedHashMap<>();
        lignes.stream().collect(Collectors.groupingBy(l -> l.getCampagne() == null ? "Salaires ONIP et hors campagne" : l.getCampagne().getNom(),
                        java.util.TreeMap::new, Collectors.toList()))
                .forEach((k, v) -> parCampagne.put(k, PaieService.totaux(v)));
        model.addAttribute("e", e);
        model.addAttribute("lignes", affichees);
        model.addAttribute("nbLignes", lignes.size());
        model.addAttribute("nbAlertes", lignes.stream().filter(l -> l.getAlerte() != null).count());
        model.addAttribute("q", q == null ? "" : q);
        model.addAttribute("totaux", PaieService.totaux(lignes));
        model.addAttribute("parCampagne", parCampagne);
        List<JournalPaie> journal = service.journal(id);
        model.addAttribute("journal", journal);
        // Noms complets des auteurs (le journal et l'état ne gardent que l'identifiant de connexion).
        Map<String, String> noms = new java.util.HashMap<>();
        java.util.stream.Stream.concat(journal.stream().map(JournalPaie::getPar),
                        java.util.stream.Stream.of(e.getCreatedBy(), e.getSoumisPar(), e.getValidePar(), e.getPayePar()))
                .filter(java.util.Objects::nonNull).distinct()
                .forEach(u -> noms.put(u, agentRepository.findByUsername(u).map(Agent::getFullName).orElse(u)));
        model.addAttribute("noms", noms);
        // Part de chaque campagne dans le net total (barres de la répartition).
        BigDecimal netTotal = PaieService.totaux(lignes).stream().map(PaieService.Total::net).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, Integer> parts = new LinkedHashMap<>();
        parCampagne.forEach((k, v) -> {
            BigDecimal n = v.stream().map(PaieService.Total::net).reduce(BigDecimal.ZERO, BigDecimal::add);
            parts.put(k, netTotal.signum() == 0 ? 0 : n.multiply(BigDecimal.valueOf(100)).divide(netTotal, 0, java.math.RoundingMode.HALF_UP).intValue());
        });
        model.addAttribute("parts", parts);
        model.addAttribute("brouillon", e.getStatut() == StatutPaie.BROUILLON);
        model.addAttribute("onipSansSalaire", service.onipSansSalaire());
        return "paie-detail";
    }

    private String retour(UUID id) {
        return "redirect:/dashboard/paie/" + id;
    }

    @PostMapping("/dashboard/paie/{id}/recalculer")
    public String recalculer(@PathVariable UUID id, Authentication auth, RedirectAttributes ra) {
        exigerPreparation(auth);
        etat(id);
        try {
            service.recalculer(id, auth.getName());
            ra.addFlashAttribute("success", "État recalculé avec les présences, foyers, contrats et congés à jour ; primes et retenues saisies conservées.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return retour(id);
    }

    @PostMapping("/dashboard/paie/{id}/lignes/{ligneId}")
    public String ajuster(@PathVariable UUID id, @PathVariable UUID ligneId, @RequestParam(required = false) String primes,
                          @RequestParam(required = false) String retenues, @RequestParam(required = false) String motif,
                          Authentication auth, RedirectAttributes ra) {
        exigerPreparation(auth);
        etat(id);
        try {
            LignePaie l = service.ajuster(id, ligneId, montant(primes), montant(retenues), motif, auth.getName());
            ra.addFlashAttribute("success", "Ajustement enregistré pour " + l.getDossier().getNomComplet() + " : net " + l.getNetLisible() + ".");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return retour(id) + "#l-" + ligneId;
    }

    private static BigDecimal montant(String v) {
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(v.replaceAll("[\\s\u00a0\u202f]", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Montant invalide : " + v);
        }
    }

    @PostMapping("/dashboard/paie/{id}/soumettre")
    public String soumettre(@PathVariable UUID id, @RequestParam(required = false) String commentaire,
                            Authentication auth, RedirectAttributes ra) {
        exigerPreparation(auth);
        etat(id);
        try {
            service.soumettre(id, commentaire, auth.getName());
            ra.addFlashAttribute("success", "État soumis à la DGA Finances. Il ne peut plus être modifié, sauf s'il est rejeté.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return retour(id);
    }

    @PostMapping("/dashboard/paie/{id}/supprimer")
    public String supprimer(@PathVariable UUID id, Authentication auth, RedirectAttributes ra) {
        exigerPreparation(auth);
        etat(id);
        try {
            service.supprimer(id, auth.getName());
            ra.addFlashAttribute("success", "Brouillon supprimé.");
            return "redirect:/dashboard/paie";
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return retour(id);
        }
    }

    // ---- DGA Finances (SecurityConfig le réserve aussi à ce rôle)

    private void exigerDga(Authentication auth) {
        if (!viewer(auth, null).getRole().canValidatePaie()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    @PostMapping("/dashboard/paie/{id}/valider")
    public String valider(@PathVariable UUID id, @RequestParam(required = false) String commentaire,
                          Authentication auth, RedirectAttributes ra) {
        exigerDga(auth);
        etat(id);
        try {
            service.valider(id, commentaire, auth.getName());
            ra.addFlashAttribute("success", "État validé : le DGA Tech et la Direction générale sont prévenus. Il peut être payé, puis marqué « payé ».");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return retour(id);
    }

    @PostMapping("/dashboard/paie/{id}/rejeter")
    public String rejeter(@PathVariable UUID id, @RequestParam(required = false) String motif, Authentication auth, RedirectAttributes ra) {
        exigerDga(auth);
        etat(id);
        try {
            service.rejeter(id, motif, auth.getName());
            ra.addFlashAttribute("success", "État rejeté : il revient en brouillon chez le DGA Tech, prévenu avec votre motif.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return retour(id);
    }

    @PostMapping("/dashboard/paie/{id}/payer")
    public String payer(@PathVariable UUID id, Authentication auth, RedirectAttributes ra) {
        exigerDga(auth);
        etat(id);
        try {
            service.payer(id, auth.getName());
            ra.addFlashAttribute("success", "État marqué payé.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return retour(id);
    }

    // ---- exports

    @GetMapping("/dashboard/paie/{id}/export.xlsx")
    public ResponseEntity<byte[]> export(@PathVariable UUID id, Authentication auth) {
        EtatPaie e = etatVisible(id, viewer(auth, null));
        byte[] xlsx = PaieExport.xlsx(e, service.lignes(id));
        service.noter(id, auth.getName(), "Export Excel");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("etat-paie-" + YearMonth.from(e.getMois()) + ".xlsx").build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(xlsx);
    }

    @GetMapping("/dashboard/paie/{id}/bulletins")
    public String bulletins(@PathVariable UUID id, @RequestParam(required = false) UUID dossier, Authentication auth, Model model) {
        EtatPaie e = etatVisible(id, viewer(auth, model));
        Map<UUID, List<LignePaie>> parPersonne = new LinkedHashMap<>();
        for (LignePaie l : service.lignes(id)) {
            if (dossier == null || dossier.equals(l.getDossier().getId())) {
                parPersonne.computeIfAbsent(l.getDossier().getId(), k -> new java.util.ArrayList<>()).add(l);
            }
        }
        model.addAttribute("e", e);
        model.addAttribute("bulletins", parPersonne.values().stream().map(ls -> Map.of("lignes", ls, "totaux", PaieService.totaux(ls))).toList());
        return "paie-bulletins";
    }

    // ---- retenues

    @GetMapping("/dashboard/paie/retenues")
    public String retenues(Authentication auth, Model model) {
        viewer(auth, model);
        model.addAttribute("retenues", service.retenues());
        model.addAttribute("cibles", Retenue.Cible.values());
        return "paie-retenues";
    }

    @PostMapping({"/dashboard/paie/retenues", "/dashboard/paie/retenues/{rid}"})
    public String enregistrerRetenue(@PathVariable(required = false) UUID rid, @RequestParam(required = false) String libelle,
                                     @RequestParam(required = false) String taux, @RequestParam(required = false) Retenue.Cible cible,
                                     @RequestParam(defaultValue = "false") boolean actif, Authentication auth, RedirectAttributes ra) {
        if (!viewer(auth, null).getRole().canManageRetenues()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        try {
            BigDecimal t = montant(taux);
            service.enregistrerRetenue(rid, libelle, t, cible, rid == null || actif, auth.getName());
            ra.addFlashAttribute("success", "Retenue enregistrée. Elle s'applique aux brouillons au prochain recalcul.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/paie/retenues";
    }
}
