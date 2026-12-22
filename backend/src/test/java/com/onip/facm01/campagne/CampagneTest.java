package com.onip.facm01.campagne;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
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

// Campagnes d'adressage : règles de gestion (cycle de vie, une seule campagne ouverte par agent,
// ajout d'une équipe entière) et droits d'accès par rôle.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CampagneTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    CampagneService service;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    CampagneMembreRepository membres;

    private Agent agent(AgentRole role, Agent superviseur) {
        String login = "camp." + role.name().toLowerCase() + "." + UUID.randomUUID().toString().substring(0, 8) + "@test.local";
        Agent a = new Agent(UUID.randomUUID(), login, "x", "CAMP " + role.name(), role);
        a.setSuperviseur(superviseur);
        return agentRepository.save(a);
    }

    private Campagne campagne(String nom) {
        return service.creer(new CampagneService.Formulaire(nom + " " + UUID.randomUUID().toString().substring(0, 6), null,
                LocalDate.now(), LocalDate.now().plusDays(30), BigDecimal.ZERO, List.of()), "test");
    }

    @Test
    void lifecycleAndOneOpenCampaignPerAgent() {
        Agent sup = agent(AgentRole.SUPERVISEUR, null);
        Agent chef = agent(AgentRole.CHEF_EQUIPE, sup);
        Agent terrain = agent(AgentRole.AGENT, chef);

        Campagne a = campagne("A");
        assertThat(a.getStatut()).isEqualTo(CampagneStatut.PREPARATION);
        // Le superviseur avec son équipe : 3 personnes.
        assertThat(service.ajouterMembres(a.getId(), List.of(sup.getId()), true, "test")).isEqualTo(3);

        // Un agent déjà dans une campagne ouverte ne peut pas entrer dans une autre.
        Campagne b = campagne("B");
        assertThatThrownBy(() -> service.ajouterMembres(b.getId(), List.of(terrain.getId()), false, "test"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Déjà dans une autre campagne");

        assertThat(service.demarrer(a.getId()).getStatut()).isEqualTo(CampagneStatut.EN_COURS);
        assertThatThrownBy(() -> service.demarrer(a.getId())).isInstanceOf(IllegalArgumentException.class);
        Campagne close = service.cloturer(a.getId(), "test");
        assertThat(close.getStatut()).isEqualTo(CampagneStatut.CLOTUREE);
        assertThat(close.getDateFin()).isEqualTo(LocalDate.now());
        assertThatThrownBy(() -> service.ajouterMembres(a.getId(), List.of(terrain.getId()), false, "test"))
                .isInstanceOf(IllegalArgumentException.class);

        // Une fois la première clôturée, l'agent peut rejoindre la suivante.
        assertThat(service.ajouterMembres(b.getId(), List.of(terrain.getId()), false, "test")).isEqualTo(1);
    }

    @Test
    void aTeamComesWithItsSupervisor() {
        Agent sup = agent(AgentRole.SUPERVISEUR, null);
        Agent chef1 = agent(AgentRole.CHEF_EQUIPE, sup);
        Agent chef2 = agent(AgentRole.CHEF_EQUIPE, sup);
        Agent a1 = agent(AgentRole.AGENT, chef1);
        Agent a2 = agent(AgentRole.AGENT, chef2);

        // L'équipe du chef 1 : le chef, son agent et leur superviseur (pas l'autre équipe).
        Campagne c = campagne("Équipe");
        CampagneService.Ajout r = service.ajouter(c.getId(), List.of(chef1.getId()), true, "test");
        assertThat(r.ajoutes()).isEqualTo(3);
        assertThat(r.superviseursIgnores()).isEmpty();
        assertThat(membres.findByCampagne_IdAndAgent_Id(c.getId(), sup.getId())).isPresent();
        assertThat(membres.findByCampagne_IdAndAgent_Id(c.getId(), a1.getId())).isPresent();
        assertThat(membres.findByCampagne_IdAndAgent_Id(c.getId(), a2.getId())).isEmpty();
        // Tableau de la campagne : une équipe par superviseur, dans l'ordre superviseur → chef → agents.
        List<CampagneService.Groupe> groupes = service.tableau(service.get(c.getId())).groupes();
        assertThat(groupes).singleElement().satisfies(g -> {
            assertThat(g.superviseurNom()).isEqualTo(sup.getFullName());
            assertThat(g.superviseurMembre()).isTrue();
            assertThat(g.lignes()).extracting(l -> l.agent().getId()).containsExactly(sup.getId(), chef1.getId(), a1.getId());
        });
        // Sans « équipes », seul le chef choisi entre.
        Campagne seul = campagne("Seul");
        assertThat(service.ajouter(seul.getId(), List.of(chef2.getId()), false, "test").ajoutes()).isEqualTo(1);
        assertThat(membres.findByCampagne_IdAndAgent_Id(seul.getId(), sup.getId())).isEmpty();

        // Superviseur déjà pris par une autre campagne ouverte : l'équipe entre quand même, il est signalé.
        Agent chef3 = agent(AgentRole.CHEF_EQUIPE, sup);
        agent(AgentRole.AGENT, chef3);
        Campagne autre = campagne("Autre");
        CampagneService.Ajout r2 = service.ajouter(autre.getId(), List.of(chef3.getId()), true, "test");
        assertThat(r2.ajoutes()).isEqualTo(2);
        assertThat(r2.superviseursIgnores()).singleElement().asString().contains(sup.getFullName()).contains(c.getNom());
    }

    @Test
    void invalidFormsAreRejected() {
        assertThatThrownBy(() -> service.creer(new CampagneService.Formulaire(" ", null, LocalDate.now(), null, null, List.of()), "t"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.creer(new CampagneService.Formulaire("X", null, LocalDate.now(),
                LocalDate.now().minusDays(1), null, List.of()), "t")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.creer(new CampagneService.Formulaire("X", null, LocalDate.now(), null,
                new BigDecimal("-1"), List.of()), "t")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void accessByRole() throws Exception {
        Agent sup = agent(AgentRole.SUPERVISEUR, null);
        Agent autreSup = agent(AgentRole.SUPERVISEUR, null);
        Agent dg = agent(AgentRole.DIRECTION_GENERALE, null);
        Agent admin = agent(AgentRole.ADMIN, null);
        Campagne c = campagne("Accès");
        service.ajouterMembres(c.getId(), List.of(sup.getId()), false, "test");
        String detail = "/dashboard/campagnes/" + c.getId();

        // L'administrateur gère : formulaire de création et actions sur la fiche.
        mvc.perform(get("/dashboard/campagnes/new").with(user(admin.getUsername()).roles("ADMIN"))).andExpect(status().isOk());
        String adminHtml = mvc.perform(get(detail).with(user(admin.getUsername()).roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(adminHtml).contains(c.getNom(), "method=\"post\"");

        // Le superviseur membre la consulte sans pouvoir la modifier.
        String supHtml = mvc.perform(get(detail).with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(supHtml).contains(c.getNom()).doesNotContain("method=\"post\"");
        // Membre d'une seule campagne : l'accueil et la liste la lisent hors transaction.
        mvc.perform(get("/dashboard/accueil").with(user(sup.getUsername()).roles("SUPERVISEUR"))).andExpect(status().isOk());
        assertThat(mvc.perform(get("/dashboard/campagnes").with(user(sup.getUsername()).roles("SUPERVISEUR"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains(c.getNom());
        mvc.perform(post(detail + "/demarrer").with(csrf()).with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/dashboard/campagnes/new").with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andExpect(status().isForbidden());

        // Un superviseur d'une autre campagne ne la voit pas.
        mvc.perform(get(detail).with(user(autreSup.getUsername()).roles("SUPERVISEUR"))).andExpect(status().isNotFound());
        String autreListe = mvc.perform(get("/dashboard/campagnes").with(user(autreSup.getUsername()).roles("SUPERVISEUR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(autreListe).doesNotContain(c.getNom());

        // La direction générale voit tout, en lecture seule.
        String dgHtml = mvc.perform(get(detail).with(user(dg.getUsername()).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(dgHtml).doesNotContain("method=\"post\"");
        String dgListe = mvc.perform(get("/dashboard/campagnes").with(user(dg.getUsername()).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(dgListe).contains(c.getNom()).doesNotContain("method=\"post\"");

        // L'agent de terrain n'a pas accès au tableau de bord.
        mvc.perform(get("/dashboard/campagnes").with(user("agent@test.local").roles("AGENT"))).andExpect(status().isForbidden());
    }
}
