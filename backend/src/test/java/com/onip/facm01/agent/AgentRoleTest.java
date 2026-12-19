package com.onip.facm01.agent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentRoleTest {

    @Test
    void onlySuperAdminCreatesAccountsOutsideStaffFile() {
        for (AgentRole role : AgentRole.values()) {
            assertTrue(role.canCreateOutsideStaffFile() == (role == AgentRole.SUPER_ADMIN), role.name());
        }
    }

    @Test
    void superAdminHasEveryAdminRight() {
        for (var status : com.onip.facm01.household.HouseholdStatus.values()) {
            assertTrue(AgentRole.SUPER_ADMIN.canEditHousehold(status));
            assertTrue(AgentRole.SUPER_ADMIN.canReviewHousehold(status));
        }
        assertTrue(AgentRole.SUPER_ADMIN.canRemoveHouseholds());
        assertTrue(AgentRole.SUPER_ADMIN.canRestoreHouseholds());
        assertTrue(AgentRole.SUPER_ADMIN.canManageSites());
        assertTrue(AgentRole.SUPER_ADMIN.canEditSites());
        assertTrue(AgentRole.SUPER_ADMIN.canManageZones());
        assertTrue(AgentRole.SUPER_ADMIN.canViewHouseholds());
        assertTrue(AgentRole.SUPER_ADMIN.canAccessAgents());
        assertTrue(AgentRole.SUPER_ADMIN.canViewPerformances());
        assertTrue(AgentRole.SUPER_ADMIN.assignableRoles().containsAll(AgentRole.ADMIN.assignableRoles()));
        for (AgentRole target : AgentRole.values()) {
            if (target.canBeManagedBy(AgentRole.ADMIN)) {
                assertTrue(target.canBeManagedBy(AgentRole.SUPER_ADMIN), target.name());
            }
        }
    }

    @Test
    void superviseurOnlyAssignsChefEquipe() {
        assertTrue(AgentRole.SUPERVISEUR.assignableRoles().contains(AgentRole.CHEF_EQUIPE));
        assertFalse(AgentRole.SUPERVISEUR.assignableRoles().contains(AgentRole.AGENT));
    }

    @Test
    void chefEquipeOnlyAssignsAgent() {
        assertTrue(AgentRole.CHEF_EQUIPE.assignableRoles().contains(AgentRole.AGENT));
        assertFalse(AgentRole.CHEF_EQUIPE.assignableRoles().contains(AgentRole.CHEF_EQUIPE));
    }

    @Test
    void chefEquipeManagesOnlyAgent() {
        assertTrue(AgentRole.AGENT.canBeManagedBy(AgentRole.CHEF_EQUIPE));
        assertFalse(AgentRole.CHEF_EQUIPE.canBeManagedBy(AgentRole.CHEF_EQUIPE));
        assertFalse(AgentRole.SUPERVISEUR.canBeManagedBy(AgentRole.CHEF_EQUIPE));
    }

    @Test
    void superviseurManagesOnlyChefEquipeNotAgentDirectly() {
        assertTrue(AgentRole.CHEF_EQUIPE.canBeManagedBy(AgentRole.SUPERVISEUR));
        assertFalse(AgentRole.AGENT.canBeManagedBy(AgentRole.SUPERVISEUR));
    }

    @Test
    void adminTierStillManagesEveryoneBelow() {
        assertTrue(AgentRole.CHEF_EQUIPE.canBeManagedBy(AgentRole.ADMIN));
        assertTrue(AgentRole.AGENT.canBeManagedBy(AgentRole.ADMIN));
        assertTrue(AgentRole.CHEF_EQUIPE.canBeManagedBy(AgentRole.SUPER_ADMIN));
    }

    @Test
    void chefEquipeHasNoHouseholdReviewPowers() {
        assertFalse(AgentRole.CHEF_EQUIPE.canViewHouseholds());
        assertFalse(AgentRole.CHEF_EQUIPE.canReviewHousehold(com.onip.facm01.household.HouseholdStatus.BROUILLON));
        assertFalse(AgentRole.CHEF_EQUIPE.canViewSupervisorHistory());
    }

    @Test
    void chefEquipeHomePathIsAgentsPage() {
        assertTrue(AgentRole.CHEF_EQUIPE.homePath().equals("/dashboard/agents"));
    }

    @Test
    void superSuperviseurIsReadOnlyAndCreatedByAdmins() {
        AgentRole r = AgentRole.SUPER_SUPERVISEUR;
        assertTrue(r.isReadOnly() && r.canViewHouseholds() && r.canAccessAgents() && r.canViewPerformances());
        assertTrue(r.assignableRoles().isEmpty());
        assertFalse(r.canManageZones() || r.canManageSites() || r.canEditSites() || r.canRemoveHouseholds()
                || r.canRestoreHouseholds() || r.canAssignSupervisors());
        for (AgentRole target : AgentRole.values()) {
            assertFalse(target.canBeManagedBy(r));
        }
        assertTrue(AgentRole.ADMIN.assignableRoles().contains(r));
        assertTrue(r.canBeManagedBy(AgentRole.ADMIN));
        assertFalse(AgentRole.SUPERVISEUR.assignableRoles().contains(r));
    }
}
