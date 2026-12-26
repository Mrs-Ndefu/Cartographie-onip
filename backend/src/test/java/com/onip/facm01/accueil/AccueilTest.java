package com.onip.facm01.accueil;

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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Accueil du tableau de bord (SIRH) : ouvert à tous les rôles du web, avec le menu latéral adapté
// au rôle et sans aucun formulaire ; refusé à l'agent de terrain.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccueilTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;

    @Test
    void everyWebRoleOpensTheHomeWithItsMenu() throws Exception {
        for (AgentRole role : List.of(AgentRole.SUPER_ADMIN, AgentRole.ADMIN, AgentRole.SUPER_SUPERVISEUR,
                AgentRole.SUPERVISEUR, AgentRole.CHEF_EQUIPE, AgentRole.DIRECTION_GENERALE, AgentRole.GESTIONNAIRE_RH, AgentRole.DGA_FINANCES)) {
            String login = "acc." + role.name().toLowerCase() + "." + UUID.randomUUID().toString().substring(0, 6) + "@test.local";
            agentRepository.save(new Agent(UUID.randomUUID(), login, "x", "ACCUEIL " + role.name(), role));
            String html = mvc.perform(get("/dashboard/accueil").with(user(login).roles(role.name())))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(html).as(role.name()).contains("Tableau de bord", "sirh-sidebar")
                    .doesNotContain("method=\"post\"");
            // Présences (temps de travail) : tous sauf le super-superviseur.
            assertThat(html.contains("href=\"/dashboard/presences\"")).as(role.name()).isEqualTo(role.canViewPresences());
            // Foyers et zones seulement pour les rôles qui y ont accès.
            assertThat(html.contains("href=\"/dashboard/zones\"")).as(role.name()).isEqualTo(role.canViewHouseholds());
        }
        mvc.perform(get("/dashboard/accueil").with(user("agent@test.local").roles("AGENT")))
                .andExpect(status().isForbidden());
    }
}
