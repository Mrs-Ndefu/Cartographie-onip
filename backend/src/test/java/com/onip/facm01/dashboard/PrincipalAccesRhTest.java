package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Parmi les super admins, seul le principal voit la partie RH, la paie, les rapports et
// l'historique des superviseurs ; les autres rôles gardent leurs droits.
@SpringBootTest(properties = "app.principal-super-admin=principal.rh@test.local")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PrincipalAccesRhTest {

    private static final String PRINCIPAL = "principal.rh@test.local";
    private static final String AUTRE = "autre.sa.rh@test.local";
    private static final String[] PAGES = {
            "/dashboard/personnel", "/dashboard/contrats", "/dashboard/affectations", "/dashboard/paie",
            "/dashboard/paie/retenues", "/dashboard/rapports/masse-salariale", "/dashboard/rapports/journal",
            "/dashboard/historique/superviseurs",
    };

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;

    private void save(String username, AgentRole role) {
        agentRepository.findByUsername(username)
                .orElseGet(() -> agentRepository.save(new Agent(UUID.randomUUID(), username, "x", "Compte " + username, role)));
    }

    private String page(String url, String username, String role) throws Exception {
        return mvc.perform(get(url).with(user(username).roles(role)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void autreSuperAdminNaPasLaPartieRhNiLaPaie() throws Exception {
        save(PRINCIPAL, AgentRole.SUPER_ADMIN);
        save(AUTRE, AgentRole.SUPER_ADMIN);
        save("admin.rh@test.local", AgentRole.ADMIN);
        for (String url : PAGES) {
            mvc.perform(get(url).with(user(AUTRE).roles("SUPER_ADMIN"))).andExpect(status().isForbidden());
            mvc.perform(get(url).with(user(PRINCIPAL).roles("SUPER_ADMIN"))).andExpect(status().isOk());
            mvc.perform(get(url).with(user("admin.rh@test.local").roles("ADMIN"))).andExpect(status().isOk());
        }
        // Même en écriture : préparer une paie, créer un dossier.
        mvc.perform(post("/dashboard/paie").param("periode", "2026-12").with(user(AUTRE).roles("SUPER_ADMIN")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/dashboard/personnel").with(user(AUTRE).roles("SUPER_ADMIN")).with(csrf()))
                .andExpect(status().isForbidden());

        // Menu et accueil : rien de tout cela pour l'autre super admin.
        String accueil = page("/dashboard/accueil", AUTRE, "SUPER_ADMIN");
        assertThat(accueil).doesNotContain("href=\"/dashboard/personnel\"").doesNotContain("href=\"/dashboard/paie\"")
                .doesNotContain("href=\"/dashboard/contrats\"").doesNotContain("/dashboard/rapports/")
                .doesNotContain("/dashboard/historique/superviseurs").doesNotContain("Effectif ONIP");
        // Le principal, lui, voit tout.
        String principal = page("/dashboard/accueil", PRINCIPAL, "SUPER_ADMIN");
        assertThat(principal).contains("href=\"/dashboard/personnel\"").contains("href=\"/dashboard/paie\"")
                .contains("/dashboard/rapports/").contains("/dashboard/historique/superviseurs");
        // Les pages ouvertes restent accessibles à l'autre super admin.
        page("/dashboard/agents", AUTRE, "SUPER_ADMIN");
        page("/dashboard/campagnes", AUTRE, "SUPER_ADMIN");
        page("/dashboard/stats", AUTRE, "SUPER_ADMIN");
    }
}
