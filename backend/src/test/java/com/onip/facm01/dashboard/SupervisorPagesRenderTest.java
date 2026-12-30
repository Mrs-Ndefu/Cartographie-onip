package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.household.AddressEmbeddable;
import com.onip.facm01.household.Household;
import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdStatus;
import com.onip.facm01.zone.Zone;
import com.onip.facm01.zone.ZoneRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Pages du superviseur rendues de bout en bout (base H2 en mémoire) : l'historique classe chaque
// équipe chef d'équipe en tête, et la page « Zones encadrées » range les zones par ville.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SupervisorPagesRenderTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    ZoneRepository zoneRepository;
    @Autowired
    HouseholdRepository householdRepository;

    @Test
    void historyListsEachTeamChefFirstAndZonesPageGroupsZones() throws Exception {
        Zone gombe = zoneRepository.save(new Zone(UUID.randomUUID(), "T1", "Kinshasa", "Kinshasa", List.of("Gombe", "Lingwala")));
        zoneRepository.save(new Zone(UUID.randomUUID(), "T2", "Kinshasa", "Kinshasa", List.of("Limete"), List.of("Mososo", "Kingabwa")));
        zoneRepository.save(new Zone(UUID.randomUUID(), "T3", "Haut-Katanga", "Lubumbashi", List.of("Kampemba")));

        Agent sup = new Agent(UUID.randomUUID(), "sup.render@test.local", "x", "Superviseur Rendu", AgentRole.SUPERVISEUR);
        sup.setSupervisedZones(List.of(gombe));
        sup = agentRepository.save(sup);
        Agent chef = new Agent(UUID.randomUUID(), "chef.render@test.local", "x", "Zola Chef", AgentRole.CHEF_EQUIPE);
        chef.setSuperviseur(sup);
        chef.setZone(gombe);
        chef = agentRepository.save(chef);
        Agent a1 = new Agent(UUID.randomUUID(), "a1.render@test.local", "x", "Amani Agent", AgentRole.AGENT);
        a1.setSuperviseur(chef);
        a1.setZone(gombe);
        a1 = agentRepository.save(a1);
        Agent a2 = new Agent(UUID.randomUUID(), "a2.render@test.local", "x", "Bisimwa Agent", AgentRole.AGENT);
        a2.setSuperviseur(chef);
        a2.setZone(gombe);
        a2 = agentRepository.save(a2);

        household(a1, "Gombe", HouseholdStatus.COMPLET, 1);
        household(a1, "Gombe", HouseholdStatus.BROUILLON, 2);
        household(a1, "Limete", HouseholdStatus.COMPLET, 20);
        household(a2, "Lingwala", HouseholdStatus.COMPLET, 3);
        household(chef, "Gombe", HouseholdStatus.COMPLET, 4);

        String history = mvc.perform(get("/dashboard/historique").with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(history).contains("Équipe de Zola Chef", "hist-role hist-role-chef", "Amani Agent", "Bisimwa Agent",
                "Excellent", "Médiocre");
        assertThat(history).doesNotContain("Enregistrements de mes équipes");
        // Chef d'équipe d'abord, puis l'agent le plus productif.
        int chefRow = history.indexOf(">Zola Chef<");
        assertThat(chefRow).isPositive().isLessThan(history.indexOf(">Amani Agent<"));
        assertThat(history.indexOf(">Amani Agent<")).isLessThan(history.indexOf(">Bisimwa Agent<"));

        String zones = mvc.perform(get("/dashboard/agents/" + sup.getId() + "/zones").with(user("admin@test.local").roles("ADMIN")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(zones).contains("Kinshasa — Kinshasa", "Haut-Katanga — Lubumbashi", "Zone T2", "2 quartier(s)");

        // Historique de l'ADMIN (Performances des équipes) : refusé au superviseur.
        String admin = mvc.perform(get("/dashboard/historique/superviseurs").with(user("admin@test.local").roles("ADMIN")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(admin).contains("Superviseur Rendu", "Équipe de Zola Chef", "Amani Agent", "Moyen");
        mvc.perform(get("/dashboard/historique/superviseurs").with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andExpect(status().isForbidden());
        // Lien « Performances des équipes » du menu (Rapports) : visible de l'admin, pas du superviseur.
        String dashboard = mvc.perform(get("/dashboard").with(user("admin@test.local").roles("ADMIN")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(dashboard).contains("historique/superviseurs");
        String supDashboard = mvc.perform(get("/dashboard").with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(supDashboard).doesNotContain("historique/superviseurs");
        // Statistiques du superviseur : sans les blocs déjà sur sa page Foyers (cadre Total foyers,
        // liste des foyers, carte) ; les complets / incomplets renvoient à la page Foyers.
        String supStats = mvc.perform(get("/dashboard/stats").with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(supStats).contains("Répartition géographique", "Classement des quartiers", "Population recensée",
                        "Voir les foyers complets dans le tableau de bord")
                .doesNotContain("id=\"foyers\"").doesNotContain("id=\"carte\"").doesNotContain("hero-row hero-pro");
        // Plus de raccourci « Voir les performances » dans le profil (accès par le menu).
        assertThat(mvc.perform(get("/dashboard/profile").with(user("admin@test.local").roles("ADMIN")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("Voir les performances");
        assertThat(mvc.perform(get("/dashboard/profile").with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("historique/superviseurs");
        // Direction générale : même page, retour vers ses statistiques ; rien dans son profil.
        Agent dg = agentRepository.save(new Agent(UUID.randomUUID(), "dg.render@test.local", "x", "Directrice Générale", AgentRole.DIRECTION_GENERALE));
        assertThat(mvc.perform(get("/dashboard/profile").with(user(dg.getUsername()).roles("DIRECTION_GENERALE")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("Voir les performances");
        assertThat(mvc.perform(get("/dashboard/historique/superviseurs").with(user(dg.getUsername()).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Superviseur Rendu", "Amani Agent", "sirh-sidebar", "href=\"/dashboard/stats\"");
        // ... et visible dans son menu (page Statistiques), pas dans celui de l'admin.
        assertThat(mvc.perform(get("/dashboard/stats").with(user(dg.getUsername()).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("historique/superviseurs", "Performances des équipes");
        // DGA Finances : comme la Direction générale (suivi des opérations et performances).
        Agent dga = agentRepository.save(new Agent(UUID.randomUUID(), "dga.render@test.local", "x", "DGA Finances", AgentRole.DGA_FINANCES));
        assertThat(mvc.perform(get("/dashboard/stats").with(user(dga.getUsername()).roles("DGA_FINANCES")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("SUIVI DES OPÉRATIONS — ADRESSAGE ET REPÉRAGE", "historique/superviseurs", "Performances des équipes")
                // Sa cloche n'a plus les compteurs d'adressage ni de repérage.
                .doesNotContain("Consulter les foyers").doesNotContain("Consulter le repérage");
        mvc.perform(get("/dashboard/historique/superviseurs").with(user(dga.getUsername()).roles("DGA_FINANCES")))
                .andExpect(status().isOk());
        // DGA Tech : comme la direction, pas de partie Adressage dans son menu, le suivi des opérations à la place.
        Agent tech = agentRepository.save(new Agent(UUID.randomUUID(), "tech.render@test.local", "x", "DGA Tech", AgentRole.DGA_TECH));
        assertThat(mvc.perform(get("/dashboard/stats").with(user(tech.getUsername()).roles("DGA_TECH")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Suivi des opérations")
                .doesNotContain("Foyers retirés").doesNotContain("Repérage de sites").doesNotContain("Zones et territoires");
        assertThat(mvc.perform(get("/dashboard/stats").with(user("admin@test.local").roles("ADMIN")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("historique/superviseurs"); // désormais dans le menu latéral de l'admin aussi

        String out = System.getProperty("render.out");
        if (out != null) {
            Files.writeString(Path.of(out, "historique.html"), history);
            Files.writeString(Path.of(out, "zones.html"), zones);
            Files.writeString(Path.of(out, "historique-admin.html"), admin);
        }
    }

    private void household(Agent agent, String commune, HouseholdStatus status, int daysAgo) {
        Household h = new Household(UUID.randomUUID());
        h.setCodeMenage("R" + UUID.randomUUID().toString().substring(0, 8));
        h.setAgent(agent);
        h.setStatus(status);
        h.setAddress(new AddressEmbeddable("Kinshasa", "Kinshasa", commune, null, null, null, null, null, null));
        Instant at = Instant.now().minus(Duration.ofDays(daysAgo));
        h.setCreatedAt(at);
        h.setUpdatedAt(at);
        householdRepository.save(h);
    }
}
