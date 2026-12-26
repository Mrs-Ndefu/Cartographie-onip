package com.onip.facm01.agent;

import com.onip.facm01.household.HouseholdStatus;

import java.util.List;

public enum AgentRole {
    SUPER_ADMIN,
    ADMIN,
    // Consultation seule de tout le tableau de bord (toutes les zones) : voit les foyers, le
    // repérage, les zones, les comptes, les statistiques et les performances, mais n'enregistre,
    // ne modifie, ne valide et ne supprime rien — sauf son propre profil, le rôle et les zones des
    // superviseurs, chefs d'équipe et agents, et le superviseur d'un chef d'équipe (cf.
    // roleCanBeChangedBy, canAssignAnyZone, canAssignChefsToSupervisors). Le blocage est fait par SecurityConfig ; les can*() ci-dessous ne font que masquer les boutons.
    SUPER_SUPERVISEUR,
    SUPERVISEUR,
    // Rôle intermédiaire entre le superviseur et l'agent : le superviseur crée un chef d'équipe
    // et lui affecte des agents (cf. Agent.superviseur, réutilisé pour ce niveau aussi — un
    // agent est affecté à un chef d'équipe, un chef d'équipe à un superviseur). Remplace le lien
    // direct superviseur→agent : un superviseur n'affecte plus d'agents à lui-même, seulement à
    // un chef d'équipe. Rôle purement structurel — pas de pouvoir sur les ménages (valider/
    // rejeter, historique restent réservés au superviseur), juste la gestion de son équipe
    // (créer un compte AGENT, activer/désactiver, réinitialiser son mot de passe — cf.
    // canBeManagedBy).
    CHEF_EQUIPE,
    DIRECTION_GENERALE,
    // Ressources humaines (SIRH) : tient les dossiers du personnel (création, import Excel, pièces
    // jointes, liaison aux comptes). Pas d'accès aux foyers ni à la gestion des comptes ; consulte
    // les campagnes et les présences. Compte web uniquement, créé par l'ADMIN ou le SUPER_ADMIN.
    GESTIONNAIRE_RH,
    // Direction financière : valide (ou rejette) les états de paie préparés par les RH, les marque
    // payés et fixe les retenues ; consulte le personnel, les contrats et les rapports. N'en
    // prépare jamais (séparation des tâches). Compte web, créé par l'ADMIN ou le SUPER_ADMIN.
    DGA_FINANCES,
    AGENT;

    // Libellé affiché dans le tableau de bord.
    public String label() {
        return switch (this) {
            case SUPER_ADMIN -> "Super admin";
            case ADMIN -> "Admin";
            case SUPER_SUPERVISEUR -> "Super-superviseur";
            case SUPERVISEUR -> "Superviseur";
            case CHEF_EQUIPE -> "Chef d'équipe";
            case DIRECTION_GENERALE -> "Direction générale";
            case GESTIONNAIRE_RH -> "Gestionnaire RH";
            case DGA_FINANCES -> "DGA Finances";
            case AGENT -> "Agent";
        };
    }

    // Comptes affectés à une zone de terrain : l'agent (zone où il enregistre), le superviseur
    // (zone qu'il encadre) et le chef d'équipe (zone de l'équipe qu'il dirige) — le superviseur
    // affecte ses agents à un chef d'équipe en fonction de cette zone (cf. agents.html).
    public boolean canHaveZone() {
        return this == AGENT || this == SUPERVISEUR || this == CHEF_EQUIPE;
    }

    // Réservé à la gestion des comptes ADMIN/SUPER_ADMIN eux-mêmes (AgentAdminController) : un
    // ADMIN garde tous ses droits sur les comptes SUPERVISEUR/DIRECTION_GENERALE/AGENT, mais seul
    // un SUPER_ADMIN peut créer, changer le rôle de, désactiver ou réinitialiser le mot de passe
    // d'un compte admin-tier. Sert aussi, côté API REST, à laisser un compte voir tous les ménages
    // plutôt que seulement les siens (HouseholdService).
    public boolean isAdminTier() {
        return this == ADMIN || this == SUPER_ADMIN;
    }

    // API REST : voit toutes les fiches, pas seulement les siennes.
    public boolean canSeeAllRecords() {
        return isAdminTier() || isReadOnly();
    }

    // Compte de consultation : aucune écriture (registre des agents compris), et jamais de mot de passe généré affiché.
    public boolean isReadOnly() {
        return this == SUPER_SUPERVISEUR;
    }

    // Tableau de bord des ménages (liste, carte, détail, ménages retirés). Le SUPER_ADMIN a tous
    // les droits de l'ADMIN ; la DIRECTION_GENERALE n'a accès qu'à la
    // page de statistiques ; le CHEF_EQUIPE n'y a pas accès du tout (rôle structurel, cf. plus
    // haut) — sa seule page est "Gérer les agents" (cf. AgentRole.homePath, SecurityConfig).
    public boolean canViewHouseholds() {
        return this == SUPER_ADMIN || this == ADMIN || this == SUPER_SUPERVISEUR || this == SUPERVISEUR;
    }

    // Modifier les champs d'un ménage (formulaire d'édition) : l'ADMIN et le SUPER_ADMIN sur tous
    // les ménages, le SUPERVISEUR seulement sur les ménages incomplets de son équipe (l'équipe est
    // vérifiée par TeamScope).
    public boolean canEditHousehold(HouseholdStatus status) {
        return this == ADMIN || this == SUPER_ADMIN
                || (this == SUPERVISEUR && status != HouseholdStatus.COMPLET);
    }

    // Valider ou rejeter un ménage incomplet (pas en modifier les champs) : l'ADMIN peut agir sur
    // n'importe quel ménage, le SUPERVISEUR seulement sur les siens qui ne sont pas encore
    // complets — cf. household-detail.html (page détail, seul endroit où ces actions existent).
    // Le CHEF_EQUIPE n'a volontairement pas ce pouvoir (rôle structurel uniquement).
    public boolean canReviewHousehold(HouseholdStatus status) {
        return isAdminTier() || (this == SUPERVISEUR && status != HouseholdStatus.COMPLET);
    }

    public boolean canRemoveHouseholds() {
        return isAdminTier();
    }

    // Fiches de repérage de site : valider/rejeter et retirer/restaurer sont ouverts à l'ADMIN
    // et au SUPERVISEUR ; modifier les champs de la fiche est ouvert à l'ADMIN, et au
    // SUPERVISEUR pour les fiches incomplètes de son équipe seulement (cf. TeamScope).
    public boolean canManageSites() {
        return isAdminTier() || this == SUPERVISEUR;
    }

    public boolean canEditSites() {
        return isAdminTier() || this == SUPERVISEUR;
    }

    // Restaurer un ménage retiré : l'ADMIN, et aussi le SUPERVISEUR.
    public boolean canRestoreHouseholds() {
        return isAdminTier() || this == SUPERVISEUR;
    }

    // Affecter un compte à son encadrant (agent→chef d'équipe, chef d'équipe→superviseur) depuis
    // le tableau "Comptes" (menu déroulant "Encadrant", cf. agents.html) : réservé aux comptes
    // admin-tier. Un SUPERVISEUR/CHEF_EQUIPE qui crée un compte se l'affecte automatiquement
    // (cf. AgentAdminController#create), mais ne peut pas réaffecter un compte existant ici.
    public boolean canAssignSupervisors() {
        return isAdminTier();
    }

    // Choisir le superviseur responsable d'un chef d'équipe : ADMIN et SUPER_ADMIN (le
    // SUPER_SUPERVISEUR consulte le registre en lecture seule).
    public boolean canAssignChefsToSupervisors() {
        return isAdminTier();
    }

    // Les zones d'affectation sont définies à l'avance par l'ADMIN ou le SUPER_ADMIN ; le
    // SUPERVISEUR peut seulement les consulter (et y affecte les agents).
    public boolean canManageZones() {
        return isAdminTier();
    }

    // Historique des enregistrements de ses agents, dans ou hors de leur zone : SUPERVISEUR seul.
    public boolean canViewSupervisorHistory() {
        return this == SUPERVISEUR;
    }

    // Page cachée des performances (superviseurs, chefs d'équipe, agents) : ADMIN, SUPER_ADMIN et
    // DIRECTION_GENERALE, par la ligne « Voir les performances » de leur profil.
    public boolean canViewPerformances() {
        return isAdminTier() || this == DIRECTION_GENERALE || this == DGA_FINANCES || this == SUPER_SUPERVISEUR;
    }

    // Registre des agents (RH) : pas le super-superviseur, qui n'a aucune donnée RH.
    public boolean canAccessAgents() {
        return this == SUPER_ADMIN || this == ADMIN || this == SUPERVISEUR;
    }

    // Page d'accueil après connexion au tableau de bord web (cf. SecurityConfig#dashboardFilterChain,
    // qui applique la même logique dans son successHandler — ce booléen y sert de référence).
    // Dossiers du personnel, contrats et affectations (SIRH) : consultation par la DGA Finances
    // (lecture seule) et gestion par les ressources humaines et les administrateurs. Cf.
    // PersonnelService, SecurityConfig.
    public boolean canViewPersonnel() {
        // Le super-superviseur suit les opérations seulement (foyers, campagnes, présences,
        // statistiques), en lecture seule : pas de données RH ni de paie. La Direction générale
        // ne voit pas la partie ressources humaines (dossiers, contrats, affectations).
        return canManagePersonnel() || this == DGA_FINANCES;
    }

    // Temps de travail (présences) et budget des campagnes : pas le super-superviseur, qui suit les
    // opérations sans données de temps de travail ni données financières (cf. SecurityConfig).
    public boolean canViewPresences() {
        return this != SUPER_SUPERVISEUR;
    }

    public boolean canViewBudget() {
        return this != SUPER_SUPERVISEUR;
    }

    // Congés et permissions : en plus des profils ci-dessus, la Direction générale (lecture).
    public boolean canViewConges() {
        return canViewPersonnel() || this == DIRECTION_GENERALE;
    }

    // Paie : consultation (sans le super-superviseur : montants individuels), préparation par les RH
    // et les administrateurs, validation par la DGA Finances seule (cf. PaieService, SecurityConfig).
    public boolean canViewPaie() {
        return canPreparePaie() || this == DGA_FINANCES || this == DIRECTION_GENERALE;
    }

    public boolean canPreparePaie() {
        return isAdminTier() || this == GESTIONNAIRE_RH;
    }

    public boolean canValidatePaie() {
        return this == DGA_FINANCES;
    }

    // Taux des retenues appliquées par la paie.
    public boolean canManageRetenues() {
        return isAdminTier() || this == DGA_FINANCES;
    }

    // Rapports (masse salariale) et journal d'audit.
    public boolean canViewRapports() {
        return canViewPaie();
    }

    // Rôles des comptes que le Gestionnaire RH peut créer à partir de la liste du personnel
    // (comptes de terrain) ; les autres rôles restent réservés à l'ADMIN et au SUPER_ADMIN.
    public static final java.util.Set<AgentRole> ROLES_TERRAIN = java.util.EnumSet.of(SUPERVISEUR, CHEF_EQUIPE, AGENT);

    /** Rôles qu'un compte de ce rôle peut mettre dans la liste du personnel et créer en masse ; vide si aucun. */
    public java.util.Set<AgentRole> rolesCreablesDepuisLaListe() {
        if (isAdminTier()) {
            return java.util.EnumSet.allOf(AgentRole.class);
        }
        return this == GESTIONNAIRE_RH ? ROLES_TERRAIN : java.util.EnumSet.noneOf(AgentRole.class);
    }

    public boolean canManagePersonnel() {
        return isAdminTier() || this == GESTIONNAIRE_RH;
    }

    public String homePath() {
        return "/dashboard/accueil";
    }

    // Rôles que cet acteur peut assigner (à la création d'un agent, ou en changeant son rôle) —
    // alimente le menu déroulant "Rôle" côté agents.html. Un SUPERVISEUR crée désormais des
    // CHEF_EQUIPE (plus directement des AGENT) ; un CHEF_EQUIPE crée des AGENT.
    public List<AgentRole> assignableRoles() {
        return switch (this) {
            case SUPER_ADMIN -> List.of(SUPER_ADMIN, ADMIN, SUPER_SUPERVISEUR, SUPERVISEUR, CHEF_EQUIPE, DIRECTION_GENERALE, GESTIONNAIRE_RH, DGA_FINANCES, AGENT);
            case ADMIN -> List.of(SUPER_SUPERVISEUR, SUPERVISEUR, CHEF_EQUIPE, DIRECTION_GENERALE, GESTIONNAIRE_RH, DGA_FINANCES, AGENT);
            case SUPERVISEUR -> List.of(CHEF_EQUIPE);
            case CHEF_EQUIPE -> List.of(AGENT);
            case SUPER_SUPERVISEUR, DIRECTION_GENERALE, GESTIONNAIRE_RH, DGA_FINANCES, AGENT -> List.of();
        };
    }

    // Affecter n'importe quelle zone à un superviseur, chef d'équipe ou agent : ADMIN et SUPER_ADMIN
    // (le SUPER_SUPERVISEUR consulte le registre en lecture seule).
    public boolean canAssignAnyZone() {
        return isAdminTier();
    }

    // Rôles proposés par « Changer le rôle » (la création de compte reste sur assignableRoles) ; le
    // SUPER_SUPERVISEUR, en lecture seule, n'en change aucun.
    public List<AgentRole> changeableRoles() {
        return assignableRoles();
    }

    // Changer le rôle d'un compte (this = rôle actuel, ou nouveau rôle demandé).
    public boolean roleCanBeChangedBy(AgentRole actorRole) {
        return actorRole != SUPER_SUPERVISEUR && canBeManagedBy(actorRole);
    }

    // Un compte de ce rôle (this = la cible) peut-il être géré (activer/désactiver, changer de
    // rôle, réinitialiser le mot de passe, affecter à une zone) par un acteur du rôle donné ?
    // Seul un SUPER_ADMIN gère les comptes admin-tier ; un ADMIN gère tous les autres ; un
    // SUPERVISEUR gère uniquement ses CHEF_EQUIPE, un CHEF_EQUIPE uniquement ses AGENT (cf.
    // AgentAdminController#requireCanManage, qui vérifie en plus l'affectation réelle).
    public boolean canBeManagedBy(AgentRole actorRole) {
        if (actorRole == SUPER_ADMIN) {
            return true;
        }
        if (this.isAdminTier()) {
            return false;
        }
        if (actorRole == ADMIN) {
            return true;
        }
        if (actorRole == SUPERVISEUR) {
            return this == CHEF_EQUIPE;
        }
        return actorRole == CHEF_EQUIPE && this == AGENT;
    }
}
