package com.onip.facm01.rapport;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.campagne.CampagneRepository;
import com.onip.facm01.paie.JournalPaie;
import com.onip.facm01.paie.PaieService;
import com.onip.facm01.personnel.DossierRepository;
import com.onip.facm01.personnel.JournalDossier;
import com.onip.facm01.personnel.JournalDossierRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Rapports du SIRH (lecture seule) : masse salariale et journal d'audit des dossiers et de la paie.
@Controller
public class RapportController {

    public record Evenement(Instant at, String par, String module, String sujet, String lien, String action) {
    }

    private final PaieService paie;
    private final CampagneRepository campagnes;
    private final JournalDossierRepository journalDossiers;
    private final DossierRepository dossiers;
    private final AgentRepository agentRepository;
    private final com.onip.facm01.agent.AccountGuard accountGuard;

    public RapportController(PaieService paie, CampagneRepository campagnes, JournalDossierRepository journalDossiers,
                             DossierRepository dossiers, AgentRepository agentRepository, com.onip.facm01.agent.AccountGuard accountGuard) {
        this.accountGuard = accountGuard;
        this.paie = paie;
        this.campagnes = campagnes;
        this.journalDossiers = journalDossiers;
        this.dossiers = dossiers;
        this.agentRepository = agentRepository;
    }

    private void viewer(Authentication auth, Model model) {
        Agent agent = agentRepository.findByUsername(auth.getName()).orElseThrow();
        if (!accountGuard.voitRapports(agent)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        model.addAttribute("currentAgent", AgentDto.from(agent));
    }

    @GetMapping("/dashboard/rapports/masse-salariale")
    public String masseSalariale(Authentication auth, Model model) {
        viewer(auth, model);
        List<PaieService.LigneRapport> lignes = paie.masseSalariale();
        model.addAttribute("lignes", lignes);
        model.addAttribute("budgets", paie.budgets(campagnes.findAll().stream()
                .sorted(Comparator.comparing(c -> c.getNom(), String.CASE_INSENSITIVE_ORDER)).toList()));
        return "rapport-masse-salariale";
    }

    @GetMapping("/dashboard/rapports/journal")
    public String journal(@RequestParam(required = false) String module, Authentication auth, Model model) {
        viewer(auth, model);
        Map<UUID, String> noms = new HashMap<>();
        dossiers.findAll().forEach(d -> noms.put(d.getId(), d.getNomComplet() + " (" + d.getMatricule() + ")"));
        Map<UUID, String> etats = new HashMap<>();
        paie.etats().forEach(e -> etats.put(e.getId(), e.getLibelle()));
        List<Evenement> evts = new ArrayList<>();
        if (module == null || module.isBlank() || "personnel".equals(module)) {
            for (JournalDossier j : journalDossiers.findTop300ByOrderByAtDesc()) {
                String nom = noms.get(j.getDossierId());
                evts.add(new Evenement(j.getAt(), j.getPar(), "Ressources humaines", nom == null ? "Dossier supprimé" : nom,
                        nom == null ? null : "/dashboard/personnel/" + j.getDossierId(), j.getAction()));
            }
        }
        if (module == null || module.isBlank() || "paie".equals(module)) {
            for (JournalPaie j : paie.journalGeneral()) {
                String etat = j.getEtatId() == null ? "Paramètres" : etats.getOrDefault(j.getEtatId(), "État supprimé");
                evts.add(new Evenement(j.getAt(), j.getPar(), "Paie", etat,
                        j.getEtatId() != null && etats.containsKey(j.getEtatId()) ? "/dashboard/paie/" + j.getEtatId() : null, j.getAction()));
            }
        }
        evts.sort(Comparator.comparing(Evenement::at).reversed());
        model.addAttribute("evenements", evts.size() > 400 ? evts.subList(0, 400) : evts);
        model.addAttribute("module", module == null ? "" : module);
        return "rapport-journal";
    }
}
