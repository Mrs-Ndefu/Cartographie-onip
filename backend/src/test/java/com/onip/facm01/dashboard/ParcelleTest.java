package com.onip.facm01.dashboard;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdService;
import com.onip.facm01.household.HouseholdStatus;
import com.onip.facm01.household.dto.AddressDto;
import com.onip.facm01.household.dto.FormMetaDto;
import com.onip.facm01.household.dto.GeoLocationDto;
import com.onip.facm01.household.dto.HouseholdSyncItem;
import com.onip.facm01.household.dto.PersonDto;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

// Plusieurs foyers sur une même parcelle : un seul relevé GPS, reliés par parcelleId.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ParcelleTest {

    private static final String LOGIN = "dg-parcelle@test.local";

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    HouseholdRepository householdRepository;
    @Autowired
    HouseholdService householdService;
    @Autowired
    GeoStatsService geoStatsService;

    private final String commune = "PARC" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

    @BeforeEach
    void setUp() {
        if (agentRepository.findByUsername(LOGIN).isEmpty()) {
            agentRepository.save(new Agent(UUID.randomUUID(), LOGIN, "x", "Direction Parcelle", AgentRole.DIRECTION_GENERALE));
        }
    }

    private HouseholdSyncItem item(UUID id, String code, String chef, String appartement, UUID parcelle, Instant at) {
        return new HouseholdSyncItem(id, code, 1, new PersonDto(chef, null, null, null, null, null), List.of(),
                new AddressDto("KINSHASA", "KINSHASA", commune, "Q", "AVENUE P", "7", null, appartement, "2"),
                new GeoLocationDto(-4.3, 15.3, 4.0, false), new FormMetaDto(null, null, null, null, null),
                HouseholdStatus.BROUILLON, at, at, parcelle);
    }

    @Test
    void groupsHouseholdsOfOneParcel() throws Exception {
        UUID premier = UUID.randomUUID(), second = UUID.randomUUID(), seul = UUID.randomUUID();
        Instant now = Instant.now();
        // Le second arrive avant le premier : l'ordre d'envoi ne compte pas.
        var response = householdService.sync(List.of(item(second, "PC-2", "BOLA", "4", premier, now),
                item(premier, "PC-1", "AMANI", "3", null, now), item(seul, "PC-3", "CIZA", null, null, now)), null);
        assertThat(response.rejected()).isEmpty();

        var stats = geoStatsService.stats("KINSHASA", "KINSHASA", commune);
        assertThat(stats.total().foyers()).isEqualTo(3);
        assertThat(stats.parcelles()).isEqualTo(2);

        // Renvoi par une application qui ne connaît pas les parcelles : le lien est gardé.
        householdService.sync(List.of(item(second, "PC-2", "BOLA", "4", null, now.plusSeconds(60))), null);
        assertThat(householdRepository.findById(second).orElseThrow().getParcelleId()).isEqualTo(premier);

        var dg = user(LOGIN).roles("DIRECTION_GENERALE");
        String fiche = mvc.perform(get("/dashboard/households/" + premier).with(dg))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(fiche).contains("Autres foyers de la même parcelle", "BOLA", "Étage 2 · App. 4",
                "/dashboard/households/" + second);
        String ficheSeul = mvc.perform(get("/dashboard/households/" + seul).with(dg))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(ficheSeul).doesNotContain("Autres foyers de la même parcelle");
        String page = mvc.perform(get("/dashboard/stats").param("province", "KINSHASA").param("ville", "KINSHASA")
                .param("commune", commune).with(dg)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("Parcelles adressées", "AVENUE P 7, Étage 2, App. 4");
    }
}
