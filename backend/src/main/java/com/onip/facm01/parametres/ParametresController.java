package com.onip.facm01.parametres;

import com.onip.facm01.agent.AccountGuard;
import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentService;
import com.onip.facm01.agent.MobileAppTracker;
import com.onip.facm01.agent.dto.AgentDto;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.Comparator;
import java.util.List;

/**
 * Paramètres, ouverts à tous les profils du tableau de bord : tablettes à mettre à jour (ancienne
 * version de l'application ou ancienne adresse du serveur, cf. MobileAppTracker), parmi les comptes
 * que le profil suit : son équipe pour le superviseur, ses agents pour le chef d'équipe, tous les
 * comptes pour les autres profils (hors comptes cachés, cf. AccountGuard).
 */
@Controller
public class ParametresController {

    public record Tablette(String fullName, String matricule, String roleLabel, MobileAppTracker.Usage usage) {
    }

    private final AgentRepository agentRepository;
    private final AgentService agentService;
    private final AccountGuard accountGuard;
    private final MobileAppTracker mobileAppTracker;
    private final com.onip.facm01.apk.ApkService apks;

    public ParametresController(AgentRepository agentRepository, AgentService agentService, AccountGuard accountGuard,
                                MobileAppTracker mobileAppTracker, com.onip.facm01.apk.ApkService apks) {
        this.apks = apks;
        this.agentRepository = agentRepository;
        this.agentService = agentService;
        this.accountGuard = accountGuard;
        this.mobileAppTracker = mobileAppTracker;
    }

    @GetMapping("/dashboard/parametres")
    public String parametres(Authentication auth, Model model) {
        Agent actor = agentRepository.findByUsername(auth.getName()).orElseThrow();
        model.addAttribute("currentAgent", AgentDto.from(actor));
        PageRequest tous = PageRequest.of(0, 5000);
        List<Agent> suivis = switch (actor.getRole()) {
            case SUPERVISEUR -> agentService.listTeamOf(actor.getId(), "", tous).getContent();
            case CHEF_EQUIPE -> agentService.listAgentsOf(actor.getId(), "", tous).getContent();
            default -> agentService.listAgents("", accountGuard.hiddenUsernameFor(actor), tous).getContent();
        };
        model.addAttribute("tablettes", suivis.stream()
                .map(a -> new Tablette(a.getFullName(), a.getMatricule(), a.getRole().label(), mobileAppTracker.usage(a)))
                .filter(t -> t.usage() != null && t.usage().outdated())
                .sorted(Comparator.comparing((Tablette t) -> t.usage().seenAt()).reversed())
                .toList());
        model.addAttribute("latestApp", mobileAppTracker.latest());
        // Application mobile : import de l'APK par les administrateurs, version publiée pour tous.
        model.addAttribute("peutImporterApk", actor.getRole().isAdminTier());
        model.addAttribute("apkActif", apks.actif().orElse(null));
        if (actor.getRole().isAdminTier()) {
            model.addAttribute("apks", apks.toutes());
        }
        return "parametres";
    }
}
