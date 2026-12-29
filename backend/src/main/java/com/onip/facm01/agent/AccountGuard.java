package com.onip.facm01.agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Qui peut gérer quel compte (créer, changer l'e-mail, le rôle, le mot de passe, désactiver,
 * supprimer). Règle de base : {@link AgentRole#canBeManagedBy}. En plus, les comptes SUPER_ADMIN
 * (et l'attribution du rôle SUPER_ADMIN) sont réservés au super admin principal, désigné par la
 * variable PRINCIPAL_SUPER_ADMIN (e-mail de son compte, réglé sur le serveur, jamais dans le
 * dépôt). Sans cette variable, personne ne peut gérer un compte super admin.
 */
@Component
public class AccountGuard {

    /** Valeur de recherche qui ne correspond à aucun compte : cache les principaux désignés. */
    private static final String AUCUN = "#aucun-compte#";

    private final String principalUsername;
    private final AgentRepository agents;
    private final com.onip.facm01.acces.DemandeAccesChiffresRepository accesChiffres;

    public AccountGuard(@Value("${app.principal-super-admin:}") String principalUsername, @Lazy AgentRepository agents,
                        @Lazy com.onip.facm01.acces.DemandeAccesChiffresRepository accesChiffres) {
        this.principalUsername = Identifiers.normalize(principalUsername);
        this.agents = agents;
        this.accesChiffres = accesChiffres;
    }

    /** Accès aux montants accordé à ce compte par le DGA Tech ou la DGA Finances et RH (cf. AccesChiffresService). */
    public boolean accesChiffresAccorde(Agent agent) {
        return agent != null && agent.getId() != null
                && accesChiffres.existsByAgentIdAndStatut(agent.getId(), com.onip.facm01.acces.DemandeAccesChiffres.Statut.APPROUVEE);
    }

    /** Même règle depuis le nom de connexion. */
    public boolean accesChiffresAccorde(String username) {
        return username != null && agents.findByUsername(username).map(this::accesChiffresAccorde).orElse(false);
    }

    /** Un super admin principal est-il désigné sur ce serveur ? */
    public boolean hasPrincipal() {
        return !principalUsername.isEmpty() || agents.existsBySuperAdminPrincipalTrue();
    }

    /**
     * Super admin principal : celui de la variable PRINCIPAL_SUPER_ADMIN, ou un super admin qu'un
     * principal a désigné comme tel.
     */
    public boolean isPrincipal(Agent actor) {
        return actor != null && actor.getRole() == AgentRole.SUPER_ADMIN
                && (isPrincipalFixe(actor) || actor.isSuperAdminPrincipal());
    }

    /** Le principal de la variable PRINCIPAL_SUPER_ADMIN : on ne peut pas lui retirer ce statut. */
    public boolean isPrincipalFixe(Agent actor) {
        return actor != null && !principalUsername.isEmpty()
                && principalUsername.equals(Identifiers.normalize(actor.getUsername()));
    }

    /**
     * Administrateur ou super admin autre que le principal : voit tout mais ne modifie rien, sauf
     * les comptes (création et correction). Cf. LectureSeuleFilter.
     */
    public boolean lectureSeule(Agent agent) {
        return agent != null && agent.getRole().isLectureSeuleHorsComptes() && !isPrincipal(agent);
    }

    /** Même règle depuis le nom de connexion et les rôles de la session. */
    public boolean lectureSeule(org.springframework.security.core.Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) {
            return false;
        }
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())
                || "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        return admin && !isPrincipalUsername(auth.getName());
    }

    /** Ce nom de connexion est-il celui du super admin principal ? (sans lecture en base) */
    public boolean isPrincipalUsername(String username) {
        if (!principalUsername.isEmpty() && principalUsername.equals(Identifiers.normalize(username))) {
            return true;
        }
        return username != null && agents.findByUsername(username).map(this::isPrincipal).orElse(false);
    }

    /**
     * Administrateur et super admin autre que le principal : mêmes droits (partie RH en lecture,
     * comptes, équipes de campagne, APK), mais ni la paie, ni les rapports, ni le budget des
     * campagnes, ni les contrats et affectations. Restent aussi au principal : comptes hors du fichier du personnel, gestion des
     * super admins, montants de la grille, prime spéciale et montants dus des présences.
     */
    public boolean adminSansChiffres(Agent agent) {
        return agent != null && agent.getRole().isAdminTier() && !isPrincipal(agent) && !accesChiffresAccorde(agent);
    }

    public boolean voitPersonnel(Agent agent) {
        return agent != null && agent.getRole().canViewPersonnel();
    }

    /** Paie (états, bulletins, retenues, rémunération des campagnes) : pas l'administrateur ni le super admin non principal. */
    public boolean voitPaie(Agent agent) {
        return agent != null && agent.getRole().canViewPaie() && !adminSansChiffres(agent);
    }

    /** Contrats et affectations : pas l'administrateur ni le super admin non principal. */
    public boolean voitContrats(Agent agent) {
        return voitPersonnel(agent);
    }

    /** Budget prévisionnel et coût des campagnes : pas l'administrateur ni le super admin non principal. */
    public boolean voitBudget(Agent agent) {
        return agent != null && agent.getRole().canViewBudget() && !adminSansChiffres(agent);
    }

    /** Grille de rémunération (transport, prime, extra) : DGA Tech, DGA Finances et RH, super admin principal. */
    public boolean peutSaisirMontants(Agent agent) {
        return agent != null && (agent.getRole().canSetMontants() || isPrincipal(agent)
                || (agent.getRole().isAdminTier() && accesChiffresAccorde(agent)));
    }

    /** Prime spéciale d'un jour de présence : DGA Tech, DGA Finances et RH, super admin principal. */
    public boolean peutPrimeSpeciale(Agent agent) {
        return agent != null && (agent.getRole().canCocherPrimeSpeciale() || isPrincipal(agent)
                || (agent.getRole().isAdminTier() && accesChiffresAccorde(agent)));
    }

    /**
     * Montant dû et cumul dû sur les présences : la direction (DG, DGA Tech, DGA Finances et RH) et le
     * super admin principal ; pas l'administrateur ni le super admin non principal (cf. adminSansChiffres).
     */
    public boolean voitMontantsPresences(Agent agent) {
        if (agent == null) {
            return false;
        }
        AgentRole r = agent.getRole();
        return r == AgentRole.DIRECTION_GENERALE || r == AgentRole.DGA_TECH || r.isDgaFinances() || isPrincipal(agent)
                || (r.isAdminTier() && accesChiffresAccorde(agent));
    }

    public boolean voitRapports(Agent agent) {
        return agent != null && agent.getRole().canViewRapports() && !adminSansChiffres(agent);
    }

    /**
     * Créer un compte pour une personne absente du fichier du personnel importé (case « hors du
     * fichier ») : super admin principal seul (nouvelle recrue, renfort pas encore dans le fichier).
     * Tous les autres, autres super admins et gestionnaire RH compris, restent limités au fichier.
     */
    public boolean canCreateOutsideStaffFile(Agent actor) {
        return isPrincipal(actor);
    }

    /** E-mail (normalisé) du super admin principal, "" s'il n'est pas désigné. */
    public String principalUsername() {
        return principalUsername;
    }

    /**
     * Compte invisible pour ce visiteur : le compte du super admin principal n'apparaît que pour
     * lui-même (listes, recherche, équipes, dossiers, tablettes…). Les autres profils, autres super
     * admins compris, ne le voient pas.
     */
    public boolean hiddenFrom(Agent viewer, Agent target) {
        return isPrincipal(target) && !isPrincipal(viewer);
    }

    /** Valeur à passer aux requêtes de recherche : "" = rien à cacher (le visiteur est le principal). */
    public String hiddenUsernameFor(Agent viewer) {
        return isPrincipal(viewer) ? "" : principalUsername.isEmpty() ? AUCUN : principalUsername;
    }

    /** Créer un compte de ce rôle, donner ce rôle à quelqu'un, ou gérer un compte qui l'a. */
    public boolean canManageRole(Agent actor, AgentRole role) {
        return role.canBeManagedBy(actor.getRole()) && (role != AgentRole.SUPER_ADMIN || isPrincipal(actor));
    }

    public boolean canManage(Agent actor, Agent target) {
        return canManageRole(actor, target.getRole());
    }

    public void requireRole(Agent actor, AgentRole role) {
        if (!canManageRole(actor, role)) {
            throw new IllegalArgumentException(role == AgentRole.SUPER_ADMIN && role.canBeManagedBy(actor.getRole())
                    ? "Seul le super admin principal peut gérer les comptes super admin."
                    : "Vous n'avez pas les droits pour gérer ce rôle.");
        }
    }

    public void require(Agent actor, Agent target) {
        requireRole(actor, target.getRole());
    }
}
