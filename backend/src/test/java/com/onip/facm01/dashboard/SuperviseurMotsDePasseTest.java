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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

// Le superviseur voit le mot de passe généré de toute son équipe (chefs et agents), pas celui des autres.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SuperviseurMotsDePasseTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agents;

    private Agent compte(AgentRole role, Agent sup, String mdp) {
        Agent a = new Agent(UUID.randomUUID(), "mdp." + UUID.randomUUID().toString().substring(0, 8) + "@test.local", "x",
                "MDP " + role.name(), role);
        a.setSuperviseur(sup);
        a.setGeneratedPassword(mdp);
        return agents.save(a);
    }

    @Test
    void superviseurVoitLesMotsDePasseDeSonEquipe() throws Exception {
        Agent sup = compte(AgentRole.SUPERVISEUR, null, null);
        Agent chef = compte(AgentRole.CHEF_EQUIPE, sup, "Chef-pass-123");
        compte(AgentRole.AGENT, chef, "Agent-pass-456");
        Agent autreChef = compte(AgentRole.CHEF_EQUIPE, null, null);
        compte(AgentRole.AGENT, autreChef, "Ailleurs-789");
        String page = mvc.perform(get("/dashboard/agents").with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("Chef-pass-123", "Agent-pass-456").doesNotContain("Ailleurs-789");
    }
}
