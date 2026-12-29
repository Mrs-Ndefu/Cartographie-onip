package com.onip.facm01.paie;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.attendance.Attendance;
import com.onip.facm01.attendance.AttendanceRepository;
import com.onip.facm01.attendance.AttendanceStatus;
import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.campagne.CampagneRepository;
import com.onip.facm01.campagne.CampagneService;
import com.onip.facm01.contrat.Bareme;
import com.onip.facm01.contrat.Contrat;
import com.onip.facm01.contrat.ContratRepository;
import com.onip.facm01.contrat.ContratService;
import com.onip.facm01.contrat.GrilleService;
import com.onip.facm01.contrat.ModeRemuneration;
import com.onip.facm01.contrat.TypeContrat;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Réunion avec le DGA : prévisions de la campagne (ménages estimés, estimation INS), rémunération
// journalière (transport + prime + extra) × présences, extra fixé par le RH ou la DGA Finances,
// état de paiement journalier et son export.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RemunerationJournaliereTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    PaieService paie;
    @Autowired
    RemunerationCampagneService remunerations;
    @Autowired
    PersonnelService personnel;
    @Autowired
    ContratService contrats;
    @Autowired
    ContratRepository contratRepository;
    @Autowired
    GrilleService grilles;
    @Autowired
    CampagneService campagnes;
    @Autowired
    CampagneRepository campagneRepository;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    AttendanceRepository presences;

    private static final ZoneId KIN = ZoneId.of("Africa/Kinshasa");

    private static String u() {
        return UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    private Agent compte(AgentRole role) {
        return agentRepository.save(new Agent(UUID.randomUUID(), "remu." + u().toLowerCase() + "@test.local", "x", "REMU " + u(), role));
    }

    private static RequestPostProcessor as(Agent a) {
        return user(a.getUsername()).roles(a.getRole().name());
    }

    private void presence(Agent agent, LocalDate jour, AttendanceStatus s, Agent chef) {
        Attendance a = new Attendance(agent, jour);
        a.mark(s, null, chef);
        presences.save(a);
    }

    @Test
    void transportPrimeEtExtraParJourDePresence() throws Exception {
        LocalDate m = YearMonth.now(KIN).minusMonths(6).atDay(1);
        Campagne c = campagnes.creer(new CampagneService.Formulaire("Remu " + u(), null, m.minusMonths(1), m.plusMonths(2).minusDays(1),
                new BigDecimal("1000000"), List.of(), 1200, 1500, "INS 2026"), "t");
        Campagne relue = campagneRepository.findById(c.getId()).orElseThrow();
        assertThat(relue.getMenagesEstimes()).isEqualTo(1200);
        assertThat(relue.getEstimationExterne()).isEqualTo(1500);
        assertThat(relue.getSourceEstimation()).isEqualTo("INS 2026");

        // Grille : transport + prime, le montant par jour est leur somme.
        Bareme b = grilles.enregistrer(c.getId(), null, "Agent recenseur", ModeRemuneration.JOURNALIER, null,
                new BigDecimal("5000"), new BigDecimal("10000"), "CDF", "rh");
        assertThat(b.getMontant()).isEqualByComparingTo("15000");
        assertThat(b.getDecomposition()).isEqualTo("transport 5 000 + prime 10 000");
        // Autres modes : pas de décomposition.
        Bareme r = grilles.enregistrer(c.getId(), null, "Superviseur", ModeRemuneration.RENDEMENT, new BigDecimal("500"),
                new BigDecimal("1"), new BigDecimal("1"), "CDF", "rh");
        assertThat(r.getTransport()).isNull();
        assertThat(r.getMontant()).isEqualByComparingTo("500");

        Agent chef = compte(AgentRole.CHEF_EQUIPE);
        Agent agent = compte(AgentRole.AGENT);
        PersonnelService.Formulaire v = PersonnelService.Formulaire.vide();
        Dossier d = personnel.creer(new PersonnelService.Formulaire(null, "REMU" + u(), null, "Test", "F", null, null, null, null,
                v.nationalite(), null, null, null, null, null, null, TypePersonnel.RECRUE_CAMPAGNE, "Agent recenseur", null, null,
                StatutPersonnel.ACTIF, null, null, null, null, null), "t");
        personnel.lier(d.getId(), agent.getId(), "t");
        Contrat k = contrats.creer(new ContratService.Formulaire(d.getId(), TypeContrat.CONTRAT_CAMPAGNE, c.getId(), "Agent recenseur", null,
                m, m.plusMonths(1).minusDays(1), ModeRemuneration.JOURNALIER, new BigDecimal("15000"), "CDF", null, null, null), "t").contrat();
        assertThat(k.getTransport()).isEqualByComparingTo("5000");
        assertThat(k.getPrime()).isEqualByComparingTo("10000");
        assertThat(k.getExtra()).isEqualByComparingTo("0");

        presence(agent, m.plusDays(1), AttendanceStatus.PRESENT, chef);
        presence(agent, m.plusDays(2), AttendanceStatus.RETARD, chef);
        presence(agent, m.plusDays(3), AttendanceStatus.ABSENT, chef);

        // Extra : RH, DGA Finances et super admin principal ; pas l'ADMIN ni le DG.
        Agent dga = compte(AgentRole.DGA_FINANCES);
        Agent admin = compte(AgentRole.ADMIN);
        Agent dg = compte(AgentRole.DIRECTION_GENERALE);
        String url = "/dashboard/campagnes/" + c.getId() + "/remuneration/" + k.getId() + "/extra";
        mvc.perform(post(url).param("extra", "2000").with(csrf()).with(as(admin))).andExpect(status().isForbidden());
        mvc.perform(post(url).param("extra", "9999").with(csrf()).with(as(dg))).andExpect(status().isForbidden());
        mvc.perform(post(url).param("extra", "2000").with(csrf()).with(as(dga))).andExpect(status().is3xxRedirection());
        Contrat apres = contratRepository.findById(k.getId()).orElseThrow();
        assertThat(apres.getExtra()).isEqualByComparingTo("2000");
        assertThat(apres.getExtraMajPar()).isEqualTo(dga.getUsername());
        assertThat(apres.getTauxJournalier()).isEqualByComparingTo("17000");
        assertThatThrownBy(() -> remunerations.fixerExtra(c.getId(), k.getId(), new BigDecimal("-1"), "rh"))
                .hasMessageContaining("Extra invalide");

        // Paie du mois : (5 000 + 10 000 + 2 000) × 2 présences.
        EtatPaie e = paie.creer(m, "rh");
        LignePaie l = paie.lignes(e.getId()).stream().filter(x -> x.getDossier().getId().equals(d.getId())).findFirst().orElseThrow();
        assertThat(l.getQuantite()).isEqualByComparingTo("2");
        assertThat(l.getMontantBase()).isEqualByComparingTo("34000");
        assertThat(l.getDetailCalcul()).contains("transport 5 000 + prime 10 000 + extra 2 000");

        // État journalier : dû le jour de présence, rien le jour d'absence, cumul de la campagne.
        Campagne cc = campagneRepository.findById(c.getId()).orElseThrow();
        var jour1 = remunerations.etat(cc, m.plusDays(1));
        assertThat(jour1.lignes()).hasSize(1);
        assertThat(jour1.lignes().get(0).duJour()).isEqualByComparingTo("17000");
        assertThat(jour1.lignes().get(0).cumul()).isEqualByComparingTo("17000");
        var jour3 = remunerations.etat(cc, m.plusDays(3));
        assertThat(jour3.lignes().get(0).duJour()).isEqualByComparingTo("0");
        assertThat(jour3.lignes().get(0).statutJour()).isEqualTo("ABSENT");
        assertThat(jour3.cumulCdf()).isEqualByComparingTo("34000");
        assertThat(jour3.pourcentBudget(new BigDecimal("1000000"))).isEqualTo(3);

        // Pages : consultation comme la paie (DG compris), pas pour le chef d'équipe.
        String page = "/dashboard/campagnes/" + c.getId() + "/remuneration";
        mvc.perform(get(page).param("jour", m.plusDays(1).toString()).with(as(dg))).andExpect(status().isOk());
        mvc.perform(get(page).with(as(chef))).andExpect(status().isForbidden());
        String csv = mvc.perform(get(page + "/jour.csv").param("jour", m.plusDays(1).toString()).with(as(dga)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("Transport;Prime;Extra;Par jour").contains("5000;10000;2000;17000;CDF;\"PRESENT\";17000;1;17000");
        String detail = mvc.perform(get("/dashboard/campagnes/" + c.getId()).with(as(dga)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(detail).contains("Prévisions et estimations").contains("Estimation INS 2026").contains("1 500");

        // Présences : montant dû à chacun (taux journalier × présences notées).
        var dus = remunerations.dusParCompte(List.of(agent.getId(), chef.getId()), m.plusDays(3));
        assertThat(dus).containsOnlyKeys(agent.getId());
        assertThat(dus.get(agent.getId())).singleElement().satisfies(x -> {
            assertThat(x.devise()).isEqualTo("CDF");
            assertThat(x.presences()).isEqualTo(2);
            assertThat(x.parJour()).isEqualByComparingTo("17000");
            assertThat(x.cumul()).isEqualByComparingTo("34000");
        });
        // Colonne « Montant dû » : Direction générale (et super admin principal), pas l'ADMIN.
        String pres = mvc.perform(get("/dashboard/presences").param("q", agent.getFullName()).with(as(dg)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(pres).contains("Montant dû").contains("34 000 FC").contains("17 000 / jour × 2 j");
        String presAdmin = mvc.perform(get("/dashboard/presences").param("q", agent.getFullName()).with(as(admin)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(presAdmin).doesNotContain("Montant dû");
    }

    @Test
    void salaireTransportPrimeEtExtraAuMois() throws Exception {
        LocalDate m = YearMonth.now(KIN).minusMonths(8).atDay(1);
        Campagne c = campagnes.creer(new CampagneService.Formulaire("Remu mois " + u(), null, m.minusMonths(1), m.plusMonths(2).minusDays(1),
                null, List.of(), null, null, null), "t");

        // Grille au mois : le montant est le salaire, transport et prime s'y ajoutent.
        Bareme b = grilles.enregistrer(c.getId(), null, "Superviseur", ModeRemuneration.FORFAIT, new BigDecimal("300000"),
                new BigDecimal("50000"), new BigDecimal("30000"), "CDF", "rh");
        assertThat(b.getMontant()).isEqualByComparingTo("300000");
        assertThat(b.getTransport()).isEqualByComparingTo("50000");
        assertThat(b.getDecomposition()).isEqualTo("salaire 300 000 + transport 50 000 + prime 30 000 = 380 000");

        Agent agent = compte(AgentRole.SUPERVISEUR);
        PersonnelService.Formulaire v = PersonnelService.Formulaire.vide();
        Dossier d = personnel.creer(new PersonnelService.Formulaire(null, "REMU" + u(), null, "Mois", "F", null, null, null, null,
                v.nationalite(), null, null, null, null, null, null, TypePersonnel.RECRUE_CAMPAGNE, "Superviseur", null, null,
                StatutPersonnel.ACTIF, null, null, null, null, null), "t");
        personnel.lier(d.getId(), agent.getId(), "t");
        Contrat k = contrats.creer(new ContratService.Formulaire(d.getId(), TypeContrat.CONTRAT_CAMPAGNE, c.getId(), "Superviseur", null,
                m, m.plusMonths(1).minusDays(1), ModeRemuneration.FORFAIT, new BigDecimal("300000"), "CDF", null, null, null), "t").contrat();
        assertThat(k.getTransport()).isEqualByComparingTo("50000");
        assertThat(k.getPrime()).isEqualByComparingTo("30000");
        assertThat(k.getTotalMensuel()).isEqualByComparingTo("380000");

        // Extra mensuel fixé par la DGA Finances.
        Agent dga = compte(AgentRole.DGA_FINANCES);
        mvc.perform(post("/dashboard/campagnes/" + c.getId() + "/remuneration/" + k.getId() + "/extra")
                .param("extra", "20000").with(csrf()).with(as(dga))).andExpect(status().is3xxRedirection());
        assertThat(contratRepository.findById(k.getId()).orElseThrow().getTotalMensuel()).isEqualByComparingTo("400000");

        // Paie du mois complet : 300 000 + 50 000 + 30 000 + 20 000.
        EtatPaie e = paie.creer(m, "rh");
        LignePaie l = paie.lignes(e.getId()).stream().filter(x -> x.getDossier().getId().equals(d.getId())).findFirst().orElseThrow();
        assertThat(l.getMontantBase()).isEqualByComparingTo("400000");
        assertThat(l.getDetailCalcul()).contains("salaire 300 000 + transport 50 000 + prime 30 000 + extra 20 000 = 400 000");

        // Page « Rémunération des agents » : l'agent au mois y figure, avec son extra.
        Campagne cc = campagneRepository.findById(c.getId()).orElseThrow();
        assertThat(remunerations.etat(cc, m.plusDays(1)).mensuels()).singleElement()
                .satisfies(x -> assertThat(x.parMois()).isEqualByComparingTo("400000"));
        String page = mvc.perform(get("/dashboard/campagnes/" + c.getId() + "/remuneration").param("jour", m.plusDays(1).toString()).with(as(dga)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("Agents payés au mois").contains("400 000 CDF").contains("Extra mensuel");
    }
}
