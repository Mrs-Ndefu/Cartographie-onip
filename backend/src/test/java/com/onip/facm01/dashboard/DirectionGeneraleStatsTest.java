package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.household.AddressEmbeddable;
import com.onip.facm01.household.Household;
import com.onip.facm01.household.HouseholdMember;
import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Direction générale : liste des foyers et cloche sur la page Statistiques, fiches en lecture seule,
// le reste du tableau de bord fermé.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DirectionGeneraleStatsTest {

    private static final String LOGIN = "dg@test.local";

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    HouseholdRepository householdRepository;

    private Household household;
    private String commune;

    @BeforeEach
    void setUp() {
        if (agentRepository.findByUsername(LOGIN).isEmpty()) {
            agentRepository.save(new Agent(UUID.randomUUID(), LOGIN, "x", "Direction Test", AgentRole.DIRECTION_GENERALE));
        }
        commune = "DGTEST" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        household = new Household(UUID.randomUUID());
        household.setCodeMenage("DG" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        household.setStatus(HouseholdStatus.BROUILLON);
        household.setAddress(new AddressEmbeddable("KINSHASA", "KINSHASA", commune, "QUARTIER DG", "AVENUE TEST", "12", null, null, null));
        String agentLogin = "liste-" + UUID.randomUUID().toString().substring(0, 6) + "@test.local";
        household.setAgent(agentRepository.save(new Agent(UUID.randomUUID(), agentLogin, "x", "Kabila Agent Liste", AgentRole.AGENT)));
        household.setCreatedAt(Instant.now());
        household.setUpdatedAt(Instant.now());
        household.replaceMembers(List.of(
                new HouseholdMember(UUID.randomUUID(), household, true, -1, "MULUMBA", "KAZADI", "JEAN", null, null, null),
                new HouseholdMember(UUID.randomUUID(), household, false, 0, "MULUMBA", null, "MARIE", null, null, "Oncle/Tante")));
        household = householdRepository.save(household);
    }

    @Test
    void statsPageListsHouseholdsWithBell() throws Exception {
        String html = mvc.perform(get("/dashboard/stats").param("province", "KINSHASA").param("ville", "KINSHASA")
                        .param("commune", commune).with(user(LOGIN).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("Foyers enregistrés", household.getCodeMenage(), "MULUMBA KAZADI JEAN", "status-badge status-incomplet", "AVENUE TEST 12",
                "/dashboard/households/" + household.getId(), "1 à 1 sur 1 au total", "Incomplet");
        // Colonne Agent : nom et e-mail de l'agent (plus le matricule seul).
        assertThat(html).contains("Kabila Agent Liste", "@test.local");
        String parNom = mvc.perform(get("/dashboard/stats").param("province", "KINSHASA").param("ville", "KINSHASA")
                        .param("commune", commune).param("search", "kabila agent").with(user(LOGIN).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(parNom).contains("1 à 1 sur 1 au total");
        // Cloche : plus de compteurs d'adressage ni de repérage pour la direction, seulement ses notifications.
        String cloche = html.substring(html.indexOf("pending-notif-popover"), html.indexOf("</div>", html.indexOf("Aucune notification.")));
        assertThat(cloche).contains("Aucune notification.")
                .doesNotContain("foyer(s) incomplet(s)").doesNotContain("fiche(s) de repérage").doesNotContain("Consulter");

        String csv = mvc.perform(get("/dashboard/stats/foyers.csv").param("province", "KINSHASA").param("ville", "KINSHASA")
                        .param("commune", commune).with(user(LOGIN).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("Code;Chef de foyer", household.getCodeMenage() + ";MULUMBA KAZADI JEAN;KINSHASA;KINSHASA;"
                + commune + ";QUARTIER DG;AVENUE TEST 12;2;Incomplet");
    }

    @Test
    void directionAndDgaFinancesSeeListAfterQualityAndChartAtBottom() throws Exception {
        String dga = "dga-stats-" + UUID.randomUUID().toString().substring(0, 6) + "@test.local";
        agentRepository.save(new Agent(UUID.randomUUID(), dga, "x", "DGA Stats Test", AgentRole.DGA_FINANCES));
        for (var who : List.of(user(LOGIN).roles("DIRECTION_GENERALE"), user(dga).roles("DGA_FINANCES"))) {
            String html = mvc.perform(get("/dashboard/stats").param("province", "KINSHASA").param("ville", "KINSHASA")
                            .param("commune", commune).with(who))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            int qualite = html.indexOf("Qualité des fiches");
            int liste = html.indexOf("id=\"foyers\"");
            int population = html.indexOf("id=\"population\"");
            int graphique = html.indexOf("id=\"geo-chart\"");
            assertThat(qualite).isPositive();
            assertThat(liste).isGreaterThan(qualite).isLessThan(html.indexOf("id=\"quartiers\""));
            assertThat(graphique).isGreaterThan(population);
            // Carte juste sous la liste des foyers, avant le tableau des lieux.
            int carte = html.indexOf("id=\"carte\"");
            assertThat(carte).isGreaterThan(liste).isLessThan(html.indexOf("geo-table-card\">"));
            // Cadres complets / incomplets : ouvrent la liste filtrée, lieu gardé.
            assertThat(html).contains("statut=complet#foyers", "statut=incomplet#foyers", "class=\"stat-card stat-link incomplet")
                    .contains("commune=" + commune + "&amp;statut=incomplet#foyers");
            // Filtres de la liste dans les en-têtes des colonnes, rattachés au formulaire.
            assertThat(html).contains("form=\"foyers-form\"", "th-with-filter");
            // Fiche d'un foyer ouverte depuis la liste.
            mvc.perform(get("/dashboard/households/" + household.getId()).with(who)).andExpect(status().isOk());
        }
        // Super admins, administrateur, super-superviseur : pas de doublon avec le tableau de bord
        // (cadres Total foyers / Population, liste des foyers, carte) ; les cadres complets /
        // incomplets mènent au tableau des foyers du tableau de bord, lieu gardé.
        for (String role : List.of("SUPER_ADMIN", "ADMIN", "SUPER_SUPERVISEUR")) {
            String html = mvc.perform(get("/dashboard/stats").param("province", "KINSHASA").param("ville", "KINSHASA")
                            .param("commune", commune).with(user("stats." + role.toLowerCase() + "@test.local").roles(role)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(html).contains("Qualité des fiches", "id=\"geo-chart\"", "id=\"population\"")
                    .doesNotContain("id=\"foyers\"").doesNotContain("id=\"carte\"").doesNotContain("hero-row hero-pro")
                    .doesNotContain("#foyers\"")
                    .contains("/dashboard?province=KINSHASA&amp;ville=KINSHASA&amp;commune=" + commune + "&amp;statut=incomplet#menages");
        }
    }

    @Test
    void superSuperviseurSeesSupervisionView() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 6);
        String ss = "ss-stats-" + u + "@test.local";
        String admin = "admin-stats-" + u + "@test.local";
        agentRepository.save(new Agent(UUID.randomUUID(), ss, "x", "Super Superviseur Stats", AgentRole.SUPER_SUPERVISEUR));
        agentRepository.save(new Agent(UUID.randomUUID(), admin, "x", "Admin Stats", AgentRole.ADMIN));
        agentRepository.save(new Agent(UUID.randomUUID(), "sup-stats-" + u + "@test.local", "x", "Superviseur Classement " + u, AgentRole.SUPERVISEUR));
        String html = mvc.perform(get("/dashboard/stats").with(user(ss).roles("SUPER_SUPERVISEUR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("vue-supervision", "id=\"supervision\"", "SUPERVISION DES OPÉRATIONS", "Rythme des 7 derniers jours",
                "Classement des superviseurs", "Superviseur Classement " + u, "id=\"population\"");
        assertThat(html.indexOf("id=\"supervision\"")).isLessThan(html.indexOf("id=\"geo\""));
        // Vue propre au super-superviseur : ni la DG ni l'administrateur.
        for (var who : List.of(user(LOGIN).roles("DIRECTION_GENERALE"), user(admin).roles("ADMIN"))) {
            String autre = mvc.perform(get("/dashboard/stats").with(who))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(autre).doesNotContain("id=\"supervision\"").doesNotContain("vue-supervision");
        }
    }

    @Test
    void searchesAndPagesByTwenty() throws Exception {
        for (int i = 0; i < 20; i++) {
            Household h = new Household(UUID.randomUUID());
            h.setCodeMenage("PG" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            h.setStatus(HouseholdStatus.COMPLET);
            h.setAddress(new AddressEmbeddable("KINSHASA", "KINSHASA", commune, "AUTRE", null, null, null, null, null));
            h.setCreatedAt(Instant.now().minusSeconds(60L * (i + 1)));
            h.setUpdatedAt(Instant.now());
            householdRepository.save(h);
        }
        var dg = user(LOGIN).roles("DIRECTION_GENERALE");
        String page1 = mvc.perform(get("/dashboard/stats").param("province", "KINSHASA").param("ville", "KINSHASA")
                .param("commune", commune).with(dg)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page1).contains("1 à 20 sur 21 au total", "js-live-search", "foyersPage=1#foyers")
                .contains(household.getCodeMenage())
                .contains("SUIVI DES OPÉRATIONS — ADRESSAGE ET REPÉRAGE", "Suivi des opérations</a>")
                .doesNotContain("— STATISTIQUES");
        String page2 = mvc.perform(get("/dashboard/stats").param("province", "KINSHASA").param("ville", "KINSHASA")
                        .param("commune", commune).param("foyersPage", "1").with(dg))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page2).contains("21 à 21 sur 21 au total");

        // Recherche : nom d'un membre (pas seulement le chef), sans tenir compte des majuscules.
        String found = mvc.perform(get("/dashboard/stats").param("province", "KINSHASA").param("ville", "KINSHASA")
                        .param("commune", commune).param("search", "marie").with(dg))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(found).contains("1 à 1 sur 1 au total", household.getCodeMenage(), "value=\"marie\"");
        String none = mvc.perform(get("/dashboard/stats").param("province", "KINSHASA").param("ville", "KINSHASA")
                        .param("commune", commune).param("search", "zzzz").with(dg))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(none).contains("Aucun foyer ne correspond à « zzzz »");

        // Tous les filtres au-dessus de la liste, dont l'agent et la précision GPS (liste seulement).
        assertThat(page1).contains("id=\"foyers-form\"", "name=\"agent\"", "name=\"gps\"", "GPS &gt; 3 m",
                "value=\"a_verifier\"");
        String gps = mvc.perform(get("/dashboard/stats").param("province", "KINSHASA").param("ville", "KINSHASA")
                        .param("commune", commune).param("gps", "imprecis").param("statut", "complet").with(dg))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(gps).contains("1 à 20 sur 20 au total").doesNotContain(">" + household.getCodeMenage() + "</td>");
    }

    @Test
    void readsHouseholdButCannotAct() throws Exception {
        var dg = user(LOGIN).roles("DIRECTION_GENERALE");
        String html = mvc.perform(get("/dashboard/households/" + household.getId()).with(dg))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains(household.getCodeMenage(), "← Suivi des opérations", "Oncle/Tante")
                .doesNotContain("← Tableau de bord");
        assertThat(html.replaceAll("(?s)<script.*?</script>", "")).doesNotContain("method=\"post\"");

        for (String path : List.of("/dashboard", "/dashboard/archives", "/dashboard/sites",
                "/dashboard/households/" + household.getId() + "/edit")) {
            mvc.perform(get(path).with(dg)).andExpect(status().isForbidden());
        }
        for (String action : List.of("validate", "reject", "archive")) {
            mvc.perform(post("/dashboard/households/" + household.getId() + "/" + action).with(dg).with(csrf()))
                    .andExpect(status().isForbidden());
        }
    }
}
