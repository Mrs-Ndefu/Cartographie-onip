package com.onip.facm01.personnel;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.agent.StaffMemberRepository;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Le Gestionnaire RH importe la liste du personnel autorisé et crée tous les comptes, comme
// l'administrateur, mais seulement des comptes de terrain : jamais un compte admin ou Direction générale.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ListePersonnelRhTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    StaffMemberRepository staffMembers;

    private static MockMultipartFile liste(String[]... lignes) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet();
            var titres = sheet.createRow(0);
            titres.createCell(0).setCellValue("Nom");
            titres.createCell(1).setCellValue("Email");
            titres.createCell(2).setCellValue("Rôle");
            for (int i = 0; i < lignes.length; i++) {
                var r = sheet.createRow(i + 1);
                for (int j = 0; j < lignes[i].length; j++) {
                    r.createCell(j).setCellValue(lignes[i][j]);
                }
            }
            wb.write(out);
            return new MockMultipartFile("file", "liste.xlsx", "application/octet-stream", out.toByteArray());
        }
    }

    @Test
    void hrCreatesOnlyFieldAccounts() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 6);
        Agent rh = agentRepository.save(new Agent(UUID.randomUUID(), "rh." + u + "@test.local", "x", "RH " + u, AgentRole.GESTIONNAIRE_RH));
        var rhUser = user(rh.getUsername()).roles("GESTIONNAIRE_RH");

        // Une ligne « Admin » : la liste du RH est refusée en entier.
        long avant = staffMembers.count();
        mvc.perform(multipart("/dashboard/agents/import-staff").file(liste(
                        new String[]{"Agent " + u, "agent." + u + "@test.local", "Agent"},
                        new String[]{"Pirate " + u, "pirate." + u + "@test.local", "Admin"}))
                        .with(csrf()).with(rhUser))
                .andExpect(redirectedUrl("/dashboard/personnel/import"))
                .andExpect(flash().attribute("error", org.hamcrest.Matchers.containsString("réservé à l'administrateur")));
        assertThat(staffMembers.count()).isEqualTo(avant);

        // L'administrateur, lui, peut mettre un admin dans la liste...
        mvc.perform(multipart("/dashboard/agents/import-staff").file(liste(
                        new String[]{"Agent " + u, "agent." + u + "@test.local", "Agent"},
                        new String[]{"Chef " + u, "chef." + u + "@test.local", "Chef d'équipe"},
                        new String[]{"Admin " + u, "admin." + u + "@test.local", "Admin"}))
                        .with(csrf()).with(user("admin@test.local").roles("SUPER_ADMIN")))
                .andExpect(redirectedUrl("/dashboard/agents"));

        // ... mais « Créer tous les comptes » lancé par le RH ne crée que les comptes de terrain.
        mvc.perform(post("/dashboard/agents/create-all").with(csrf()).with(rhUser))
                .andExpect(redirectedUrl("/dashboard/personnel/import"))
                .andExpect(flash().attribute("success", org.hamcrest.Matchers.containsString("laissé(s) à l'administrateur")));
        assertThat(agentRepository.existsByUsernameIgnoreCase("agent." + u + "@test.local")).isTrue();
        assertThat(agentRepository.existsByUsernameIgnoreCase("chef." + u + "@test.local")).isTrue();
        assertThat(agentRepository.existsByUsernameIgnoreCase("admin." + u + "@test.local")).isFalse();

        // Supprimer un compte reste réservé à l'administrateur.
        Agent cible = agentRepository.findByUsername("agent." + u + "@test.local").orElseThrow();
        mvc.perform(post("/dashboard/agents/" + cible.getId() + "/delete").with(csrf()).with(rhUser))
                .andExpect(status().isForbidden());
        // Les autres rôles sans droit sur le personnel n'importent rien.
        mvc.perform(post("/dashboard/agents/create-all").with(csrf()).with(user("dg@test.local").roles("DIRECTION_GENERALE")))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrCreatesFieldAccountOutsideStaffFile() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 6);
        Agent rh = agentRepository.save(new Agent(UUID.randomUUID(), "rh2." + u + "@test.local", "x", "RH " + u, AgentRole.GESTIONNAIRE_RH));
        var rhUser = user(rh.getUsername()).roles("GESTIONNAIRE_RH");

        // Personne absente de la liste : le RH crée quand même son compte de terrain.
        mvc.perform(post("/dashboard/agents/hors-fichier").param("fullName", "Recrue " + u)
                        .param("username", "recrue." + u + "@test.local").param("role", "AGENT")
                        .with(csrf()).with(rhUser))
                .andExpect(redirectedUrl("/dashboard/personnel/import"))
                .andExpect(flash().attribute("success", org.hamcrest.Matchers.containsString("hors fichier")));
        assertThat(agentRepository.existsByUsernameIgnoreCase("recrue." + u + "@test.local")).isTrue();

        // Jamais un compte réservé à l'administrateur.
        mvc.perform(post("/dashboard/agents/hors-fichier").param("fullName", "Pirate " + u)
                        .param("username", "pirate2." + u + "@test.local").param("role", "ADMIN")
                        .with(csrf()).with(rhUser))
                .andExpect(flash().attribute("error", org.hamcrest.Matchers.containsString("réservé à l'administrateur")));
        assertThat(agentRepository.existsByUsernameIgnoreCase("pirate2." + u + "@test.local")).isFalse();

        // Un autre super admin (non principal) ou un superviseur : refusé.
        mvc.perform(post("/dashboard/agents/hors-fichier").param("fullName", "X " + u).param("role", "AGENT")
                        .with(csrf()).with(user("dg@test.local").roles("DIRECTION_GENERALE")))
                .andExpect(status().isForbidden());
    }
}
