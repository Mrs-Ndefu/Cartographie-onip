package com.onip.facm01.acces;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.notification.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Demande d'accès aux montants : l'administrateur demande avec un commentaire, le DGA Tech et la DGA
// Finances et RH sont notifiés ; approuvée, il voit les chiffres ; rejetée, il est prévenu ; retirée,
// les montants lui sont de nouveau réservés.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccesChiffresTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    AgentRepository agents;
    @Autowired
    NotificationService notifications;
    @Autowired
    DemandeAccesChiffresRepository demandes;

    private Agent compte(AgentRole r) {
        return agents.save(new Agent(UUID.randomUUID(), r.name().toLowerCase() + "." + UUID.randomUUID() + "@test.local", "x", "Compte " + r, r));
    }

    private static RequestPostProcessor as(Agent a) {
        return user(a.getUsername()).roles(a.getRole().name());
    }

    private String page(String url, Agent a) throws Exception {
        return mvc.perform(get(url).with(as(a))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void demandeApprouveeRejeteeEtRetiree() throws Exception {
        Agent admin = compte(AgentRole.ADMIN);
        Agent tech = compte(AgentRole.DGA_TECH);
        Agent dga = compte(AgentRole.DGA_FINANCES);
        Agent dg = compte(AgentRole.DIRECTION_GENERALE);

        // Sans accès : paie interdite, bouton de demande sur les contrats.
        mvc.perform(get("/dashboard/paie").with(as(admin))).andExpect(status().isForbidden());
        assertThat(page("/dashboard/contrats", admin)).contains("Demander l'accès aux montants");

        // Commentaire obligatoire.
        mvc.perform(post("/dashboard/acces-chiffres/demande").with(as(admin)).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(demandes.existsByAgentIdAndStatut(admin.getId(), DemandeAccesChiffres.Statut.EN_ATTENTE)).isFalse();
        mvc.perform(post("/dashboard/acces-chiffres/demande").param("commentaire", "Saisir les salaires des nouveaux agents")
                .param("retour", "/dashboard/contrats").with(as(admin)).with(csrf())).andExpect(status().is3xxRedirection());
        DemandeAccesChiffres d = demandes.findFirstByAgentIdOrderByDemandeLeDesc(admin.getId()).orElseThrow();
        assertThat(d.getStatut()).isEqualTo(DemandeAccesChiffres.Statut.EN_ATTENTE);
        // DGA Tech et DGA Finances notifiés avec le commentaire ; pas la Direction générale.
        for (Agent x : new Agent[]{tech, dga}) {
            assertThat(notifications.nonLues(x.getId())).anyMatch(n -> n.getTitre().contains("Demande d'accès aux montants")
                    && n.getMessage().contains("Saisir les salaires") && "/dashboard/acces-chiffres".equals(n.getLien()));
        }
        assertThat(notifications.nonLues(dg.getId())).noneMatch(n -> n.getTitre().contains("Demande d'accès"));
        assertThat(page("/dashboard/contrats", admin)).contains("en attente de la réponse");

        // Le demandeur, la Direction générale ne décident pas.
        mvc.perform(post("/dashboard/acces-chiffres/" + d.getId() + "/approuver").with(as(admin)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/dashboard/acces-chiffres/" + d.getId() + "/approuver").with(as(dg)).with(csrf())).andExpect(status().isForbidden());

        // Approuvée par la DGA Finances : le demandeur est notifié, voit la paie et les montants, peut saisir le salaire.
        assertThat(page("/dashboard/acces-chiffres", dga)).contains("Saisir les salaires").contains("/approuver");
        mvc.perform(post("/dashboard/acces-chiffres/" + d.getId() + "/approuver").param("reponse", "Accordé")
                .with(as(dga)).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(notifications.nonLues(admin.getId())).anyMatch(n -> n.getTitre().contains("approuvée") && n.getMessage().contains("Accordé"));
        mvc.perform(get("/dashboard/paie").with(as(admin))).andExpect(status().isOk());
        assertThat(page("/dashboard/contrats", admin)).doesNotContain("Demander l'accès aux montants");

        // Retrait par le DGA Tech : montants de nouveau réservés.
        mvc.perform(post("/dashboard/acces-chiffres/" + d.getId() + "/retirer").with(as(tech)).with(csrf())).andExpect(status().is3xxRedirection());
        mvc.perform(get("/dashboard/paie").with(as(admin))).andExpect(status().isForbidden());

        // Nouvelle demande, rejetée : « Votre demande a été rejetée ».
        mvc.perform(post("/dashboard/acces-chiffres/demande").param("commentaire", "Encore besoin").with(as(admin)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        DemandeAccesChiffres d2 = demandes.findFirstByAgentIdOrderByDemandeLeDesc(admin.getId()).orElseThrow();
        mvc.perform(post("/dashboard/acces-chiffres/" + d2.getId() + "/rejeter").param("reponse", "Pas nécessaire")
                .with(as(tech)).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(notifications.nonLues(admin.getId())).anyMatch(n -> n.getTitre().equals("Votre demande a été rejetée")
                && n.getMessage().contains("Pas nécessaire"));
        assertThat(page("/dashboard/contrats", admin)).contains("Votre demande a été rejetée");
        mvc.perform(get("/dashboard/paie").with(as(admin))).andExpect(status().isForbidden());
    }
}
