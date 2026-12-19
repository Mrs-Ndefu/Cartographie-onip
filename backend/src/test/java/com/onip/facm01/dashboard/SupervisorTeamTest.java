package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.agent.TeamScope;
import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdService;
import com.onip.facm01.household.HouseholdStatus;
import com.onip.facm01.household.dto.AddressDto;
import com.onip.facm01.household.dto.FormMetaDto;
import com.onip.facm01.household.dto.GeoLocationDto;
import com.onip.facm01.household.dto.HouseholdSyncItem;
import com.onip.facm01.household.dto.PersonDto;
import com.onip.facm01.site.Site;
import com.onip.facm01.site.SiteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.UserRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// Superviseur : averti des fiches incomplètes de son équipe seulement, et autorisé à corriger
// celles-là. Colonne « Agent » : nom et e-mail, pour tous les rôles.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SupervisorTeamTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    HouseholdRepository householdRepository;
    @Autowired
    HouseholdService householdService;
    @Autowired
    SiteRepository siteRepository;
    @Autowired
    TeamScope teamScope;

    private final String tag = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    private Agent sup;
    private Agent agent;
    private Agent autre;
    private UserRequestPostProcessor superviseur;
    private final UserRequestPostProcessor admin = user("admin-equipe@test.local").roles("ADMIN");
    private UUID mien, mienComplet, ailleurs, monSite, siteAilleurs;

    @BeforeEach
    void setUp() {
        sup = agent("sup", "Superviseur", AgentRole.SUPERVISEUR, null);
        Agent chef = agent("chef", "Chef", AgentRole.CHEF_EQUIPE, sup);
        agent = agent("agent", "Amani", AgentRole.AGENT, chef);
        autre = agent("autre", "Bola", AgentRole.AGENT, null);
        if (agentRepository.findByUsername("admin-equipe@test.local").isEmpty()) {
            agentRepository.save(new Agent(UUID.randomUUID(), "admin-equipe@test.local", "x", "Admin Equipe", AgentRole.ADMIN));
        }
        superviseur = user(sup.getUsername()).roles("SUPERVISEUR");
        mien = household("MIEN", agent, HouseholdStatus.BROUILLON);
        mienComplet = household("FINI", agent, HouseholdStatus.COMPLET);
        ailleurs = household("AILL", autre, HouseholdStatus.BROUILLON);
        monSite = site("SITE MIEN " + tag, chef);
        siteAilleurs = site("SITE AILLEURS " + tag, autre);
    }

    private Agent agent(String login, String nom, AgentRole role, Agent responsable) {
        Agent a = new Agent(UUID.randomUUID(), login + tag.toLowerCase() + "@test.local", "x", nom + " " + tag, role);
        a.setSuperviseur(responsable);
        return agentRepository.save(a);
    }

    private UUID household(String code, Agent owner, HouseholdStatus status) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        var response = householdService.sync(List.of(new HouseholdSyncItem(id, code + "-" + tag, 1,
                new PersonDto("CHEF" + code, null, null, null, null, null), List.of(),
                new AddressDto("KINSHASA", "KINSHASA", "GOMBE", "Q", "AV", "7", null, null, null),
                new GeoLocationDto(-4.3, 15.3, 4.0, false), new FormMetaDto(null, null, null, null, null),
                HouseholdStatus.BROUILLON, now, now, null)), null);
        assertThat(response.rejected()).isEmpty();
        var h = householdRepository.findById(id).orElseThrow();
        h.setAgent(owner);
        // Posé directement : un envoi « complet » déclencherait la vérification d'adresse en arrière-plan.
        h.setStatus(status);
        householdRepository.save(h);
        return id;
    }

    private UUID site(String nom, Agent owner) {
        Site s = new Site(UUID.randomUUID());
        s.setNomSite(nom);
        s.setAgent(owner);
        s.setCreatedAt(Instant.now());
        s.setUpdatedAt(Instant.now());
        return siteRepository.save(s).getId();
    }

    private String page(MockHttpServletRequestBuilder request, UserRequestPostProcessor who) throws Exception {
        return mvc.perform(request.with(who)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void supervisorIsNotifiedOfHisTeamOnly() throws Exception {
        List<UUID> scope = teamScope.incompleteScope(sup.getUsername());
        assertThat(scope).contains(sup.getId(), agent.getId()).doesNotContain(autre.getId()).hasSize(3);
        assertThat(teamScope.countIncompleteHouseholds(scope)).isEqualTo(1);
        assertThat(teamScope.countIncompleteSites(scope)).isEqualTo(1);
        assertThat(teamScope.incompleteScope("admin-equipe@test.local")).isNull();

        String liste = page(get("/dashboard").param("statut", "incomplet").param("search", tag), superviseur);
        assertThat(liste).contains("1 foyer(s) incomplet(s) de votre équipe", "1 fiche(s) de repérage incomplète(s) de votre équipe",
                "MIEN-" + tag, "Incomplets (mon équipe)").doesNotContain("AILL-" + tag);
        String json = page(get("/dashboard/households/search").param("statut", "incomplet").param("q", tag), superviseur);
        assertThat(json).contains("MIEN-" + tag).doesNotContain("AILL-" + tag);
        String sites = page(get("/dashboard/sites").param("incompletes", "true").param("search", tag), superviseur);
        assertThat(sites).contains("SITE MIEN " + tag, "Fiches incomplètes de mon équipe").doesNotContain("SITE AILLEURS " + tag);

        assertThat(page(get("/dashboard").param("statut", "incomplet").param("search", tag), admin))
                .contains("MIEN-" + tag, "AILL-" + tag);
        assertThat(page(get("/dashboard/sites").param("incompletes", "true").param("search", tag), admin))
                .contains("SITE MIEN " + tag, "SITE AILLEURS " + tag);
    }

    @Test
    void supervisorEditsIncompleteRecordsOfHisTeamOnly() throws Exception {
        assertThat(page(get("/dashboard/households/" + mien), superviseur)).contains("Modifier le foyer");
        assertThat(page(get("/dashboard/households/" + mienComplet), superviseur)).doesNotContain("Modifier le foyer");
        assertThat(page(get("/dashboard/households/" + ailleurs), superviseur)).doesNotContain("Modifier le foyer");
        assertThat(page(get("/dashboard/households/" + mienComplet), admin)).contains("Modifier le foyer");
        assertThat(page(get("/dashboard/households/" + mien + "/edit"), superviseur)).contains("CHEFMIEN");

        for (UUID id : List.of(mien, mienComplet, ailleurs)) {
            mvc.perform(post("/dashboard/households/" + id + "/edit").with(superviseur).with(csrf())
                    .param("motif", "correction").param("chefNom", "CORRIGE").param("nombreMembres", "1")
                    .param("province", "KINSHASA").param("ville", "KINSHASA").param("commune", "GOMBE"));
        }
        assertThat(householdService.get(mien).chef().nom()).isEqualTo("CORRIGE");
        assertThat(householdService.modifications(mien)).hasSize(1);
        assertThat(householdService.get(mienComplet).chef().nom()).isEqualTo("CHEFFINI");
        assertThat(householdService.get(ailleurs).chef().nom()).isEqualTo("CHEFAILL");

        assertThat(page(get("/dashboard/sites/" + monSite), superviseur)).contains("/dashboard/sites/" + monSite + "/edit");
        assertThat(page(get("/dashboard/sites/" + siteAilleurs), superviseur)).doesNotContain("/dashboard/sites/" + siteAilleurs + "/edit");
        assertThat(page(get("/dashboard/sites/" + monSite + "/edit"), superviseur)).contains("SITE MIEN " + tag);
        for (UUID id : List.of(monSite, siteAilleurs)) {
            mvc.perform(post("/dashboard/sites/" + id + "/edit").with(superviseur).with(csrf()).param("nomSite", "CORRIGE " + tag));
        }
        assertThat(siteRepository.findById(monSite).orElseThrow().getNomSite()).isEqualTo("CORRIGE " + tag);
        assertThat(siteRepository.findById(siteAilleurs).orElseThrow().getNomSite()).isEqualTo("SITE AILLEURS " + tag);
    }

    @Test
    void agentColumnShowsNameAndEmailAndIsSearchable() throws Exception {
        for (UserRequestPostProcessor who : List.of(superviseur, admin)) {
            // Recherche par nom d'agent, puis par e-mail.
            for (String q : List.of("Amani " + tag, agent.getUsername())) {
                assertThat(page(get("/dashboard").param("search", q), who))
                        .contains("FINI-" + tag, ">Amani " + tag + "<", ">" + agent.getUsername() + "<");
            }
            assertThat(page(get("/dashboard/sites").param("search", "Chef " + tag), who))
                    .contains("SITE MIEN " + tag, ">Chef " + tag + "<");
        }
    }
}
