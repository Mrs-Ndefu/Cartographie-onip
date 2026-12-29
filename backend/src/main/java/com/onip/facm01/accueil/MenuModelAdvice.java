package com.onip.facm01.accueil;

import com.onip.facm01.agent.AccountGuard;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Menu latéral commun à toutes les pages du tableau de bord (fragments/sidebar.html) : rôle du
 * compte connecté (« menuRole », pour n'afficher que les entrées qu'il peut ouvrir) et adresse de
 * la page (« menuPath », pour surligner l'entrée en cours).
 */
@ControllerAdvice(annotations = Controller.class)
public class MenuModelAdvice {

    private final AgentRepository agentRepository;
    private final AccountGuard accountGuard;
    private final com.onip.facm01.acces.AccesChiffresService accesChiffres;

    public MenuModelAdvice(AgentRepository agentRepository, AccountGuard accountGuard,
                           com.onip.facm01.acces.AccesChiffresService accesChiffres) {
        this.agentRepository = agentRepository;
        this.accountGuard = accountGuard;
        this.accesChiffres = accesChiffres;
    }

    /**
     * Demande d'accès aux montants (fragments/acces-chiffres.html) : pour un compte à qui les montants
     * sont cachés, sa dernière demande ; pour le DGA Tech et la DGA Finances et RH, le nombre de
     * demandes en attente (menu).
     */
    @ModelAttribute("accesChiffres")
    public java.util.Map<String, Object> accesChiffres(Authentication authentication) {
        java.util.Map<String, Object> m = new java.util.HashMap<>();
        if (authentication == null || !authentication.isAuthenticated()) {
            return m;
        }
        agentRepository.findByUsername(authentication.getName()).ifPresent(a -> {
            boolean peut = accesChiffres.peutDemander(a);
            boolean decideur = com.onip.facm01.acces.AccesChiffresService.decideur(a);
            m.put("peutDemander", peut);
            m.put("decideur", decideur);
            if (peut) {
                accesChiffres.derniere(a.getId()).ifPresent(d -> m.put("derniere", d));
            }
            if (decideur) {
                m.put("enAttente", accesChiffres.enAttente());
            }
        });
        return m;
    }

    /**
     * Administrateur ou super admin (hors principal) en lecture seule : les formulaires de saisie et
     * les liens de modification sont masqués (fragments/sidebar.html), sauf sur le registre des
     * agents (comptes), le profil et les notifications. Le serveur refuse de toute façon
     * (LectureSeuleFilter).
     */
    @ModelAttribute("lectureSeule")
    public boolean lectureSeule(Authentication authentication, HttpServletRequest request) {
        String p = request.getRequestURI();
        if (p.startsWith("/dashboard/agents") || p.startsWith("/dashboard/zones") || p.startsWith("/dashboard/personnel")
                || p.startsWith("/dashboard/contrats") || p.startsWith("/dashboard/affectations") || p.startsWith("/dashboard/acces-chiffres")
                || p.startsWith("/dashboard/profile")
                || p.startsWith("/dashboard/notifications")) {
            return false;
        }
        return accountGuard.lectureSeule(authentication);
    }

    /** Menu et pages : paie, rapports et budget des campagnes (cf. AccountGuard#adminSansChiffres). */
    @ModelAttribute("menuChiffres")
    public boolean menuChiffres(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        return agentRepository.findByUsername(authentication.getName()).map(a -> !accountGuard.adminSansChiffres(a)).orElse(false);
    }

    @ModelAttribute("menuRole")
    public AgentRole menuRole(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        return agentRepository.findByUsername(authentication.getName()).map(a -> a.getRole()).orElse(null);
    }

    @ModelAttribute("menuPath")
    public String menuPath(HttpServletRequest request) {
        return request.getRequestURI();
    }
}
