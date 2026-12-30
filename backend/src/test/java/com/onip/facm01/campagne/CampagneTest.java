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
    @Autowired
    com.onip.facm01.contrat.GrilleService grilles;
    @Autowired
    com.onip.facm01.agent.AgentService agentService;
    @Autowired
    com.onip.facm01.zone.ZoneRepository zones;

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
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("jour(s) dans sa campagne actuelle")
                .hasMessageContaining("affectation possible quand la campagne actuelle finit moins de 7 jours");
        // Une campagne qui commence après la fin de la sienne : l'affectation passe.
        LocalDate apres = a.getDateFin().plusDays(1);
        Campagne suivante = service.creer(new CampagneService.Formulaire("Suite " + UUID.randomUUID().toString().substring(0, 6), null,
                apres, apres.plusDays(10), BigDecimal.ZERO, List.of()), "test");
        assertThat(service.candidats(suivante)).extracting(Agent::getId).contains(terrain.getId());
        assertThat(service.candidats(b)).extracting(Agent::getId).doesNotContain(terrain.getId());
        assertThat(service.ajouterMembres(suivante.getId(), List.of(terrain.getId()), false, "test")).isEqualTo(1);
        service.retirerMembre(suivante.getId(), terrain.getId());

        assertThat(service.demarrer(a.getId()).getStatut()).isEqualTo(CampagneStatut.EN_COURS);
        assertThatThrownBy(() -> service.demarrer(a.getId())).isInstanceOf(IllegalArgumentException.class);
        Campagne close = service.cloturer(a.getId(), "test");
        assertThat(close.getStatut()).isEqualTo(CampagneStatut.CLOTUREE);
        assertThat(close.getDateFin()).isEqualTo(com.onip.facm01.attendance.AttendanceService.today());
        assertThatThrownBy(() -> service.ajouterMembres(a.getId(), List.of(terrain.getId()), false, "test"))
                .isInstanceOf(IllegalArgumentException.class);

        // Une fois la première clôturée, l'agent peut rejoindre la suivante.
        assertThat(service.ajouterMembres(b.getId(), List.of(terrain.getId()), false, "test")).isEqualTo(1);

        // Filtre du registre : affectés à une campagne ouverte, ou non.
        var p = org.springframework.data.domain.PageRequest.of(0, 50);
        assertThat(agentService.listAgents(terrain.getUsername(), "", "affecte", p).getContent()).extracting(Agent::getId).contains(terrain.getId());
        assertThat(agentService.listAgents(terrain.getUsername(), "", "non", p).getContent()).isEmpty();
        assertThat(agentService.listAgents(sup.getUsername(), "", "non", p).getContent()).extracting(Agent::getId).contains(sup.getId());
        assertThat(membres.agentsEnCampagne()).contains(terrain.getId()).doesNotContain(sup.getId());
    }

    @Test
    void objectifsSaisisParLUtilisateur() throws Exception {
        Agent sup = agent(AgentRole.SUPERVISEUR, null);
        Agent chef = agent(AgentRole.CHEF_EQUIPE, sup);
        Agent a1 = agent(AgentRole.AGENT, chef);
        Agent a2 = agent(AgentRole.AGENT, chef);
        LocalDate debut = LocalDate.of(2030, 3, 4); // lundi
        Campagne c = service.creer(new CampagneService.Formulaire("Objectifs " + UUID.randomUUID().toString().substring(0, 6), null,
                debut, debut.plusDays(5), null, List.of(), null, null, null, null, 25), "test");
        service.ajouterMembres(c.getId(), List.of(sup.getId()), true, "test");

        // Sans target propre : 25 pour tout le monde (superviseur, chef, 2 agents) ; 6 jours ouvrables.
        CampagneService.Resume r = service.resume(service.get(c.getId()));
        assertThat(r.objectifJourEquipe()).isEqualTo(100);
        assertThat(r.objectifTotal()).isEqualTo(600);
        assertThat(r.objectifSaisi()).isFalse();

        // Objectif propre d'un agent et du chef d'équipe, par la page (DGA Tech).
        Agent admin = agent(AgentRole.DGA_TECH, null);
        String base = "/dashboard/campagnes/" + c.getId() + "/membres/";
        mvc.perform(post(base + a1.getId() + "/objectif").param("objectif", "40").with(csrf())
                .with(user(admin.getUsername()).roles("DGA_TECH"))).andExpect(status().is3xxRedirection());
        service.fixerObjectif(c.getId(), chef.getId(), 10);
        r = service.resume(service.get(c.getId()));
        assertThat(r.objectifJourEquipe()).isEqualTo(25 + 10 + 40 + 25);
        assertThat(r.objectifTotal()).isEqualTo(100 * 6);
        CampagneService.Ligne l1 = service.tableau(service.get(c.getId())).lignes().stream()
                .filter(l -> l.agent().getId().equals(a1.getId())).findFirst().orElseThrow();
        assertThat(l1.objectif()).isEqualTo(40);
        assertThat(l1.objectifPropre()).isTrue();
        // Un chef d'équipe ne fixe pas les objectifs.
        mvc.perform(post(base + a2.getId() + "/objectif").param("objectif", "5").with(csrf())
                .with(user(chef.getUsername()).roles("CHEF_EQUIPE"))).andExpect(status().isForbidden());
        // Vide : retour à l'objectif par défaut.
        service.fixerObjectif(c.getId(), a1.getId(), null);
        assertThat(service.resume(service.get(c.getId())).objectifJourEquipe()).isEqualTo(25 + 10 + 25 + 25);
        assertThatThrownBy(() -> service.fixerObjectif(c.getId(), a1.getId(), -1)).hasMessageContaining("entre 0");

        // Objectif total saisi pour la campagne : il prime sur le calcul.
        service.modifier(c.getId(), new CampagneService.Formulaire(c.getNom(), null, debut, debut.plusDays(5), null, List.of(),
                null, null, null, 6000, 25));
        r = service.resume(service.get(c.getId()));
        assertThat(r.objectifTotal()).isEqualTo(6000);
        assertThat(r.objectifSaisi()).isTrue();
        assertThat(r.objectifCalcule()).isEqualTo(85 * 6);
        assertThatThrownBy(() -> service.modifier(c.getId(), new CampagneService.Formulaire(c.getNom(), null, debut, null, null,
                List.of(), null, null, null, -5, 25))).hasMessageContaining("négatif");
        String page = mvc.perform(get("/dashboard/campagnes/" + c.getId()).with(user(admin.getUsername()).roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("Objectif saisi pour la campagne").contains("Objectif / jour");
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

        // Le DGA Tech gère : formulaire de création et actions sur la fiche.
        Agent tech = agent(AgentRole.DGA_TECH, null);
        mvc.perform(get("/dashboard/campagnes/new").with(user(tech.getUsername()).roles("DGA_TECH"))).andExpect(status().isOk());
        String techHtml = mvc.perform(get(detail).with(user(tech.getUsername()).roles("DGA_TECH")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(techHtml).contains(c.getNom(), "method=\"post\"", "Ajouter à l'équipe");
        // L'administrateur affecte l'équipe, mais ne crée ni ne démarre la campagne, ni ne touche aux montants.
        mvc.perform(get("/dashboard/campagnes/new").with(user(admin.getUsername()).roles("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(post(detail + "/demarrer").with(csrf()).with(user(admin.getUsername()).roles("ADMIN"))).andExpect(status().isForbidden());
        String adminHtml = mvc.perform(get(detail).with(user(admin.getUsername()).roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(adminHtml).contains(c.getNom(), "lecture-seule-bandeau", "Ajouter à l'équipe");
        Agent recrue = agent(AgentRole.AGENT, null);
        mvc.perform(post(detail + "/membres").param("agents", recrue.getId().toString()).with(csrf())
                .with(user(admin.getUsername()).roles("ADMIN"))).andExpect(status().is3xxRedirection());
        assertThat(membres.findByCampagne_IdAndAgent_Id(c.getId(), recrue.getId())).isPresent();
        mvc.perform(post(detail + "/membres/" + recrue.getId() + "/retirer").with(csrf())
                .with(user(admin.getUsername()).roles("ADMIN"))).andExpect(status().is3xxRedirection());
        assertThat(membres.findByCampagne_IdAndAgent_Id(c.getId(), recrue.getId())).isEmpty();
        mvc.perform(post(detail + "/grille").param("fonction", "Agent").param("mode", "JOURNALIER").param("montant", "1000")
                .with(csrf()).with(user(admin.getUsername()).roles("ADMIN"))).andExpect(status().isForbidden());
        // Le DGA Finances et RH saisit les montants de la grille.
        Agent dga = agent(AgentRole.DGA_FINANCES, null);
        mvc.perform(post(detail + "/grille").param("fonction", "Agent").param("mode", "JOURNALIER").param("montant", "1000")
                .param("devise", "CDF").with(csrf()).with(user(dga.getUsername()).roles("DGA_FINANCES")))
                .andExpect(status().is3xxRedirection());
        assertThat(service.categories(c.getId())).contains("Agent");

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

    // Sans catégorie choisie à l'ajout, chacun prend celle de son rôle ; ajoutée plus tard à la grille, elle se remplit.
    @Test
    void categorieSelonLeRole() {
        Agent sup = agent(AgentRole.SUPERVISEUR, null);
        Agent chef = agent(AgentRole.CHEF_EQUIPE, sup);
        Agent terrain = agent(AgentRole.AGENT, chef);
        Campagne c = campagne("Catégories");
        grilles.enregistrer(c.getId(), null, "Agent recenseur", com.onip.facm01.contrat.ModeRemuneration.JOURNALIER,
                new BigDecimal("5000"), "CDF", "t");
        grilles.enregistrer(c.getId(), null, "Chef d'équipe", com.onip.facm01.contrat.ModeRemuneration.JOURNALIER,
                new BigDecimal("8000"), "CDF", "t");
        service.ajouter(c.getId(), List.of(sup.getId()), true, null, null, "t");
        assertThat(membres.findByCampagne_IdAndAgent_Id(c.getId(), terrain.getId()).orElseThrow().getCategorie()).isEqualTo("Agent recenseur");
        assertThat(membres.findByCampagne_IdAndAgent_Id(c.getId(), chef.getId()).orElseThrow().getCategorie()).isEqualTo("Chef d'équipe");
        // Pas encore de ligne « Superviseur » : nom par défaut du rôle, repris tel quel quand la ligne arrive.
        assertThat(membres.findByCampagne_IdAndAgent_Id(c.getId(), sup.getId()).orElseThrow().getCategorie()).isEqualTo("Superviseur");
        grilles.enregistrer(c.getId(), null, "Superviseur", com.onip.facm01.contrat.ModeRemuneration.FORFAIT,
                new BigDecimal("300000"), "CDF", "t");
        assertThat(membres.findByCampagne_IdAndAgent_Id(c.getId(), sup.getId()).orElseThrow().getCategorie()).isEqualTo("Superviseur");
        assertThat(com.onip.facm01.contrat.GrilleService.categoriePourRole(List.of("Chef d’Équipe"), AgentRole.CHEF_EQUIPE)).isEqualTo("Chef d’Équipe");
        assertThat(com.onip.facm01.contrat.GrilleService.categoriePourRole(List.of("CHEF-EQUIPE"), AgentRole.CHEF_EQUIPE)).isEqualTo("CHEF-EQUIPE");

        // Grille vide à l'affectation : nom par défaut, puis réaligné sur la ligne saisie sous un autre nom.
        Agent seul = agent(AgentRole.AGENT, null);
        Agent choisi = agent(AgentRole.AGENT, null);
        Campagne vide = campagne("Sans grille");
        service.ajouter(vide.getId(), List.of(seul.getId(), choisi.getId()), false, null, null, "t");
        assertThat(membres.findByCampagne_IdAndAgent_Id(vide.getId(), seul.getId()).orElseThrow().getCategorie()).isEqualTo("Agent recenseur");
        grilles.enregistrer(vide.getId(), null, "Contrôleur", com.onip.facm01.contrat.ModeRemuneration.JOURNALIER,
                new BigDecimal("6000"), "CDF", "t");
        service.fixerCategorie(vide.getId(), choisi.getId(), "Contrôleur");
        grilles.enregistrer(vide.getId(), null, "Agents", com.onip.facm01.contrat.ModeRemuneration.JOURNALIER,
                new BigDecimal("5000"), "CDF", "t");
        assertThat(membres.findByCampagne_IdAndAgent_Id(vide.getId(), seul.getId()).orElseThrow().getCategorie()).isEqualTo("Agents");
        // Un choix fait à la main ne bouge pas.
        assertThat(membres.findByCampagne_IdAndAgent_Id(vide.getId(), choisi.getId()).orElseThrow().getCategorie()).isEqualTo("Contrôleur");
    }

    // Arrivée différée : la zone change toute seule le jour de l'arrivée, pas avant.
    // Campagne déjà commencée : les jours restants se comptent depuis aujourd'hui, pas depuis son début.
    @Test
    void campagneEnCoursAccueilleQuiFinitBientot() {
        String v = UUID.randomUUID().toString().substring(0, 4);
        LocalDate auj = com.onip.facm01.attendance.AttendanceService.today();
        Agent a = agent(AgentRole.AGENT, null);
        Campagne actuelle = service.creer(new CampagneService.Formulaire("Finit " + v, null, auj.minusDays(25), auj.plusDays(1),
                BigDecimal.ZERO, List.of()), "test");
        Campagne enCours = service.creer(new CampagneService.Formulaire("En cours " + v, null, auj.minusDays(20), auj.plusDays(30),
                BigDecimal.ZERO, List.of()), "test");
        service.ajouterMembres(actuelle.getId(), List.of(a.getId()), false, "test");
        // 2 jours restants depuis aujourd'hui (28 depuis le début de la campagne en cours) : sélectionnable.
        assertThat(service.candidatsTous(enCours)).filteredOn(k -> k.agent().getId().equals(a.getId()))
                .singleElement().satisfies(k -> assertThat(k.etat()).isEqualTo("BIENTOT"));
        assertThat(service.ajouterMembres(enCours.getId(), List.of(a.getId()), false, "test")).isEqualTo(1);
        assertThat(membres.findByCampagne_IdAndAgent_Id(enCours.getId(), a.getId()).orElseThrow().getDateArrivee())
                .isEqualTo(auj.plusDays(2));
    }

    @Test
    void zoneChangeeAutomatiquementALArrivee() {
        String v = UUID.randomUUID().toString().substring(0, 3);
        var ancienne = zones.save(new com.onip.facm01.zone.Zone(UUID.randomUUID(), "B1-" + v, "Kinshasa", "Kinshasa", List.of("Gombe")));
        var nouvelle = zones.save(new com.onip.facm01.zone.Zone(UUID.randomUUID(), "B2-" + v, "Kinshasa", "Kinshasa", List.of("Masina")));
        Agent a = agent(AgentRole.AGENT, null);
        a.setZone(ancienne);
        agentRepository.save(a);
        LocalDate debut = LocalDate.now().plusDays(40);
        Campagne avant = service.creer(new CampagneService.Formulaire("Avant " + v, null, debut.minusDays(10), debut.plusDays(2),
                BigDecimal.ZERO, List.of(ancienne.getId())), "test");
        Campagne apres = service.creer(new CampagneService.Formulaire("Après " + v, null, debut, debut.plusDays(20),
                BigDecimal.ZERO, List.of(nouvelle.getId())), "test");
        service.ajouterMembres(avant.getId(), List.of(a.getId()), false, "test");
        service.ajouterMembres(apres.getId(), List.of(a.getId()), false, "test");
        // Encore dans l'ancienne zone jusqu'à son arrivée.
        assertThat(agentRepository.findById(a.getId()).orElseThrow().getZone().getId()).isEqualTo(ancienne.getId());
        assertThat(service.appliquerArrivees(debut.plusDays(2))).isZero();
        assertThat(agentRepository.findById(a.getId()).orElseThrow().getZone().getId()).isEqualTo(ancienne.getId());
        // Le jour de l'arrivée : nouvelle zone, une seule fois.
        assertThat(service.appliquerArrivees(debut.plusDays(3))).isEqualTo(1);
        assertThat(agentRepository.findById(a.getId()).orElseThrow().getZone().getId()).isEqualTo(nouvelle.getId());
        assertThat(service.appliquerArrivees(debut.plusDays(4))).isZero();
        assertThat(membres.findByCampagne_IdAndAgent_Id(apres.getId(), a.getId()).orElseThrow().getZoneArrivee()).isNull();
    }

    // Zone de l'équipe choisie depuis la fiche campagne, parmi les zones de la campagne.
    @Test
    void teamZonesAreChosenAmongCampaignZones() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 4);
        String v = u.substring(0, 3);
        var z1 = zones.save(new com.onip.facm01.zone.Zone(UUID.randomUUID(), "A1-" + v, "Kinshasa", "Kinshasa", List.of("Gombe"), List.of("Q1", "Q2")));
        var z2 = zones.save(new com.onip.facm01.zone.Zone(UUID.randomUUID(), "A2-" + v, "Kinshasa", "Kinshasa", List.of("Lemba")));
        var dehors = zones.save(new com.onip.facm01.zone.Zone(UUID.randomUUID(), "AX-" + v, "Kinshasa", "Kinshasa", List.of("Masina")));
        Agent sup = agent(AgentRole.SUPERVISEUR, null);
        sup.setSupervisedZones(List.of(dehors, z2));
        agentRepository.save(sup);
        Agent chef = agent(AgentRole.CHEF_EQUIPE, sup);
        chef.setZone(z2);
        agentRepository.save(chef);
        Agent terrain = agent(AgentRole.AGENT, chef);
        terrain.setZone(z2);
        terrain.setAssignedTerritory(List.of("LEMBA"), List.of());
        agentRepository.save(terrain);
        // Même équipe, mais affecté à une zone hors campagne : ni proposé, ni ajouté avec l'équipe.
        Agent ailleurs = agent(AgentRole.AGENT, chef);
        ailleurs.setZone(dehors);
        agentRepository.save(ailleurs);
        Agent horsEquipe = agent(AgentRole.AGENT, null);
        Campagne c = service.creer(new CampagneService.Formulaire("Zones " + u, null, LocalDate.now(), LocalDate.now().plusDays(30),
                BigDecimal.ZERO, List.of(z1.getId(), z2.getId())), "test");
        // Toutes les zones sont proposées (non affectés à une campagne).
        assertThat(service.candidats(c)).extracting(Agent::getId)
                .contains(sup.getId(), chef.getId(), terrain.getId(), ailleurs.getId(), horsEquipe.getId());
        assertThat(service.candidatsTous(c)).filteredOn(k -> k.agent().getId().equals(horsEquipe.getId()))
                .singleElement().satisfies(k -> assertThat(k.etat()).isEqualTo("NON_AFFECTE"));
        // Équipe d'un superviseur déjà dans les zones de la campagne : son membre d'une autre zone reste.
        service.ajouterMembres(c.getId(), List.of(sup.getId()), true, "test");
        assertThat(membres.findByCampagne_Id(c.getId())).extracting(m -> m.getAgent().getId())
                .contains(sup.getId(), chef.getId(), terrain.getId()).doesNotContain(ailleurs.getId());
        // Ajouté seul depuis une autre zone : la zone d'arrivée est demandée (deux zones), puis appliquée.
        assertThatThrownBy(() -> service.ajouterMembres(c.getId(), List.of(ailleurs.getId()), false, "test"))
                .hasMessageContaining("Choisissez la zone");
        service.ajouter(c.getId(), List.of(ailleurs.getId()), false, null, z1.getId(), "test");
        assertThat(agentRepository.findById(ailleurs.getId()).orElseThrow().getZone().getId()).isEqualTo(z1.getId());

        // Toute l'équipe dans la zone 1 : le superviseur garde sa zone hors campagne, le territoire repart sur toute la zone.
        assertThat(service.affecterZoneEquipe(c.getId(), sup.getId(), z1.getId())).isEqualTo(3);
        Agent s2 = agentRepository.findById(sup.getId()).orElseThrow();
        assertThat(s2.supervisesZone(z1.getId()) && s2.supervisesZone(dehors.getId())).isTrue();
        Agent c2 = agentRepository.findById(chef.getId()).orElseThrow();
        assertThat(c2.getZone().getId()).isEqualTo(z1.getId());
        Agent t2 = agentRepository.findById(terrain.getId()).orElseThrow();
        assertThat(t2.getZone().getId()).isEqualTo(z1.getId());
        assertThat(t2.getAssignedCommunes()).isEmpty();
        assertThat(service.affecterZoneEquipe(c.getId(), sup.getId(), z1.getId())).isZero();

        // Une personne seule, par la fiche (DGA Tech).
        String base = "/dashboard/campagnes/" + c.getId();
        mvc.perform(post(base + "/membres/" + terrain.getId() + "/zone").param("zoneId", z2.getId().toString())
                .with(csrf()).with(user("tech@test.local").roles("DGA_TECH"))).andExpect(status().is3xxRedirection());
        assertThat(agentRepository.findById(terrain.getId()).orElseThrow().getZone().getId()).isEqualTo(z2.getId());

        // Refusés : zone hors campagne, personne hors équipe, superviseur (lecture seule sur la fiche).
        assertThatThrownBy(() -> service.affecterZone(c.getId(), terrain.getId(), dehors.getId())).hasMessageContaining("pas une zone de la campagne");
        assertThatThrownBy(() -> service.affecterZone(c.getId(), horsEquipe.getId(), z1.getId())).hasMessageContaining("ne fait pas partie");
        mvc.perform(post(base + "/equipes/zone").param("superviseurId", sup.getId().toString()).param("zoneId", z2.getId().toString())
                .with(csrf()).with(user(sup.getUsername()).roles("SUPERVISEUR"))).andExpect(status().isForbidden());

        // La fiche montre le choix de zone au DGA Tech (l'administrateur consulte seulement).
        Agent tech = agent(AgentRole.DGA_TECH, null);
        String html = mvc.perform(get(base).with(user(tech.getUsername()).roles("DGA_TECH")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("/equipes/zone", "/membres/" + terrain.getId() + "/zone", "A1-" + v);
        // Bloc « Zones de la campagne » : quartiers prévus et encadrement par zone.
        assertThat(html).contains("Zones de la campagne", "Q1", "Q2", "quartier(s) couvert(s)", sup.getFullName());
        assertThat(service.zonesCampagne(service.get(c.getId()))).hasSize(2)
                .anySatisfy(zc -> assertThat(zc.restants()).containsExactly("Q1", "Q2"));
    }
}
