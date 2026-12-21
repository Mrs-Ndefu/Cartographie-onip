package com.onip.facm01.agent;

import org.springframework.beans.factory.annotation.Value;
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

    private final String principalUsername;

    public AccountGuard(@Value("${app.principal-super-admin:}") String principalUsername) {
        this.principalUsername = Identifiers.normalize(principalUsername);
    }

    /** Un super admin principal est-il désigné sur ce serveur ? */
    public boolean hasPrincipal() {
        return !principalUsername.isEmpty();
    }

    public boolean isPrincipal(Agent actor) {
        return actor != null && !principalUsername.isEmpty()
                && actor.getRole() == AgentRole.SUPER_ADMIN
                && principalUsername.equals(Identifiers.normalize(actor.getUsername()));
    }

    /**
     * Créer un compte pour une personne absente du fichier du personnel importé (case « hors du
     * fichier ») : super admin principal seul. Tous les autres, autres super admins compris,
     * restent limités au fichier.
     */
    public boolean canCreateOutsideStaffFile(Agent actor) {
        return isPrincipal(actor);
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
