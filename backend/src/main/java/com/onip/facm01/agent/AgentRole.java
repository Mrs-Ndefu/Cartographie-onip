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
    // Ancien rôle « Gestionnaire RH », fusionné dans DGA_FINANCES (« DGA Finances et RH ») : il
    // garde les mêmes droits que DGA_FINANCES tant que ses comptes ne sont pas passés à ce rôle
    // (deploy/migrations/2026-12-29b-roles-dga.sql) ; il n'est plus proposé à la création.
    GESTIONNAIRE_RH,
    // DGA Finances et RH : tient les dossiers du personnel, les contrats, les congés et la paie
    // (préparation, retenues) ; valide ou rejette, avec un commentaire, la paie d'une campagne
    // soumise par le DGA Tech, puis la transmet à la Direction générale. Compte web, créé par
    // l'ADMIN ou le SUPER_ADMIN.
    DGA_FINANCES,
    // DGA Technique : accès à toutes les campagnes ; fixe les montants de la grille (transport,
    // prime, extra, prime spéciale), coche la prime spéciale sur les présences, et valide les
    // opérations d'une campagne (paiement de la période) avant de les soumettre à la DGA Finances
    // et RH. Compte web, créé par l'ADMIN ou le SUPER_ADMIN.
    DGA_TECH,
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
            case GESTIONNAIRE_RH -> "DGA Finances et RH (ancien RH)";
            case DGA_FINANCES -> "DGA Finances et RH";
            case DGA_TECH -> "DGA Tech";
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
        return isAdminTier() || isReadOnly() || this == DGA_TECH;
    }

    /**
     * Administrateur et super admin : tout voir, ne rien modifier hors gestion des comptes (le super
     * admin principal garde tous ses droits, cf. AccountGuard#lectureSeule et LectureSeuleFilter).
     * Les campagnes, les zones et les foyers passent au DGA Tech.
     */
    public boolean isLectureSeuleHorsComptes() {
        return isAdminTier();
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
        return this == SUPER_ADMIN || this == ADMIN || this == SUPER_SUPERVISEUR || this == SUPERVISEUR || this == DGA_TECH;
    }

    // Modifier les champs d'un ménage (formulaire d'édition) : l'ADMIN et le SUPER_ADMIN sur tous
    // les ménages, le SUPERVISEUR seulement sur les ménages incomplets de son équipe (l'équipe est
    // vérifiée par TeamScope).
    public boolean canEditHousehold(HouseholdStatus status) {
        return this == ADMIN || this == SUPER_ADMIN || this == DGA_TECH
                || (this == SUPERVISEUR && status != HouseholdStatus.COMPLET);
    }

    // Valider ou rejeter un ménage incomplet (pas en modifier les champs) : l'ADMIN peut agir sur
    // n'importe quel ménage, le SUPERVISEUR seulement sur les siens qui ne sont pas encore
    // complets — cf. household-detail.html (page détail, seul endroit où ces actions existent).
    // Le CHEF_EQUIPE n'a volontairement pas ce pouvoir (rôle structurel uniquement).
    public boolean canReviewHousehold(HouseholdStatus status) {
        return isAdminTier() || this == DGA_TECH || (this == SUPERVISEUR && status != HouseholdStatus.COMPLET);
    }

    public boolean canRemoveHouseholds() {
        return isAdminTier() || this == DGA_TECH;
    }

    // Fiches de repérage de site : valider/rejeter et retirer/restaurer sont ouverts à l'ADMIN
    // et au SUPERVISEUR ; modifier les champs de la fiche est ouvert à l'ADMIN, et au
    // SUPERVISEUR pour les fiches incomplètes de son équipe seulement (cf. TeamScope).
    public boolean canManageSites() {
        return isAdminTier() || this == SUPERVISEUR || this == DGA_TECH;
    }

    public boolean canEditSites() {
        return isAdminTier() || this == SUPERVISEUR || this == DGA_TECH;
    }

    // Restaurer un ménage retiré : l'ADMIN, et aussi le SUPERVISEUR.
    public boolean canRestoreHouseholds() {
        return isAdminTier() || this == SUPERVISEUR || this == DGA_TECH;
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
        return isAdminTier() || this == DGA_TECH;
    }

    // Historique des enregistrements de ses agents, dans ou hors de leur zone : SUPERVISEUR seul.
    public boolean canViewSupervisorHistory() {
        return this == SUPERVISEUR;
    }

    // Page cachée des performances (superviseurs, chefs d'équipe, agents) : ADMIN, SUPER_ADMIN et
    // DIRECTION_GENERALE, par la ligne « Voir les performances » de leur profil.
    public boolean canViewPerformances() {
        return isAdminTier() || this == DIRECTION_GENERALE || isDgaFinances() || this == DGA_TECH || this == SUPER_SUPERVISEUR;
    }

    /** DGA Finances et RH (l'ancien rôle Gestionnaire RH compris, en attendant sa migration). */
    public boolean isDgaFinances() {
        return this == DGA_FINANCES || this == GESTIONNAIRE_RH;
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
        // ne voit pas la partie ressources humaines (dossiers, contrats, affectations). Le DGA Tech
        // la consulte en lecture seule (sans canManagePersonnel : ni saisie, ni modification).
        return canManagePersonnel() || this == DGA_TECH;
    }

    // Temps de travail (présences) et budget des campagnes : pas le super-superviseur, qui suit les
    // opérations sans données de temps de travail ni données financières (cf. SecurityConfig).
    public boolean canViewPresences() {
        return this != SUPER_SUPERVISEUR;
    }

    /** Budget prévisionnel et coût par ménage des campagnes : administrateurs, super admins et DG. */
    public boolean canViewBudget() {
        return isAdminTier() || this == DIRECTION_GENERALE;
    }

    // Congés et permissions : en plus des profils ci-dessus, la Direction générale (lecture).
    public boolean canViewConges() {
        return canViewPersonnel() || this == DIRECTION_GENERALE;
    }

    // Paie : préparée par le DGA Tech ou la DGA Finances et RH (et le super admin principal), validée ou rejetée par
    // la DGA Finances et RH seule, consultée en lecture par la Direction générale une fois validée
    // (cf. PaieService, PaieController, SecurityConfig). Pas le super-superviseur : montants individuels.
    public boolean canViewPaie() {
        return canPreparePaie() || canValidatePaie() || this == DIRECTION_GENERALE;
    }

    public boolean canPreparePaie() {
        return isAdminTier() || this == DGA_TECH || isDgaFinances();
    }

    public boolean canValidatePaie() {
        return isDgaFinances();
    }

    // Montants de la grille de rémunération d'une campagne (transport, prime, extra, prime spéciale) :
    // DGA Tech, DGA Finances et RH, administrateurs (le super admin restreint exclu, cf. AccountGuard).
    /**
     * Saisir la prime spéciale d'un jour de présence (agent ou chef d'équipe) : DGA Tech et DGA
     * Finances et RH (plus le super admin principal, cf. AccountGuard.peutPrimeSpeciale).
     */
    public boolean canCocherPrimeSpeciale() {
        return this == DGA_TECH || isDgaFinances();
    }

    /**
     * Montants de la grille (transport, prime, extra) : DGA Tech et DGA Finances et RH (plus le
     * super admin principal, cf. AccountGuard.peutSaisirMontants). Pas l'administrateur.
     */
    public boolean canSetMontants() {
        return isDgaFinances() || this == DGA_TECH;
    }

    // Taux des retenues appliquées par la paie.
    public boolean canManageRetenues() {
        return isAdminTier() || isDgaFinances();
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
        return isDgaFinances() ? ROLES_TERRAIN : java.util.EnumSet.noneOf(AgentRole.class);
    }

    public boolean canManagePersonnel() {
        return isAdminTier() || isDgaFinances();
    }

    public String homePath() {
        return "/dashboard/accueil";
    }

    // Rôles que cet acteur peut assigner (à la création d'un agent, ou en changeant son rôle) —
    // alimente le menu déroulant "Rôle" côté agents.html. Un SUPERVISEUR crée désormais des
    // CHEF_EQUIPE (plus directement des AGENT) ; un CHEF_EQUIPE crée des AGENT.
    public List<AgentRole> assignableRoles() {
        return switch (this) {
            case SUPER_ADMIN -> List.of(SUPER_ADMIN, ADMIN, SUPER_SUPERVISEUR, SUPERVISEUR, CHEF_EQUIPE, DIRECTION_GENERALE, DGA_FINANCES, DGA_TECH, AGENT);
            case ADMIN -> List.of(SUPER_SUPERVISEUR, SUPERVISEUR, CHEF_EQUIPE, DIRECTION_GENERALE, DGA_FINANCES, DGA_TECH, AGENT);
            case SUPERVISEUR -> List.of(CHEF_EQUIPE);
            case CHEF_EQUIPE -> List.of(AGENT);
            case SUPER_SUPERVISEUR, DIRECTION_GENERALE, GESTIONNAIRE_RH, DGA_FINANCES, DGA_TECH, AGENT -> List.of();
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
