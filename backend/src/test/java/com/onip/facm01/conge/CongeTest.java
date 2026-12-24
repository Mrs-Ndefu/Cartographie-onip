package com.onip.facm01.conge;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.personnel.Dossier;
import com.onip.facm01.personnel.PersonnelService;
import com.onip.facm01.personnel.StatutPersonnel;
import com.onip.facm01.personnel.TypePersonnel;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Congés et permissions : règles (dates, chevauchement, refus motivé), saisie par les RH, lecture seule
// pour la Direction générale, refus pour les superviseurs.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CongeTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    CongeService service;
    @Autowired
    PersonnelService personnel;
    @Autowired
    AgentRepository agentRepository;

    private static String u() {
        return UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    private Agent compte(AgentRole role) {
        return agentRepository.save(new Agent(UUID.randomUUID(), "conge." + u().toLowerCase() + "@test.local", "x", "CONGE " + u(), role));
    }

    private Dossier dossier() {
        PersonnelService.Formulaire v = PersonnelService.Formulaire.vide();
        return personnel.creer(new PersonnelService.Formulaire(null, "CONGE" + u(), null, "Test", "M", null, null, null, null,
                v.nationalite(), null, null, null, null, null, null, TypePersonnel.RECRUE_CAMPAGNE, "Agent recenseur", null, null,
                StatutPersonnel.ACTIF, null, null, null, null, null), "t");
    }

    @Test
    void reglesEtDroits() throws Exception {
        Dossier d = dossier();
        LocalDate lundi = LocalDate.of(2026, 12, 7);
        assertThatThrownBy(() -> service.creer(d.getId(), TypeConge.MALADIE, lundi, lundi.minusDays(1), null, null, "t"))
                .hasMessageContaining("avant la date de début");
        Conge c = service.creer(d.getId(), TypeConge.MALADIE, lundi, lundi.plusDays(6), null, "Certificat", "t");
        assertThat(c.isPaye()).isTrue();
        assertThat(c.getJoursOuvrables()).isEqualTo(6); // lundi → dimanche : six jours ouvrables
        assertThatThrownBy(() -> service.creer(d.getId(), TypeConge.PERMISSION, lundi.plusDays(3), lundi.plusDays(3), null, null, "t"))
                .hasMessageContaining("Chevauche");
        assertThatThrownBy(() -> service.decider(c.getId(), false, " ", "t")).hasMessageContaining("motif");
        service.decider(c.getId(), true, null, "t");
        assertThatThrownBy(() -> service.decider(c.getId(), false, "x", "t")).hasMessageContaining("déjà été traité");
        assertThat(service.creer(d.getId(), TypeConge.PERMISSION, lundi.plusDays(8), lundi.plusDays(8), null, null, "t").isPaye()).isFalse();

        Agent rh = compte(AgentRole.GESTIONNAIRE_RH);
        Agent dg = compte(AgentRole.DIRECTION_GENERALE);
        Agent sup = compte(AgentRole.SUPERVISEUR);
        mvc.perform(post("/dashboard/conges").param("dossierId", d.getId().toString()).param("type", "CONGE_ANNUEL")
                        .param("debut", "2026-12-21").param("fin", "2026-12-24").param("approuver", "true")
                        .with(csrf()).with(user(rh.getUsername()).roles("GESTIONNAIRE_RH")))
                .andExpect(status().is3xxRedirection());
        assertThat(service.deDossier(d.getId())).anyMatch(x -> x.getType() == TypeConge.CONGE_ANNUEL && x.getStatut() == StatutConge.APPROUVE);

        // Direction générale : voit les congés (sans lien vers les dossiers), pas le dossier lui-même.
        String congesDg = mvc.perform(get("/dashboard/conges").with(user(dg.getUsername()).roles("DIRECTION_GENERALE"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(congesDg).contains("Congé annuel").doesNotContain("method=\"post\"", "/dashboard/personnel/" + d.getId());
        mvc.perform(get("/dashboard/personnel/" + d.getId()).with(user(dg.getUsername()).roles("DIRECTION_GENERALE")))
                .andExpect(status().isForbidden());
        assertThat(mvc.perform(get("/dashboard/personnel/" + d.getId()).with(user(rh.getUsername()).roles("GESTIONNAIRE_RH")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("/dashboard/conges/").contains("Enregistrer le profil de paie");
        mvc.perform(post("/dashboard/conges").param("dossierId", d.getId().toString()).with(csrf())
                .with(user(dg.getUsername()).roles("DIRECTION_GENERALE"))).andExpect(status().isForbidden());
        mvc.perform(get("/dashboard/conges").with(user(sup.getUsername()).roles("SUPERVISEUR"))).andExpect(status().isForbidden());
    }
}
