package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Seul le super admin principal (PRINCIPAL_SUPER_ADMIN) gère les comptes super admin, sur le
// tableau de bord comme par l'API.
@SpringBootTest(properties = "app.principal-super-admin=Principal@Test.local")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PrincipalSuperAdminTest {

    private static final String PRINCIPAL = "principal@test.local";
    private static final String OTHER = "autre.sa@test.local";

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    com.onip.facm01.agent.AgentService agentService;
    @Autowired
    com.onip.facm01.agent.AccountGuard guard;

    private Agent save(String username, AgentRole role) {
        return agentRepository.findByUsername(username)
                .orElseGet(() -> agentRepository.save(new Agent(UUID.randomUUID(), username, "x", "Compte " + username, role)));
    }

    private Agent fresh(AgentRole role) {
        return agentRepository.save(new Agent(UUID.randomUUID(), UUID.randomUUID() + "@test.local", "x", "Cible", role));
    }

    private AgentRole roleOf(Agent a) {
        return agentRepository.findById(a.getId()).orElseThrow().getRole();
    }

    private void changeRole(String actor, Agent target, AgentRole role) throws Exception {
        mvc.perform(post("/dashboard/agents/" + target.getId() + "/role").param("role", role.name())
                .with(user(actor).roles("SUPER_ADMIN")).with(csrf())).andExpect(status().is3xxRedirection());
    }

    @Test
    void onlyPrincipalCreatesAccountsOutsideStaffFile() throws Exception {
        save(PRINCIPAL, AgentRole.SUPER_ADMIN);
        save(OTHER, AgentRole.SUPER_ADMIN);
        String refused = "hors.autre." + UUID.randomUUID() + "@test.local";
        String accepted = "hors.principal." + UUID.randomUUID() + "@test.local";
        mvc.perform(post("/dashboard/agents").param("fullName", "Hors Fichier A").param("username", refused)
                .param("role", "AGENT").param("horsFichier", "true")
                .with(user(OTHER).roles("SUPER_ADMIN")).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(agentRepository.findByUsername(refused)).isEmpty();
        mvc.perform(post("/dashboard/agents").param("fullName", "Hors Fichier B").param("username", accepted)
                .param("role", "AGENT").param("horsFichier", "true")
                .with(user(PRINCIPAL).roles("SUPER_ADMIN")).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(agentRepository.findByUsername(accepted)).isPresent();
    }

    @Test
    void unPrincipalDesigneUnAutrePrincipal() throws Exception {
        save(PRINCIPAL, AgentRole.SUPER_ADMIN);
        Agent autre = fresh(AgentRole.SUPER_ADMIN);
        Agent simple = fresh(AgentRole.SUPER_ADMIN);
        Agent admin = fresh(AgentRole.ADMIN);
        String url = "/dashboard/agents/" + autre.getId() + "/principal";
        try {
            // Un super admin qui n'est pas principal ne désigne personne.
            mvc.perform(post(url).param("principal", "true").with(user(simple.getUsername()).roles("SUPER_ADMIN")).with(csrf()))
                    .andExpect(status().isForbidden());
            assertThat(agentRepository.findById(autre.getId()).orElseThrow().isSuperAdminPrincipal()).isFalse();
            // Le principal désigne un autre super admin, qui gère alors les comptes super admin.
            mvc.perform(post(url).param("principal", "true").with(user(PRINCIPAL).roles("SUPER_ADMIN")).with(csrf()))
                    .andExpect(status().is3xxRedirection());
            assertThat(agentRepository.findById(autre.getId()).orElseThrow().isSuperAdminPrincipal()).isTrue();
            Agent cible = fresh(AgentRole.SUPER_ADMIN);
            changeRole(autre.getUsername(), cible, AgentRole.ADMIN);
            assertThat(roleOf(cible)).isEqualTo(AgentRole.ADMIN);
            // Il est caché aux autres comptes, comme le principal.
            var p = org.springframework.data.domain.PageRequest.of(0, 10);
            assertThat(agentService.listAgents(autre.getUsername(), guard.hiddenUsernameFor(simple), p).getContent()).isEmpty();
            assertThat(agentService.listAgents(autre.getUsername(), guard.hiddenUsernameFor(agentRepository.findById(autre.getId()).orElseThrow()), p).getContent()).hasSize(1);
            // Un administrateur ne devient pas principal ; on ne se retire pas son propre statut.
            mvc.perform(post("/dashboard/agents/" + admin.getId() + "/principal").param("principal", "true")
                    .with(user(PRINCIPAL).roles("SUPER_ADMIN")).with(csrf())).andExpect(status().is3xxRedirection());
            assertThat(agentRepository.findById(admin.getId()).orElseThrow().isSuperAdminPrincipal()).isFalse();
            mvc.perform(post(url).param("principal", "false").with(user(autre.getUsername()).roles("SUPER_ADMIN")).with(csrf()))
                    .andExpect(status().is3xxRedirection());
            assertThat(agentRepository.findById(autre.getId()).orElseThrow().isSuperAdminPrincipal()).isTrue();
            // Le principal le lui retire : il ne gère plus les super admins.
            mvc.perform(post(url).param("principal", "false").with(user(PRINCIPAL).roles("SUPER_ADMIN")).with(csrf()))
                    .andExpect(status().is3xxRedirection());
            assertThat(agentRepository.findById(autre.getId()).orElseThrow().isSuperAdminPrincipal()).isFalse();
            Agent cible2 = fresh(AgentRole.SUPER_ADMIN);
            changeRole(autre.getUsername(), cible2, AgentRole.ADMIN);
            assertThat(roleOf(cible2)).isEqualTo(AgentRole.SUPER_ADMIN);
        } finally {
            Agent a = agentRepository.findById(autre.getId()).orElseThrow();
            a.setSuperAdminPrincipal(false);
            agentRepository.save(a);
        }
    }

    @Test
    void onlyPrincipalManagesSuperAdmins() throws Exception {
        save(PRINCIPAL, AgentRole.SUPER_ADMIN);
        save(OTHER, AgentRole.SUPER_ADMIN);

        Agent sa = fresh(AgentRole.SUPER_ADMIN);
        changeRole(OTHER, sa, AgentRole.ADMIN);
        assertThat(roleOf(sa)).isEqualTo(AgentRole.SUPER_ADMIN);
        changeRole(PRINCIPAL, sa, AgentRole.ADMIN);
        assertThat(roleOf(sa)).isEqualTo(AgentRole.ADMIN);

        // Promouvoir en super admin : principal seulement.
        Agent admin = fresh(AgentRole.ADMIN);
        changeRole(OTHER, admin, AgentRole.SUPER_ADMIN);
        assertThat(roleOf(admin)).isEqualTo(AgentRole.ADMIN);
        changeRole(PRINCIPAL, admin, AgentRole.SUPER_ADMIN);
        assertThat(roleOf(admin)).isEqualTo(AgentRole.SUPER_ADMIN);

        // Un autre super admin garde la gestion des administrateurs et des autres rôles.
        Agent admin2 = fresh(AgentRole.ADMIN);
        changeRole(OTHER, admin2, AgentRole.SUPERVISEUR);
        assertThat(roleOf(admin2)).isEqualTo(AgentRole.SUPERVISEUR);

        // Désactiver un super admin : refusé à l'autre super admin.
        Agent sa2 = fresh(AgentRole.SUPER_ADMIN);
        mvc.perform(post("/dashboard/agents/" + sa2.getId() + "/active").param("active", "false")
                .with(user(OTHER).roles("SUPER_ADMIN")).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(agentRepository.findById(sa2.getId()).orElseThrow().isActive()).isTrue();

        // Page : pas de bouton « Gérer » sur un super admin pour l'autre super admin, ni de rôle
        // « Super admin » proposé.
        String other = mvc.perform(get("/dashboard/agents").param("search", sa2.getUsername())
                        .with(user(OTHER).roles("SUPER_ADMIN")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(other).doesNotContain("/dashboard/agents/" + sa2.getId() + "/role")
                .doesNotContain("value=\"SUPER_ADMIN\"");
        String principal = mvc.perform(get("/dashboard/agents").param("search", sa2.getUsername())
                        .with(user(PRINCIPAL).roles("SUPER_ADMIN")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(principal).contains("/dashboard/agents/" + sa2.getId() + "/role").contains("value=\"SUPER_ADMIN\"");

        // API : mêmes règles.
        mvc.perform(patch("/api/agents/" + sa2.getId() + "/role").contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"ADMIN\"}").with(user(OTHER).roles("SUPER_ADMIN")).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/agents/" + sa2.getId() + "/role").contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"ADMIN\"}").with(user("admin.api@test.local").roles("ADMIN")).with(csrf()))
                .andExpect(status().is4xxClientError());
        assertThat(roleOf(sa2)).isEqualTo(AgentRole.SUPER_ADMIN);
    }

    @Test
    void principalAccountIsInvisibleToOtherProfiles() throws Exception {
        save(PRINCIPAL, AgentRole.SUPER_ADMIN);
        save(OTHER, AgentRole.SUPER_ADMIN);
        String admin = save("admin.voit@test.local", AgentRole.ADMIN).getUsername();
        for (String[] v : new String[][]{{OTHER, "SUPER_ADMIN"}, {admin, "ADMIN"}}) {
            String page = mvc.perform(get("/dashboard/agents").param("search", "principal").with(user(v[0]).roles(v[1])))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(page).doesNotContain(PRINCIPAL);
            String api = mvc.perform(get("/api/agents").with(user(v[0]).roles(v[1])))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(api).doesNotContain(PRINCIPAL);
        }
        // Le principal, lui, se voit dans le registre.
        String own = mvc.perform(get("/dashboard/agents").param("search", "principal").with(user(PRINCIPAL).roles("SUPER_ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(own).contains(PRINCIPAL);
    }
}
