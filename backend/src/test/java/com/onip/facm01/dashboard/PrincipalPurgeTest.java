package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.household.AddressEmbeddable;
import com.onip.facm01.household.Household;
import com.onip.facm01.household.HouseholdMember;
import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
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

// Suppression définitive d'un foyer : super admin principal seul ; membres, photos et
// historique effacés ; les autres foyers de la parcelle restent rattachés entre eux.
@SpringBootTest(properties = "app.principal-super-admin=purge.principal@test.local")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PrincipalPurgeTest {

    private static final String PRINCIPAL = "purge.principal@test.local";
    private static final String OTHER = "purge.autre@test.local";

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    HouseholdRepository householdRepository;
    @Autowired
    JdbcTemplate jdbc;

    private void account(String username) {
        if (agentRepository.findByUsername(username).isEmpty()) {
            agentRepository.save(new Agent(UUID.randomUUID(), username, "x", "Compte " + username, AgentRole.SUPER_ADMIN));
        }
    }

    private Household household(UUID parcelle) {
        Household h = new Household(UUID.randomUUID());
        h.setCodeMenage("PG" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        h.setStatus(HouseholdStatus.COMPLET);
        h.setAddress(new AddressEmbeddable("KINSHASA", "KINSHASA", "GOMBE", "QUARTIER", "AVENUE", "1", null, null, null));
        h.setParcelleId(parcelle);
        h.setCreatedAt(Instant.now());
        h.setUpdatedAt(Instant.now());
        h.replaceMembers(List.of(new HouseholdMember(UUID.randomUUID(), h, true, -1, "NOM", null, "PRENOM", null, null, null)));
        return householdRepository.save(h);
    }

    @Test
    void onlyPrincipalDeletesHouseholdsForGood() throws Exception {
        account(PRINCIPAL);
        account(OTHER);
        Household first = household(null);
        Household second = household(first.getId());
        Household third = household(first.getId());
        jdbc.update("INSERT INTO household_photos (id, household_id, position, photo, photo_content_type) "
                + "VALUES (?, ?, 0, ?, 'image/jpeg')", UUID.randomUUID(), first.getId(), new byte[]{1, 2, 3});

        // Un autre super admin ne voit pas le bouton et ne peut pas supprimer.
        String page = mvc.perform(get("/dashboard/households/" + first.getId()).with(user(OTHER).roles("SUPER_ADMIN")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).doesNotContain("Supprimer définitivement");
        mvc.perform(post("/dashboard/households/" + first.getId() + "/delete")
                .with(user(OTHER).roles("SUPER_ADMIN")).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(householdRepository.findById(first.getId())).isPresent();
        // Un admin n'a même pas accès à l'adresse.
        mvc.perform(post("/dashboard/households/" + first.getId() + "/delete")
                .with(user(OTHER).roles("ADMIN")).with(csrf())).andExpect(status().isForbidden());

        page = mvc.perform(get("/dashboard/households/" + first.getId()).with(user(PRINCIPAL).roles("SUPER_ADMIN")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("Supprimer définitivement");
        mvc.perform(post("/dashboard/households/" + first.getId() + "/delete").param("returnTo", "/dashboard/archives")
                        .with(user(PRINCIPAL).roles("SUPER_ADMIN")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl("/dashboard/archives"));

        assertThat(householdRepository.findById(first.getId())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM household_members WHERE household_id = ?", Long.class, first.getId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM household_photos WHERE household_id = ?", Long.class, first.getId())).isZero();
        // Le plus ancien des autres foyers devient le premier de la parcelle.
        assertThat(householdRepository.findById(second.getId()).orElseThrow().getParcelleId()).isNull();
        assertThat(householdRepository.findById(third.getId()).orElseThrow().getParcelleId()).isEqualTo(second.getId());
    }
}
