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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// SUPER_SUPERVISEUR : consulte tout le tableau de bord, n'écrit nulle part — sauf son profil et le
// rôle et les zones d'un superviseur, chef d'équipe ou agent.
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
            assertThat(html.replaceAll("(?s)<script.*?</script>", "")
                    .replaceAll("<form action=\"/dashboard/agents/[0-9a-f-]{36}/(role|superviseur)\" method=\"post\"", ""))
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
                "/dashboard/paie", "/dashboard/rapports/masse-salariale")) {
            mvc.perform(get(path).with(user(LOGIN).roles("SUPER_SUPERVISEUR"))).andExpect(status().isForbidden());
        }
        String accueil = mvc.perform(get("/dashboard/accueil").with(user(LOGIN).roles("SUPER_SUPERVISEUR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(accueil).doesNotContain("href=\"/dashboard/personnel\"").doesNotContain("href=\"/dashboard/contrats\"")
                .doesNotContain("Effectif ONIP").contains("href=\"/dashboard/stats\"");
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

    @Test
    void changesOnlyTeamRoles() throws Exception {
        for (AgentRole from : AgentRole.values()) {
            for (AgentRole to : AgentRole.values()) {
                Agent target = agentRepository.save(new Agent(UUID.randomUUID(),
                        UUID.randomUUID() + "@test.local", "x", "Cible " + from, from));
                mvc.perform(post("/dashboard/agents/" + target.getId() + "/role").param("role", to.name())
                        .with(user(LOGIN).roles("SUPER_SUPERVISEUR")).with(csrf())).andExpect(status().is3xxRedirection());
                List<AgentRole> team = List.of(AgentRole.SUPERVISEUR, AgentRole.CHEF_EQUIPE, AgentRole.AGENT);
                AgentRole expected = team.contains(from) && team.contains(to) ? to : from;
                assertThat(agentRepository.findById(target.getId()).orElseThrow().getRole())
                        .as(from + " -> " + to).isEqualTo(expected);
                agentRepository.delete(target);
            }
        }
    }

    // Après un changement de rôle qui laisse sans zone : page d'affectation, puis zone enregistrée.
    @Test
    void assignsZones() throws Exception {
        Zone zone = zoneRepository.save(new Zone(UUID.randomUUID(), "SS-" + UUID.randomUUID().toString().substring(0, 4),
                "Kinshasa", "Kinshasa", List.of("Gombe")));
        var me = user(LOGIN).roles("SUPER_SUPERVISEUR");
        Agent target = agentRepository.save(new Agent(UUID.randomUUID(), UUID.randomUUID() + "@test.local", "x", "Cible", AgentRole.AGENT));
        String base = "/dashboard/agents/" + target.getId();

        mvc.perform(post(base + "/role").param("role", "SUPERVISEUR").with(me).with(csrf())).andExpect(redirectedUrl(base + "/zones"));
        assertThat(mvc.perform(get(base + "/zones").flashAttr("success", "CHOISIR-ZONE").with(me)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("CHOISIR-ZONE", zone.getCode());
        mvc.perform(post(base + "/zones").param("zoneIds", zone.getId().toString()).with(me).with(csrf()));
        assertThat(agentRepository.findById(target.getId()).orElseThrow().supervisesZone(zone.getId())).isTrue();

        mvc.perform(post(base + "/role").param("role", "AGENT").with(me).with(csrf())).andExpect(redirectedUrl(base + "/territoire"));
        assertThat(mvc.perform(get(base + "/territoire").flashAttr("success", "CHOISIR-ZONE").with(me)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("CHOISIR-ZONE", zone.getCode());
        mvc.perform(post(base + "/territoire").param("zoneId", zone.getId().toString()).with(me).with(csrf()));
        assertThat(agentRepository.findById(target.getId()).orElseThrow().worksInZone(zone.getId())).isTrue();

        // Zone conservée : simple retour à la liste ; le chef d'équipe se réaffecte aussi.
        mvc.perform(post(base + "/role").param("role", "CHEF_EQUIPE").with(me).with(csrf())).andExpect(redirectedUrl("/dashboard/agents"));
        mvc.perform(post(base + "/territoire").param("zoneIds", zone.getId().toString()).with(me).with(csrf()));
        assertThat(agentRepository.findById(target.getId()).orElseThrow().worksInZone(zone.getId())).isTrue();

        // Un compte admin ne reçoit pas de zone par ce biais.
        Agent admin = agentRepository.save(new Agent(UUID.randomUUID(), UUID.randomUUID() + "@test.local", "x", "Admin", AgentRole.ADMIN));
        mvc.perform(post("/dashboard/agents/" + admin.getId() + "/territoire").param("zoneId", zone.getId().toString()).with(me).with(csrf()));
        mvc.perform(post("/dashboard/agents/" + admin.getId() + "/zones").param("zoneIds", zone.getId().toString()).with(me).with(csrf()));
        Agent after = agentRepository.findById(admin.getId()).orElseThrow();
        assertThat(after.getZone()).isNull();
        assertThat(after.getSupervisedZones()).isEmpty();
    }

    // Responsable : seulement le superviseur d'un chef d'équipe, jamais le chef d'un agent.
    @Test
    void choosesOnlySupervisorOfChef() throws Exception {
        var me = user(LOGIN).roles("SUPER_SUPERVISEUR");
        Agent sup = account(AgentRole.SUPERVISEUR);
        Agent chef = account(AgentRole.CHEF_EQUIPE);
        Agent agent = account(AgentRole.AGENT);

        assign(me, chef, sup);
        assertThat(agentRepository.findById(chef.getId()).orElseThrow().getSuperviseur().getId()).isEqualTo(sup.getId());
        assign(me, agent, chef);
        assertThat(agentRepository.findById(agent.getId()).orElseThrow().getSuperviseur()).isNull();
        assign(me, agent, sup);
        assertThat(agentRepository.findById(agent.getId()).orElseThrow().getSuperviseur()).isNull();
        assign(me, sup, sup);
        assertThat(agentRepository.findById(sup.getId()).orElseThrow().getSuperviseur()).isNull();
        // Un chef d'équipe n'est pas rattaché à un autre chef : le superviseur en place reste.
        assign(me, chef, account(AgentRole.CHEF_EQUIPE));
        assertThat(agentRepository.findById(chef.getId()).orElseThrow().getSuperviseur().getId()).isEqualTo(sup.getId());

        String chefRow = mvc.perform(get("/dashboard/agents").param("search", chef.getUsername()).with(me))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(chefRow).contains("/dashboard/agents/" + chef.getId() + "/superviseur");
        String agentRow = mvc.perform(get("/dashboard/agents").param("search", agent.getUsername()).with(me))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(agentRow).contains(agent.getUsername()).doesNotContain("/superviseur\"");
    }

    private Agent account(AgentRole role) {
        return agentRepository.save(new Agent(UUID.randomUUID(), UUID.randomUUID() + "@test.local", "x", "Compte " + role, role));
    }

    private void assign(RequestPostProcessor me, Agent target, Agent responsable) throws Exception {
        mvc.perform(post("/dashboard/agents/" + target.getId() + "/superviseur")
                        .param("superviseurId", responsable.getId().toString()).with(me).with(csrf()))
                .andExpect(status().is3xxRedirection());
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
        mvc.perform(post("/dashboard/agents/" + agent.getId() + "/role").param("role", "AGENT")
                        .header("Referer", "https://ailleurs.example/dashboard/agents?search=Chef%20d%27%C3%A9quipe&page=2&x=1")
                        .with(user(LOGIN).roles("SUPER_SUPERVISEUR")).with(csrf()))
                .andExpect(redirectedUrl("/dashboard/agents?page=2&search=Chef%20d%27%C3%A9quipe"));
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
                            // Exceptions vérifiées par changesOnlyTeamRoles, assignsZones et
                            // choosesOnlySupervisorOfChef.
                            || List.of("/dashboard/agents/{id}/role", "/dashboard/agents/{id}/territoire",
                                    "/dashboard/agents/{id}/zones", "/dashboard/agents/{id}/superviseur").contains(pattern)) {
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
