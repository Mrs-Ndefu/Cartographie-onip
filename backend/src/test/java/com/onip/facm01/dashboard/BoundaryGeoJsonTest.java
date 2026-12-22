package com.onip.facm01.dashboard;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Contours de la carte : la réponse doit être le GeoJSON lui-même (sinon plus aucun polygone).
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BoundaryGeoJsonTest {

    @Autowired
    MockMvc mvc;

    @Test
    void boundariesAreGeoJson() throws Exception {
        for (String level : new String[] {"provinces", "villes", "communes", "quartiers"}) {
            mvc.perform(get("/dashboard/boundaries/" + level).with(user("x").roles("SUPER_ADMIN")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.type").value("FeatureCollection"))
                    .andExpect(jsonPath("$.features[0].geometry.type").value("MultiPolygon"));
        }
    }
}
