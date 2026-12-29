package com.onip.facm01.agent;

import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdStatus;
import com.onip.facm01.household.dto.HouseholdDto;
import com.onip.facm01.site.SiteRepository;
import com.onip.facm01.site.dto.SiteDto;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

// Équipe d'un SUPERVISEUR : lui-même, ses chefs d'équipe et leurs agents. Il n'est averti que des
// fiches incomplètes de cette équipe, et ne peut corriger que celles-là. Les autres rôles ne sont
// pas limités.
@Service
@Transactional(readOnly = true)
public class TeamScope {

    private final AgentRepository agentRepository;
    private final HouseholdRepository householdRepository;
    private final SiteRepository siteRepository;

    public TeamScope(AgentRepository agentRepository, HouseholdRepository householdRepository,
                     SiteRepository siteRepository) {
        this.agentRepository = agentRepository;
        this.householdRepository = householdRepository;
        this.siteRepository = siteRepository;
    }

    /** Comptes dont il faut montrer les fiches incomplètes ; null = pas de limite. */
    public List<UUID> incompleteScope(String username) {
        Agent actor = agentRepository.findByUsername(username).orElse(null);
        return isLimited(actor) ? agentRepository.findTeamIds(actor.getId()) : null;
    }

    public long countIncompleteHouseholds(List<UUID> scope) {
        return scope == null
                ? householdRepository.countByArchivedFalse()
                        - householdRepository.countByStatusAndArchivedFalse(HouseholdStatus.COMPLET)
                : householdRepository.countByArchivedFalseAndStatusNotAndAgent_IdIn(HouseholdStatus.COMPLET, scope);
    }

    public long countIncompleteSites(List<UUID> scope) {
        return scope == null ? siteRepository.countPendingIncomplete() : siteRepository.countPendingIncompleteOf(scope);
    }

    public boolean canEdit(Agent actor, HouseholdDto household) {
        if (actor == null || !actor.getRole().canEditHousehold(household.status())) {
            return false;
        }
        return !isLimited(actor) || (!household.archived() && inTeam(actor, household.agentId()));
    }

    /**
     * Enregistrer la rotation des photos d'un ménage : administrateurs sur tous les ménages,
     * superviseur sur les ménages non retirés de son équipe (complets ou non).
     */
    public boolean canRotatePhotos(Agent actor, HouseholdDto household) {
        if (actor == null) {
            return false;
        }
        if (actor.getRole().isAdminTier() || actor.getRole() == AgentRole.DGA_TECH) {
            return true;
        }
        return actor.getRole() == AgentRole.SUPERVISEUR && !household.archived() && inTeam(actor, household.agentId());
    }

    public boolean canEdit(Agent actor, SiteDto site) {
        if (actor == null || !actor.getRole().canEditSites()) {
            return false;
        }
        return !isLimited(actor) || (site.enAttenteIncomplete() && inTeam(actor, site.agentId()));
    }

    private boolean inTeam(Agent actor, UUID agentId) {
        return agentId != null && agentRepository.findTeamIds(actor.getId()).contains(agentId);
    }

    private static boolean isLimited(Agent actor) {
        return actor != null && actor.getRole() == AgentRole.SUPERVISEUR;
    }
}
