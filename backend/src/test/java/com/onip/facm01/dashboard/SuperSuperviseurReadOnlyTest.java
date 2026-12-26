package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.household.AddressEmbeddable;
import com.onip.facm01.household.Household;
import com.onip.facm01.household.HouseholdMember;
import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdStatus;
import com.onip.facm01.zone.Zone;
import com.onip.facm01.zone.ZoneRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// SUPER_SUPERVISEUR : consulte les opérations et le registre des agents, n'écrit nulle part — sauf son profil.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SuperSuperviseurReadOnlyTest {

    private static final String LOGIN = "supersup@test.local";
    private static final String SECRET = "MotDePasseGenere123";

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    HouseholdRepository householdRepository;
    @Autowired
    ZoneRepository zoneRepository;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    private Household household;

    @BeforeEach
    void setUp() {
        if (agentRepository.findByUsername(LOGIN).isEmpty()) {
            agentRepository.save(new Agent(UUID.randomUUID(), LOGIN, "x", "Super Superviseur", AgentRole.SUPER_SUPERVISEUR));
            Agent agent = new Agent(UUID.randomUUID(), "agent.ss@test.local", "x", "Agent Visible", AgentRole.AGENT);
            agent.setGeneratedPassword(SECRET);
            agentRepository.save(agent);
        }
        household = new Household(UUID.randomUUID());
        household.setCodeMenage("S" + UUID.randomUUID().toString().substring(0, 8));
        household.setStatus(HouseholdStatus.BROUILLON);
        household.setAddress(new AddressEmbeddable("Kinshasa", "Kinshasa", "Gombe", null, null, null, null, null, null));
        household.setCreatedAt(Instant.now());
        household.setUpdatedAt(Instant.now());
        household = householdRepository.save(household);
    }

    @Test
    void readsEveryPageWithoutActions() throws Exception {
        for (String path : List.of("/dashboard", "/dashboard/stats", "/dashboard/stats/export.csv", "/dashboard/archives",
                "/dashboard/sites", "/dashboard/zones", "/dashboard/zones/sites", "/dashboard/agents",
                "/dashboard/historique/superviseurs", "/dashboard/households/" + household.getId())) {
            String html = mvc.perform(get(path).with(user(LOGIN).roles("SUPER_SUPERVISEUR")))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            // Aucun formulaire d'écriture rendu (le JS du tableau de bord contient un gabarit de
            // formulaire, protégé par canRemove : seul le HTML hors scripts est contrôlé).
            assertThat(html.replaceAll("(?s)<script.*?</script>", ""))
                    .as(path).doesNotContain("method=\"post\"");
            assertThat(html).as(path).doesNotContain(SECRET);
        }
        String agents = mvc.perform(get("/dashboard/agents").with(user(LOGIN).roles("SUPER_SUPERVISEUR")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(agents).contains("Agent Visible", "Lecture seule", "Super-superviseur");
        mvc.perform(get("/dashboard/profile").with(user(LOGIN).roles("SUPER_SUPERVISEUR"))).andExpect(status().isOk());
    }

    @Test
    void noHumanResourcesNorPayroll() throws Exception {
        for (String path : List.of("/dashboard/personnel", "/dashboard/contrats", "/dashboard/affectations", "/dashboard/conges",
                "/dashboard/paie", "/dashboard/rapports/masse-salariale", "/dashboard/presences",
                "/dashboard/presences/" + UUID.randomUUID())) {
            mvc.perform(get(path).with(user(LOGIN).roles("SUPER_SUPERVISEUR"))).andExpect(status().isForbidden());
        }
        String accueil = mvc.perform(get("/dashboard/accueil").with(user(LOGIN).roles("SUPER_SUPERVISEUR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(accueil).doesNotContain("href=\"/dashboard/personnel\"").doesNotContain("href=\"/dashboard/contrats\"")
                .doesNotContain("Effectif ONIP").contains("href=\"/dashboard/stats\"")
                // Ni temps de travail (présences), ni paie, ni masse salariale.
                .doesNotContain("href=\"/dashboard/presences").doesNotContain("Temps de travail")
                .doesNotContain("href=\"/dashboard/paie").doesNotContain("masse-salariale");
    }

    @Test
    void editPagesAreForbidden() throws Exception {
        UUID id = UUID.randomUUID();
        for (String path : List.of("/dashboard/households/" + household.getId() + "/edit",
                "/dashboard/households/" + household.getId() + "/edit-form", "/dashboard/sites/" + id + "/edit",
                "/dashboard/zones/sites/new", "/dashboard/zones/sites/" + id + "/edit", "/dashboard/zones/" + id + "/quartiers")) {
            mvc.perform(get(path).with(user(LOGIN).roles("SUPER_SUPERVISEUR"))).andExpect(status().isForbidden());
        }
    }

    // Registre des agents en lecture seule : ni rôle, ni zone, ni responsable modifiables.
    @Test
    void agentRegistryIsReadOnly() throws Exception {
        var me = user(LOGIN).roles("SUPER_SUPERVISEUR");
        Zone zone = zoneRepository.save(new Zone(UUID.randomUUID(), "SS-" + UUID.randomUUID().toString().substring(0, 4),
                "Kinshasa", "Kinshasa", List.of("Gombe")));
        Agent sup = account(AgentRole.SUPERVISEUR);
        Agent chef = account(AgentRole.CHEF_EQUIPE);
        Agent agent = account(AgentRole.AGENT);
        String base = "/dashboard/agents/" + agent.getId();

        mvc.perform(post(base + "/role").param("role", "CHEF_EQUIPE").with(me).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/dashboard/agents/" + chef.getId() + "/superviseur").param("superviseurId", sup.getId().toString())
                .with(me).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(base + "/territoire").param("zoneId", zone.getId().toString()).with(me).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/dashboard/agents/" + sup.getId() + "/zones").param("zoneIds", zone.getId().toString())
                .with(me).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(get(base + "/territoire").with(me)).andExpect(status().isForbidden());
        mvc.perform(get("/dashboard/agents/" + sup.getId() + "/zones").with(me)).andExpect(status().isForbidden());

        Agent after = agentRepository.findById(agent.getId()).orElseThrow();
        assertThat(after.getRole()).isEqualTo(AgentRole.AGENT);
        assertThat(after.getZone()).isNull();
        assertThat(agentRepository.findById(chef.getId()).orElseThrow().getSuperviseur()).isNull();

        String html = mvc.perform(get("/dashboard/agents").param("search", chef.getUsername()).with(me))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains(chef.getUsername(), "Lecture seule")
                .doesNotContain("/superviseur\"").doesNotContain("/territoire\"").doesNotContain("/role\"");
    }

    private Agent account(AgentRole role) {
        return agentRepository.save(new Agent(UUID.randomUUID(), UUID.randomUUID() + "@test.local", "x", "Compte " + role, role));
    }

    // Recherche par matricule de l'agent, et retour à la même recherche après une action.
    @Test
    void searchByMatricule() throws Exception {
        Agent agent = new Agent(UUID.randomUUID(), UUID.randomUUID() + "@test.local", "x", "Agent Cherché", AgentRole.AGENT);
        agent.setMatricule("ONIP-04321");
        agent = agentRepository.save(agent);
        Household h = new Household(UUID.randomUUID());
        h.setCodeMenage("M" + UUID.randomUUID().toString().substring(0, 8));
        h.setStatus(HouseholdStatus.COMPLET);
        h.setAddress(new AddressEmbeddable("Kinshasa", "Kinshasa", "Gombe", null, null, null, null, null, null));
        h.setCreatedAt(Instant.now());
        h.setUpdatedAt(Instant.now());
        h.setAgent(agent);
        h.replaceMembers(List.of(new HouseholdMember(UUID.randomUUID(), h, true, 0, "CHEF", null, null, null, null, null)));
        householdRepository.save(h);
        for (String term : List.of("ONIP-04321", "onip4321", "onip 0432", "4321")) {
            for (String path : List.of("/dashboard", "/dashboard/agents")) {
                assertThat(mvc.perform(get(path).param("search", term).with(user(LOGIN).roles("SUPER_SUPERVISEUR")))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                        .as(path + " " + term).contains("ONIP-04321</span>");
            }
        }
        mvc.perform(get("/dashboard/sites").param("search", "onip4321").with(user(LOGIN).roles("SUPER_SUPERVISEUR")))
                .andExpect(status().isOk());
    }

    // Parcourt toutes les routes d'écriture déclarées : une route ajoutée plus tard est couverte.
    @Test
    void everyWriteRouteIsForbidden() throws Exception {
        List<String> open = new ArrayList<>();
        int checked = 0;
        for (var info : mappings.getHandlerMethods().keySet()) {
            for (RequestMethod method : info.getMethodsCondition().getMethods()) {
                if (method == RequestMethod.GET) {
                    continue;
                }
                for (String pattern : info.getPatternValues()) {
                    if (pattern.startsWith("/api/auth") || pattern.startsWith("/api/me")
                            || pattern.startsWith("/dashboard/profile")
                            // Marquer ses propres notifications comme lues : personnel, comme le profil.
                            || pattern.startsWith("/dashboard/notifications")) {
                        continue;
                    }
                    String path = pattern.replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
                    int code = mvc.perform(request(HttpMethod.valueOf(method.name()), path)
                                    .with(user(LOGIN).roles("SUPER_SUPERVISEUR")).with(csrf()))
                            .andReturn().getResponse().getStatus();
                    checked++;
                    if (code != 403) {
                        open.add(method + " " + pattern + " -> " + code);
                    }
                }
            }
        }
        assertThat(checked).isGreaterThan(30);
        assertThat(open).isEmpty();
    }
}
