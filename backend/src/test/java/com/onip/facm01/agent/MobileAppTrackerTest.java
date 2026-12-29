package com.onip.facm01.agent;

import com.onip.facm01.security.JwtService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Version de l'app et adresse du serveur relevées par compte ; liste des tablettes à mettre à jour.
// Réglages du futur passage au domaine (l'ancienne adresse est alors à remplacer sur les tablettes).
@SpringBootTest(properties = {
        "app.mobile.download-url=https://adressage.onip.gouv.cd/download/index.html",
        "app.mobile.legacy-hosts=172.16.0.214",
        "app.mobile.latest-version-code=18", "app.mobile.latest-version-name=2.7"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MobileAppTrackerTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    JwtService jwtService;

    private String agentsPage(String admin) throws Exception {
        return mvc.perform(get("/dashboard/agents").with(user(admin).roles("SUPER_ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    // Paramètres : administrateurs et super admins seulement (ici un administrateur, qui suit tous les comptes).
    private String parametres(String login) throws Exception {
        return mvc.perform(get("/dashboard/parametres").with(user(login).roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void listsOldTabletsUntilUpdated() throws Exception {
        String dg = "dg-app-" + UUID.randomUUID() + "@test.local";
        agentRepository.save(new Agent(UUID.randomUUID(), dg, "x", "Admin Paramètres", AgentRole.ADMIN));
        // Les autres profils n'ont pas la page Paramètres.
        String dgReel = "dg-param-" + UUID.randomUUID() + "@test.local";
        agentRepository.save(new Agent(UUID.randomUUID(), dgReel, "x", "DG Test", AgentRole.DIRECTION_GENERALE));
        mvc.perform(get("/dashboard/parametres").with(user(dgReel).roles("DIRECTION_GENERALE"))).andExpect(status().isForbidden());
        String admin = "admin-app-" + UUID.randomUUID() + "@test.local";
        agentRepository.save(new Agent(UUID.randomUUID(), admin, "x", "Admin Test", AgentRole.SUPER_ADMIN));
        String name = "Agent Tablette " + UUID.randomUUID().toString().substring(0, 6);
        Agent agent = agentRepository.save(new Agent(UUID.randomUUID(), "tab-" + UUID.randomUUID() + "@test.local", "x", name, AgentRole.AGENT));
        String token = "Bearer " + jwtService.generateToken(agent.getId(), agent.getUsername(), "AGENT");

        mvc.perform(get("/api/app/latest").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versionCode").value(18))
                .andExpect(jsonPath("$.downloadUrl").value("https://adressage.onip.gouv.cd/download/index.html"));

        // Jamais vu : pas dans la liste.
        assertThat(parametres(dg)).doesNotContain(name);

        // App 2.6 (aucun en-tête de version) par l'ancienne adresse IP.
        mvc.perform(get("/api/me").header("Authorization", token).header("User-Agent", "okhttp/4.12.0")
                        .with(r -> { r.setServerName("172.16.0.214"); return r; }))
                .andExpect(status().isOk());
        String html = parametres(dg);
        assertThat(html).contains("Tablettes à mettre à jour", name, "2.6 ou avant", "172.16.0.214", "Installer la version 2.7");
        assertThat(agentsPage(admin)).contains("tablette(s) à mettre à jour : voir les Paramètres");

        // Un navigateur (app web) ne compte pas.
        mvc.perform(get("/api/me").header("Authorization", token).header("User-Agent", "Mozilla/5.0")
                        .with(r -> { r.setServerName("adressage.onip.gouv.cd"); return r; }))
                .andExpect(status().isOk());
        assertThat(parametres(dg)).contains("2.6 ou avant");

        // 2.7 par le nouveau domaine : à jour, sort de la liste.
        mvc.perform(get("/api/me").header("Authorization", token).header("User-Agent", "okhttp/4.12.0")
                        .header(MobileAppTracker.VERSION_CODE_HEADER, "18").header(MobileAppTracker.VERSION_NAME_HEADER, "2.7")
                        .with(r -> { r.setServerName("adressage.onip.gouv.cd"); return r; }))
                .andExpect(status().isOk());
        assertThat(parametres(dg)).doesNotContain(name);
        assertThat(agentsPage(admin)).contains("adressage.onip.gouv.cd");

        // 2.7 encore sur l'ancienne adresse : se reconnecter avec la nouvelle.
        mvc.perform(get("/api/me").header("Authorization", token).header("User-Agent", "okhttp/4.12.0")
                        .header(MobileAppTracker.VERSION_CODE_HEADER, "18").header(MobileAppTracker.VERSION_NAME_HEADER, "2.7")
                        .with(r -> { r.setServerName("172.16.0.214"); return r; }))
                .andExpect(status().isOk());
        assertThat(parametres(dg)).contains(name, "Se reconnecter avec la nouvelle adresse");
    }
}
