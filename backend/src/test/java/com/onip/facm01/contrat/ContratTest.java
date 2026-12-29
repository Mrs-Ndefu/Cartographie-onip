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
    @Autowired
    GrilleService grille;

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
                mode, montant == null ? null : new BigDecimal(montant), "CDF", null, null, null);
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
        // Montant et campagne facultatifs : les membres d'une campagne sont payés selon la grille et leur catégorie.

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
        // Son grade (liste ONIP ou saisi) est gardé, espaces normalisés.
        ContratService.Formulaire om = f(onip, TypeContrat.ORDRE_MISSION, c, DEBUT, DEBUT.plusDays(30), null, null);
        om = new ContratService.Formulaire(om.dossierId(), om.type(), om.campagneId(), om.fonction(), om.lieuAffectation(),
                om.dateDebut(), om.dateFin(), om.modeRemuneration(), om.montant(), om.devise(), om.conditions(), om.motifDerogation(),
                "  Chef  de service ");
        ContratService.Creation mission = service.creer(om, "t");
        assertThat(mission.message()).contains("Pas de compte");
        assertThat(mission.contrat().getGrade()).isEqualTo("Chef de service");
        assertThat(ContratService.Formulaire.de(mission.contrat()).grade()).isEqualTo("Chef de service");
        // Un contrat de campagne ne garde pas de grade.
        assertThat(r.contrat().getGrade()).isNull();
    }

    @Test
    void contratEnregistreMemeSiLEquipeRefuseLaPersonne() {
        // Le compte est déjà dans l'équipe d'une autre campagne ouverte : le second contrat est
        // enregistré quand même (avec un avertissement), sans erreur de transaction.
        Agent a = compte(AgentRole.AGENT);
        Dossier d = dossier(TypePersonnel.RECRUE_CAMPAGNE, a);
        Campagne c1 = campagne(), c2 = campagne();
        service.creer(f(d, TypeContrat.CONTRAT_CAMPAGNE, c1, DEBUT, DEBUT.plusDays(9), ModeRemuneration.JOURNALIER, "1000"), "t");
        ContratService.Creation r = service.creer(f(d, TypeContrat.CONTRAT_CAMPAGNE, c2, DEBUT.plusDays(20), DEBUT.plusDays(30),
                ModeRemuneration.JOURNALIER, "1000"), "t");
        assertThat(r.message()).contains("Pas ajouté(e) à l'équipe");
        assertThat(service.get(r.contrat().getId()).getCampagne().getId()).isEqualTo(c2.getId());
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
        // Direction générale : pas de partie ressources humaines (contrats, affectations).
        Agent dgRh = compte(AgentRole.DIRECTION_GENERALE);
        for (String p : List.of("/dashboard/contrats", fiche, fiche + "/imprimer", "/dashboard/affectations")) {
            mvc.perform(get(p).with(user(dgRh.getUsername()).roles("DIRECTION_GENERALE"))).andExpect(status().isForbidden());
        }
        // DGA Finances et RH (rôle fusionné) : gère les contrats comme les RH.
        Agent dgaRh = compte(AgentRole.DGA_FINANCES);
        for (String p : List.of("/dashboard/contrats", fiche, "/dashboard/affectations", "/dashboard/contrats/new")) {
            mvc.perform(get(p).with(user(dgaRh.getUsername()).roles("DGA_FINANCES"))).andExpect(status().isOk());
        }
        // DGA Tech : contrats et affectations en lecture seule (ni saisie, ni modification).
        Agent techRh = compte(AgentRole.DGA_TECH);
        for (String p : List.of("/dashboard/contrats", fiche, "/dashboard/affectations")) {
            String html = mvc.perform(get(p).with(user(techRh.getUsername()).roles("DGA_TECH"))).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            assertThat(html).as(p).doesNotContain("/dashboard/contrats/new").doesNotContain("/edit\"").doesNotContain("/renouveler");
        }
        mvc.perform(get("/dashboard/contrats/new").with(user(techRh.getUsername()).roles("DGA_TECH"))).andExpect(status().isForbidden());
        mvc.perform(post("/dashboard/contrats").with(user(techRh.getUsername()).roles("DGA_TECH")).with(csrf())).andExpect(status().isForbidden());
        for (AgentRole role : List.of(AgentRole.SUPERVISEUR, AgentRole.CHEF_EQUIPE, AgentRole.AGENT)) {
            mvc.perform(get("/dashboard/contrats").with(user("x@test.local").roles(role.name()))).andExpect(status().isForbidden());
            mvc.perform(get("/dashboard/affectations").with(user("x@test.local").roles(role.name()))).andExpect(status().isForbidden());
        }
    }

    private static ContratService.Formulaire g(Dossier d, Campagne c, LocalDate debut, String fonction,
                                               ModeRemuneration mode, String montant, String motif) {
        return new ContratService.Formulaire(d.getId(), TypeContrat.CONTRAT_CAMPAGNE, c.getId(), fonction, null, debut, debut.plusDays(4),
                mode, montant == null ? null : new BigDecimal(montant), "CDF", null, motif, null);
    }

    @Test
    void campaignPayGridFixesTheAmount() throws Exception {
        Campagne c = campagne();
        grille.enregistrer(c.getId(), null, "Agent recenseur", ModeRemuneration.RENDEMENT, new BigDecimal("500"), "CDF", "t");
        assertThatThrownBy(() -> grille.enregistrer(c.getId(), null, "  agent   RECENSEUR ", ModeRemuneration.JOURNALIER, new BigDecimal("1"), "CDF", "t"))
                .hasMessageContaining("déjà dans la grille");

        // Sans montant saisi : la grille s'applique (catégorie reconnue sans tenir compte de la casse).
        Contrat a = service.creer(g(dossier(TypePersonnel.RECRUE_CAMPAGNE, null), c, DEBUT, "agent recenseur", null, null, null), "t").contrat();
        assertThat(a.getFonction()).isEqualTo("Agent recenseur");
        assertThat(a.getModeRemuneration()).isEqualTo(ModeRemuneration.RENDEMENT);
        assertThat(a.getMontant()).isEqualByComparingTo("500");
        assertThat(a.getDerogation()).isNull();

        // Catégorie absente de la grille : refusé.
        Dossier hors = dossier(TypePersonnel.RECRUE_CAMPAGNE, null);
        assertThatThrownBy(() -> service.creer(g(hors, c, DEBUT, "Chauffeur", ModeRemuneration.JOURNALIER, "9000", null), "t"))
                .hasMessageContaining("n'est pas dans la grille");

        // Autre montant : motif obligatoire, puis dérogation gardée.
        Dossier derog = dossier(TypePersonnel.RECRUE_CAMPAGNE, null);
        assertThatThrownBy(() -> service.creer(g(derog, c, DEBUT, "Agent recenseur", ModeRemuneration.RENDEMENT, "700", null), "t"))
                .hasMessageContaining("motif de la dérogation");
        Contrat d = service.creer(g(derog, c, DEBUT, "Agent recenseur", ModeRemuneration.RENDEMENT, "700", "Mission spéciale"), "t").contrat();
        assertThat(d.getMontant()).isEqualByComparingTo("700");
        assertThat(d.getDerogation()).isEqualTo("Mission spéciale");

        // La grille change : les contrats existants gardent leur montant, et se modifient sans motif.
        Bareme b = grille.grille(c.getId()).get(0);
        grille.enregistrer(c.getId(), b.getId(), "Agent recenseur", ModeRemuneration.RENDEMENT, new BigDecimal("600"), "CDF", "t");
        assertThat(service.get(a.getId()).getMontant()).isEqualByComparingTo("500");
        Contrat a2 = service.modifier(a.getId(), new ContratService.Formulaire(a.getDossier().getId(), TypeContrat.CONTRAT_CAMPAGNE, c.getId(),
                "Agent recenseur", "Kalamu", a.getDateDebut(), a.getDateFin(), ModeRemuneration.RENDEMENT, new BigDecimal("500"), "CDF", null, null, null), "t");
        assertThat(a2.getMontant()).isEqualByComparingTo("500");
        assertThat(a2.getLieuAffectation()).isEqualTo("Kalamu");

        // Droits : le RH remplit la grille, la DGA Finances la consulte seulement.
        Agent rh = compte(AgentRole.GESTIONNAIRE_RH);
        mvc.perform(post("/dashboard/campagnes/" + c.getId() + "/grille").param("fonction", "Chef d'équipe")
                        .param("mode", "JOURNALIER").param("montant", "15000").param("devise", "CDF")
                        .with(user(rh.getUsername()).roles("GESTIONNAIRE_RH")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(grille.trouver(c.getId(), "chef d'équipe")).isPresent();
        // DGA Finances et RH et DGA Tech fixent aussi les montants ; la Direction générale les consulte.
        Agent dga = compte(AgentRole.DGA_FINANCES);
        Agent tech = compte(AgentRole.DGA_TECH);
        mvc.perform(post("/dashboard/campagnes/" + c.getId() + "/grille").param("fonction", "Logisticien")
                        .param("mode", "JOURNALIER").param("transport", "3000").param("devise", "CDF")
                        .with(user(dga.getUsername()).roles("DGA_FINANCES")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/dashboard/campagnes/" + c.getId() + "/grille").param("fonction", "Chauffeur")
                        .param("mode", "FORFAIT").param("transport", "50000").param("prime", "30000").param("devise", "CDF")
                        .with(user(tech.getUsername()).roles("DGA_TECH")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(grille.trouver(c.getId(), "logisticien")).isPresent();
        assertThat(grille.trouver(c.getId(), "chauffeur")).hasValueSatisfying(x -> assertThat(x.getMontant()).isEqualByComparingTo("80000"));
        Agent dg = compte(AgentRole.DIRECTION_GENERALE);
        mvc.perform(post("/dashboard/campagnes/" + c.getId() + "/grille").param("fonction", "X")
                        .param("mode", "JOURNALIER").param("montant", "1").with(user(dg.getUsername()).roles("DIRECTION_GENERALE")).with(csrf()))
                .andExpect(status().isForbidden());
        String page = mvc.perform(get("/dashboard/campagnes/" + c.getId()).with(user(dg.getUsername()).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("Grille de rémunération").contains("15 000 CDF par jour de présence").doesNotContain("/grille\" method");
    }

    // Le contrat affiche le lieu d'affectation et la rémunération de la campagne ; le formulaire ne les saisit plus.
    @Test
    void lieuEtRemunerationViennentDeLaCampagne(@Autowired com.onip.facm01.zone.ZoneRepository zones) throws Exception {
        String v = u();
        var z = zones.save(new com.onip.facm01.zone.Zone(UUID.randomUUID(), "C" + v, "Kinshasa", "Kinshasa", List.of("Masina")));
        Campagne c = campagnes.creer(new CampagneService.Formulaire("Lieu " + v, null, DEBUT, DEBUT.plusDays(60),
                BigDecimal.ZERO, List.of(z.getId())), "t");
        grille.enregistrer(c.getId(), null, "Agent recenseur", ModeRemuneration.JOURNALIER, new BigDecimal("15000"), "CDF", "t");
        Agent compte = compte(AgentRole.AGENT);
        compte.setZone(z);
        agentRepository.save(compte);
        Dossier d = dossier(TypePersonnel.RECRUE_CAMPAGNE, compte);
        Contrat ct = service.creer(f(d, TypeContrat.CONTRAT_CAMPAGNE, null, DEBUT, DEBUT.plusDays(30), null, null), "t").contrat();
        Agent rh = compte(AgentRole.DGA_FINANCES);
        String avant = mvc.perform(get("/dashboard/contrats/" + ct.getId()).with(user(rh.getUsername()).roles("DGA_FINANCES")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(avant).contains("Affiché dès que la personne est affectée à une campagne");
        campagnes.ajouter(c.getId(), List.of(compte.getId()), false, null, "t");
        String apres = mvc.perform(get("/dashboard/contrats/" + ct.getId()).with(user(rh.getUsername()).roles("DGA_FINANCES")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(apres).contains("Zone C" + v + " — Masina").contains("15 000 CDF par jour de présence").contains("Agent recenseur");
        String form = mvc.perform(get("/dashboard/contrats/new").with(user(rh.getUsername()).roles("DGA_FINANCES")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(form).contains("personne-filtre").doesNotContain("name=\"lieuAffectation\"").doesNotContain("name=\"montant\"");
    }
}
