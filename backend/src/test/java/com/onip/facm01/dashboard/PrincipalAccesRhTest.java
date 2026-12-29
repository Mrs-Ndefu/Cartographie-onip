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
    // Partie RH : l'autre super admin a les mêmes droits que l'administrateur.
    private static final String[] PAGES_RH = {
            "/dashboard/personnel", "/dashboard/historique/superviseurs", "/dashboard/contrats", "/dashboard/affectations",
            "/dashboard/personnel/new", "/dashboard/personnel/import", "/dashboard/contrats/new",
    };
    // Paie et rapports : ni l'administrateur ni l'autre super admin ; le principal oui.
    private static final String[] PAGES_CHIFFRES = {
            "/dashboard/paie", "/dashboard/paie/retenues", "/dashboard/rapports/masse-salariale", "/dashboard/rapports/journal",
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
    void autreSuperAdminCommeAdminSansPaieRapportsNiContrats() throws Exception {
        save(PRINCIPAL, AgentRole.SUPER_ADMIN);
        save(AUTRE, AgentRole.SUPER_ADMIN);
        save("admin.rh@test.local", AgentRole.ADMIN);
        for (String url : PAGES_RH) {
            mvc.perform(get(url).with(user(AUTRE).roles("SUPER_ADMIN"))).andExpect(status().isOk());
            mvc.perform(get(url).with(user(PRINCIPAL).roles("SUPER_ADMIN"))).andExpect(status().isOk());
            mvc.perform(get(url).with(user("admin.rh@test.local").roles("ADMIN"))).andExpect(status().isOk());
        }
        for (String url : PAGES_CHIFFRES) {
            mvc.perform(get(url).with(user(AUTRE).roles("SUPER_ADMIN"))).andExpect(status().isForbidden());
            mvc.perform(get(url).with(user("admin.rh@test.local").roles("ADMIN"))).andExpect(status().isForbidden());
            mvc.perform(get(url).with(user(PRINCIPAL).roles("SUPER_ADMIN"))).andExpect(status().isOk());
        }
        // Lecture seule : pas d'écriture, comme l'administrateur.
        mvc.perform(post("/dashboard/paie").param("periode", "2026-12").with(user(AUTRE).roles("SUPER_ADMIN")).with(csrf()))
                .andExpect(status().isForbidden());
        // Partie RH en écriture (dossiers, import, contrats, affectations), sans les montants.
        mvc.perform(post("/dashboard/personnel").with(user(AUTRE).roles("SUPER_ADMIN")).with(csrf()))  // formulaire réaffiché avec ses erreurs : accepté, pas refusé
                .andExpect(status().isOk());
        mvc.perform(post("/dashboard/campagnes").with(user(AUTRE).roles("SUPER_ADMIN")).with(csrf()))
                .andExpect(status().isForbidden());
        // Sauf les zones : l'administrateur et le super admin non principal en créent (formulaire visible).
        for (String[] compte : new String[][]{{AUTRE, "SUPER_ADMIN"}, {"admin.rh@test.local", "ADMIN"}}) {
            mvc.perform(post("/dashboard/zones").param("province", "KINSHASA").param("ville", "KINSHASA")
                    .with(user(compte[0]).roles(compte[1])).with(csrf())).andExpect(status().is3xxRedirection());
            assertThat(page("/dashboard/zones", compte[0], compte[1])).contains("action=\"/dashboard/zones\"").doesNotContain("lecture-seule-bandeau");
        }

        // Menu : dossiers, contrats et affectations oui ; paie et rapports non.
        for (String[] compte : new String[][]{{AUTRE, "SUPER_ADMIN"}, {"admin.rh@test.local", "ADMIN"}}) {
            String accueil = page("/dashboard/accueil", compte[0], compte[1]);
            assertThat(accueil).contains("href=\"/dashboard/personnel\"").contains("href=\"/dashboard/contrats\"")
                    .contains("href=\"/dashboard/affectations\"").doesNotContain("href=\"/dashboard/paie\"").doesNotContain("/dashboard/rapports/")
                    .doesNotContain("Masse salariale");
        }
        // Le principal, lui, voit tout.
        String principal = page("/dashboard/accueil", PRINCIPAL, "SUPER_ADMIN");
        assertThat(principal).contains("href=\"/dashboard/personnel\"").contains("href=\"/dashboard/paie\"")
                .contains("/dashboard/rapports/").contains("/dashboard/historique/superviseurs");
        page("/dashboard/agents", AUTRE, "SUPER_ADMIN");
        page("/dashboard/campagnes", AUTRE, "SUPER_ADMIN");
        page("/dashboard/stats", AUTRE, "SUPER_ADMIN");
    }
}
