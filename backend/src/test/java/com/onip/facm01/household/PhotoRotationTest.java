package com.onip.facm01.household;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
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

// Rotation enregistrée des photos d'un foyer : administrateurs, et superviseur sur son équipe ;
// les autres profils ne peuvent que pivoter à l'affichage.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PhotoRotationTest {

    private static final byte[] PHOTO = {1, 2, 3, 4, 5};

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    HouseholdRepository householdRepository;
    @Autowired
    HouseholdPhotoRepository photos;
    @Autowired
    HouseholdService householdService;

    private Household household;
    private Agent sup;
    private Agent autreSup;
    private Agent admin;

    private Agent agent(AgentRole role, Agent superviseur) {
        Agent a = new Agent(UUID.randomUUID(), "rot." + UUID.randomUUID().toString().substring(0, 8) + "@test.local", "x", "ROT " + role, role);
        a.setSuperviseur(superviseur);
        return agentRepository.save(a);
    }

    @BeforeEach
    void setUp() {
        admin = agent(AgentRole.ADMIN, null);
        sup = agent(AgentRole.SUPERVISEUR, null);
        autreSup = agent(AgentRole.SUPERVISEUR, null);
        Agent terrain = agent(AgentRole.AGENT, agent(AgentRole.CHEF_EQUIPE, sup));
        household = new Household(UUID.randomUUID());
        household.setCodeMenage("RT" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        household.setStatus(HouseholdStatus.COMPLET);
        household.setAddress(new AddressEmbeddable("KINSHASA", "KINSHASA", "GOMBE", "Q", "AV", "1", null, null, null));
        household.setAgent(terrain);
        household.setCreatedAt(Instant.now());
        household.setUpdatedAt(Instant.now());
        household.replaceMembers(List.of(new HouseholdMember(UUID.randomUUID(), household, true, -1, "KABEYA", null, null, null, null, null)));
        household.setPhotoCount(1);
        household = householdRepository.save(household);
        photos.save(new HouseholdPhoto(household, 0, PHOTO, "image/jpeg"));
    }

    private String url() {
        return "/dashboard/households/" + household.getId() + "/photo/0/rotation";
    }

    @Test
    void supervisorOfTeamAndAdminSaveRotation() throws Exception {
        mvc.perform(post(url()).param("angle", "90").with(user(sup.getUsername()).roles("SUPERVISEUR")).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(householdService.photoRotations(household.getId())).containsExactly(90);
        // L'administrateur est en lecture seule ; le DGA Tech gère les foyers.
        mvc.perform(post(url()).param("angle", "180").with(user(admin.getUsername()).roles("ADMIN")).with(csrf()))
                .andExpect(status().isForbidden());
        Agent tech = agent(AgentRole.DGA_TECH, null);
        mvc.perform(post(url()).param("angle", "180").with(user(tech.getUsername()).roles("DGA_TECH")).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(householdService.photoRotations(household.getId())).containsExactly(180);
        mvc.perform(post(url()).param("angle", "45").with(user(tech.getUsername()).roles("DGA_TECH")).with(csrf()))
                .andExpect(status().isBadRequest());

        // La fiche porte l'angle enregistré et le droit d'enregistrer.
        String html = mvc.perform(get("/dashboard/households/" + household.getId()).with(user(sup.getUsername()).roles("SUPERVISEUR")).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("data-rotation=\"180\"", "data-rotation-save");

        // La tablette renvoie la même photo : la rotation est gardée.
        householdService.replacePhotos(household.getId(), List.of(new PhotoUpload(PHOTO, "image/jpeg")), admin);
        assertThat(householdService.photoRotations(household.getId())).containsExactly(180);
    }

    @Test
    void otherProfilesCannotSaveRotation() throws Exception {
        mvc.perform(post(url()).param("angle", "90").with(user(autreSup.getUsername()).roles("SUPERVISEUR")).with(csrf()))
                .andExpect(status().isForbidden());
        Agent supsup = agent(AgentRole.SUPER_SUPERVISEUR, null);
        mvc.perform(post(url()).param("angle", "90").with(user(supsup.getUsername()).roles("SUPER_SUPERVISEUR")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post(url()).param("angle", "90").with(user("dg.rot@test.local").roles("DIRECTION_GENERALE")).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(householdService.photoRotations(household.getId())).containsExactly(0);

        String html = mvc.perform(get("/dashboard/households/" + household.getId()).with(user(supsup.getUsername()).roles("SUPER_SUPERVISEUR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("data-rotation=\"0\"").doesNotContain("data-rotation-save");
    }
}
