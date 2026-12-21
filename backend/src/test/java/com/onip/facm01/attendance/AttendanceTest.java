package com.onip.facm01.attendance;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Présences : le chef d'équipe les note pour ses agents (aujourd'hui ou les 7 derniers jours) ;
// le superviseur voit son équipe, la Direction générale tout le monde, l'agent rien.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AttendanceTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    AttendanceRepository attendanceRepository;
    @Autowired
    JwtService jwtService;

    private Agent account(String username, String name, AgentRole role, Agent boss) {
        Agent a = new Agent(UUID.randomUUID(), username, "x", name, role);
        a.setSuperviseur(boss);
        return agentRepository.save(a);
    }

    private String bearer(Agent a) {
        return "Bearer " + jwtService.generateToken(a.getId(), a.getUsername(), a.getRole().name());
    }

    @Test
    void chefMarksAndAuthoritiesSeeAttendance() throws Exception {
        String k = UUID.randomUUID().toString().substring(0, 6);
        Agent sup = account("att.sup." + k + "@test.local", "SUPERVISEUR PRES " + k, AgentRole.SUPERVISEUR, null);
        Agent chef = account("att.chef." + k + "@test.local", "CHEF PRES " + k, AgentRole.CHEF_EQUIPE, sup);
        Agent a1 = account("att.a1." + k + "@test.local", "AGENT UN " + k, AgentRole.AGENT, chef);
        Agent a2 = account("att.a2." + k + "@test.local", "AGENT DEUX " + k, AgentRole.AGENT, chef);
        Agent autreChef = account("att.chef2." + k + "@test.local", "CHEF AUTRE " + k, AgentRole.CHEF_EQUIPE, null);
        Agent etranger = account("att.a3." + k + "@test.local", "AGENT AILLEURS " + k, AgentRole.AGENT, autreChef);
        LocalDate today = AttendanceService.today();

        // Le chef voit ses deux agents, pas encore notés.
        mvc.perform(get("/api/team/attendance").header("Authorization", bearer(chef)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].status").doesNotExist());

        String body = """
                {"date":"%s","entries":[
                  {"agentId":"%s","status":"PRESENT"},
                  {"agentId":"%s","status":"ABSENT","note":"Malade sans prévenir"}]}
                """.formatted(today, a1.getId(), a2.getId());
        mvc.perform(put("/api/team/attendance").header("Authorization", bearer(chef))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        // Correction le même jour : remplace, sans doublon.
        mvc.perform(put("/api/team/attendance").header("Authorization", bearer(chef))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"date":"%s","entries":[{"agentId":"%s","status":"RETARD"}]}
                                """.formatted(today, a1.getId())))
                .andExpect(status().isOk());
        assertThat(attendanceRepository.findByAgent_IdAndJour(a1.getId(), today).orElseThrow().getStatus())
                .isEqualTo(AttendanceStatus.RETARD);
        assertThat(attendanceRepository.findByAgent_IdAndJourBetweenOrderByJourDesc(a1.getId(), today, today)).hasSize(1);

        // Pas l'agent d'un autre chef, pas de date future ni trop ancienne.
        mvc.perform(put("/api/team/attendance").header("Authorization", bearer(chef))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"date":"%s","entries":[{"agentId":"%s","status":"PRESENT"}]}
                                """.formatted(today, etranger.getId())))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/team/attendance").header("Authorization", bearer(chef))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"date":"%s","entries":[{"agentId":"%s","status":"PRESENT"}]}
                                """.formatted(today.plusDays(1), a1.getId())))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/team/attendance").header("Authorization", bearer(chef))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"date":"%s","entries":[{"agentId":"%s","status":"PRESENT"}]}
                                """.formatted(today.minusDays(8), a1.getId())))
                .andExpect(status().isBadRequest());
        // Un agent ne note rien.
        mvc.perform(get("/api/team/attendance").header("Authorization", bearer(a1)))
                .andExpect(status().isBadRequest());

        // Superviseur : son équipe seulement.
        String page = mvc.perform(get("/dashboard/presences").with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains(a1.getFullName(), a2.getFullName(), "En retard", "Absent")
                .doesNotContain(etranger.getFullName());
        mvc.perform(get("/dashboard/presences/" + etranger.getId()).with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andExpect(status().isNotFound());

        // Direction générale : tout le monde, et la fiche détaillée.
        Agent dg = account("att.dg." + k + "@test.local", "DG " + k, AgentRole.DIRECTION_GENERALE, null);
        page = mvc.perform(get("/dashboard/presences").with(user(dg.getUsername()).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains(a1.getFullName(), etranger.getFullName());
        page = mvc.perform(get("/dashboard/presences/" + a2.getId()).with(user(dg.getUsername()).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains(a2.getFullName(), "Malade sans prévenir", "Calendrier", "Récapitulatif");

        // L'agent n'a pas accès au tableau de bord des présences.
        mvc.perform(get("/dashboard/presences").with(user(a1.getUsername()).roles("AGENT")))
                .andExpect(status().isForbidden());
    }
}
