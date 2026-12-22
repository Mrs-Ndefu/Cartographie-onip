package com.onip.facm01.contrat;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.campagne.CampagneMembreRepository;
import com.onip.facm01.campagne.CampagneService;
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

// Contrats et affectations : règles (campagne, chevauchement, ordre de mission, rémunération),
// résiliation et renouvellement, ajout à l'équipe, anomalies, droits d'accès par rôle.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ContratTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ContratService service;
    @Autowired
    PersonnelService personnel;
    @Autowired
    CampagneService campagnes;
    @Autowired
    CampagneMembreRepository membres;
    @Autowired
    AgentRepository agentRepository;

    private static final LocalDate DEBUT = LocalDate.now().minusDays(5);

    private static String u() {
        return UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    private Campagne campagne() {
        return campagnes.creer(new CampagneService.Formulaire("Contrats " + u(), null, DEBUT, DEBUT.plusDays(60),
                BigDecimal.ZERO, List.of()), "t");
    }

    private Dossier dossier(TypePersonnel type, Agent compte) {
        PersonnelService.Formulaire v = PersonnelService.Formulaire.vide();
        Dossier d = personnel.creer(new PersonnelService.Formulaire(type == TypePersonnel.AGENT_ONIP ? "ONIP-X" + u() : null,
                "CONTRAT" + u(), null, "Test", "M", null, null, null, null, v.nationalite(), null, null, null, null, null, null,
                type, "Agent recenseur", null, null, StatutPersonnel.ACTIF, null, null, null, null, null), "t");
        if (compte != null) {
            personnel.lier(d.getId(), compte.getId(), "t");
        }
        return d;
    }

    private Agent compte(AgentRole role) {
        return agentRepository.save(new Agent(UUID.randomUUID(), "ctr." + u().toLowerCase() + "@test.local", "x", "CTR " + u(), role));
    }

    private static ContratService.Formulaire f(Dossier d, TypeContrat type, Campagne c, LocalDate debut, LocalDate fin,
                                               ModeRemuneration mode, String montant) {
        return new ContratService.Formulaire(d.getId(), type, c == null ? null : c.getId(), "Agent recenseur", null, debut, fin,
                mode, montant == null ? null : new BigDecimal(montant), "CDF", null);
    }

    @Test
    void rules() {
        Campagne c = campagne();
        Agent compte = compte(AgentRole.AGENT);
        Dossier recrue = dossier(TypePersonnel.RECRUE_CAMPAGNE, compte);
        Dossier onip = dossier(TypePersonnel.AGENT_ONIP, null);

        assertThatThrownBy(() -> service.creer(f(recrue, TypeContrat.ORDRE_MISSION, c, DEBUT, DEBUT.plusDays(10), null, null), "t"))
                .hasMessageContaining("réservé aux agents de l'ONIP");
        assertThatThrownBy(() -> service.creer(f(recrue, TypeContrat.CONTRAT_CAMPAGNE, c, DEBUT.minusDays(1), DEBUT.plusDays(10), ModeRemuneration.JOURNALIER, "10000"), "t"))
                .hasMessageContaining("avant la campagne");
        assertThatThrownBy(() -> service.creer(f(recrue, TypeContrat.CONTRAT_CAMPAGNE, c, DEBUT, DEBUT.plusDays(61), ModeRemuneration.JOURNALIER, "10000"), "t"))
                .hasMessageContaining("après la campagne");
        assertThatThrownBy(() -> service.creer(f(recrue, TypeContrat.CONTRAT_CAMPAGNE, c, DEBUT, DEBUT.plusDays(10), ModeRemuneration.JOURNALIER, null), "t"))
                .hasMessageContaining("montant");
        assertThatThrownBy(() -> service.creer(f(recrue, TypeContrat.CONTRAT_CAMPAGNE, null, DEBUT, DEBUT.plusDays(10), ModeRemuneration.JOURNALIER, "10000"), "t"))
                .hasMessageContaining("campagne");

        // Contrat valide : le compte de la personne rejoint l'équipe de la campagne.
        ContratService.Creation r = service.creer(f(recrue, TypeContrat.CONTRAT_CAMPAGNE, c, DEBUT, DEBUT.plusDays(30), ModeRemuneration.RENDEMENT, "500"), "t");
        assertThat(r.contrat().getNumero()).matches("CTR-\\d{4}-\\d{4}");
        assertThat(r.contrat().getRemuneration()).isEqualTo("500 CDF par foyer enregistré");
        assertThat(r.contrat().statut(LocalDate.now())).isEqualTo(StatutContrat.EN_COURS);
        assertThat(membres.findByCampagne_IdAndAgent_Id(c.getId(), compte.getId())).isPresent();

        // Pas deux contrats sur la même période.
        assertThatThrownBy(() -> service.creer(f(recrue, TypeContrat.CONTRAT_CAMPAGNE, c, DEBUT.plusDays(20), DEBUT.plusDays(40), ModeRemuneration.FORFAIT, "100"), "t"))
                .hasMessageContaining("chevauche");

        // Résiliation : la période libérée peut accueillir un nouveau contrat, proposé au lendemain.
        LocalDate fin = LocalDate.now();
        service.resilier(r.contrat().getId(), fin, "Démission", "t");
        assertThat(service.get(r.contrat().getId()).statut(LocalDate.now())).isEqualTo(StatutContrat.RESILIE);
        assertThatThrownBy(() -> service.modifier(r.contrat().getId(), ContratService.Formulaire.de(r.contrat()), "t"))
                .hasMessageContaining("résilié");
        ContratService.Formulaire suite = service.renouvellement(r.contrat().getId());
        assertThat(suite.dateDebut()).isEqualTo(fin.plusDays(1));
        assertThat(service.renouveler(r.contrat().getId(), suite, "t").contrat().getRenouvelleId()).isEqualTo(r.contrat().getId());

        // L'ordre de mission d'un agent ONIP peut se passer de rémunération.
        assertThat(service.creer(f(onip, TypeContrat.ORDRE_MISSION, c, DEBUT, DEBUT.plusDays(30), null, null), "t").message())
                .contains("Pas de compte");
    }

    @Test
    void anomaliesShowMembersWithoutContract() {
        Campagne c = campagne();
        campagnes.demarrer(c.getId());
        Agent sansDossier = compte(AgentRole.AGENT);
        Agent sansContrat = compte(AgentRole.AGENT);
        dossier(TypePersonnel.RECRUE_CAMPAGNE, sansContrat);
        campagnes.ajouterMembres(c.getId(), List.of(sansDossier.getId(), sansContrat.getId()), false, "t");

        List<ContratService.Affectation> liste = service.affectations(c.getId());
        assertThat(liste).filteredOn(a -> a.compte() != null && a.compte().getId().equals(sansDossier.getId()))
                .singleElement().satisfies(a -> assertThat(a.anomalies()).anyMatch(x -> x.contains("Pas de dossier")));
        assertThat(liste).filteredOn(a -> a.compte() != null && a.compte().getId().equals(sansContrat.getId()))
                .singleElement().satisfies(a -> assertThat(a.anomalies()).anyMatch(x -> x.contains("sans contrat en cours")));
        assertThat(service.situationParCompte(c.getId())).containsEntry(sansDossier.getId(), "Pas de dossier")
                .containsEntry(sansContrat.getId(), "Sans contrat");
    }

    @Test
    void accessByRole() throws Exception {
        Campagne c = campagne();
        Dossier d = dossier(TypePersonnel.RECRUE_CAMPAGNE, null);
        Contrat contrat = service.creer(f(d, TypeContrat.CONTRAT_CAMPAGNE, c, DEBUT, DEBUT.plusDays(30), ModeRemuneration.JOURNALIER, "15000"), "t").contrat();
        String fiche = "/dashboard/contrats/" + contrat.getId();
        Agent rh = compte(AgentRole.GESTIONNAIRE_RH);

        for (String p : List.of("/dashboard/contrats", "/dashboard/contrats/new", fiche, fiche + "/edit", fiche + "/renouveler",
                fiche + "/imprimer", "/dashboard/affectations", "/dashboard/personnel/" + d.getId())) {
            mvc.perform(get(p).with(user(rh.getUsername()).roles("GESTIONNAIRE_RH"))).andExpect(status().isOk());
        }
        for (AgentRole role : List.of(AgentRole.DIRECTION_GENERALE, AgentRole.SUPER_SUPERVISEUR)) {
            Agent a = compte(role);
            for (String p : List.of("/dashboard/contrats", fiche, "/dashboard/affectations")) {
                String html = mvc.perform(get(p).with(user(a.getUsername()).roles(role.name())))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
                assertThat(html).as(role + " " + p).doesNotContain("method=\"post\"");
            }
            mvc.perform(get("/dashboard/contrats/new").with(user(a.getUsername()).roles(role.name()))).andExpect(status().isForbidden());
            mvc.perform(post(fiche + "/resilier").with(csrf()).with(user(a.getUsername()).roles(role.name()))
                    .param("date", LocalDate.now().toString()).param("motif", "x")).andExpect(status().isForbidden());
        }
        for (AgentRole role : List.of(AgentRole.SUPERVISEUR, AgentRole.CHEF_EQUIPE, AgentRole.AGENT)) {
            mvc.perform(get("/dashboard/contrats").with(user("x@test.local").roles(role.name()))).andExpect(status().isForbidden());
            mvc.perform(get("/dashboard/affectations").with(user("x@test.local").roles(role.name()))).andExpect(status().isForbidden());
        }
    }
}
