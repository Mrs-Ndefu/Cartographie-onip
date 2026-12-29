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

// Rémunération des membres d'une campagne selon la catégorie choisie à leur affectation (ligne de
// la grille) : par jour, (transport + prime + extra) × présences ; au mois, (transport + prime +
// extra) par mois. État de paiement journalier et son export.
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

    private Dossier dossier(Agent compte, String fonction) {
        PersonnelService.Formulaire v = PersonnelService.Formulaire.vide();
        Dossier d = personnel.creer(new PersonnelService.Formulaire(null, "REMU" + u(), null, "Test", "F", null, null, null, null,
                v.nationalite(), null, null, null, null, null, null, TypePersonnel.RECRUE_CAMPAGNE, fonction, null, null,
                StatutPersonnel.ACTIF, null, null, null, null, null), "t");
        personnel.lier(d.getId(), compte.getId(), "t");
        return d;
    }

    @Test
    void primeSpecialeSaisieParPersonneParLeDgaTech() throws Exception {
        LocalDate m = YearMonth.now(KIN).minusMonths(7).atDay(1);
        Campagne c = campagnes.creer(new CampagneService.Formulaire("Prime " + u(), null, m.minusMonths(1), m.plusMonths(2).minusDays(1),
                new BigDecimal("1000000"), List.of(), 100, null, null), "t");
        grilles.enregistrer(c.getId(), null, "Agent recenseur", ModeRemuneration.JOURNALIER, null,
                new BigDecimal("5000"), new BigDecimal("10000"), null, "CDF", "dga");
        // Ajouter seulement l'extra à une catégorie existante : transport et prime sont gardés.
        Bareme b = grilles.enregistrer(c.getId(), null, "agent recenseur", ModeRemuneration.RENDEMENT, null,
                null, null, new BigDecimal("2000"), null, "dga");
        assertThat(b.getMode()).isEqualTo(ModeRemuneration.JOURNALIER);
        assertThat(b.getTransport()).isEqualByComparingTo("5000");
        assertThat(b.getPrime()).isEqualByComparingTo("10000");
        assertThat(b.getMontant()).isEqualByComparingTo("17000");
        assertThat(grilles.lignes(c.getId())).hasSize(1);
        // En modification, un champ vide garde sa valeur.
        b = grilles.enregistrer(c.getId(), b.getId(), "Agent recenseur", ModeRemuneration.JOURNALIER, null,
                new BigDecimal("6000"), null, null, "CDF", "dga");
        assertThat(b.getMontant()).isEqualByComparingTo("18000");
        b = grilles.enregistrer(c.getId(), b.getId(), "Agent recenseur", ModeRemuneration.JOURNALIER, null,
                new BigDecimal("5000"), null, null, "CDF", "dga");
        assertThat(b.getMontant()).isEqualByComparingTo("17000");
        // Catégorie à montant seul : l'extra s'ajoute à ce montant.
        grilles.enregistrer(c.getId(), null, "Contrôleur", ModeRemuneration.JOURNALIER, new BigDecimal("100"), null, null, null, "USD", "dga");
        Bareme ctl = grilles.enregistrer(c.getId(), null, "contrôleur", ModeRemuneration.JOURNALIER, null, null, null,
                new BigDecimal("20"), null, "dga");
        assertThat(ctl.getMontant()).isEqualByComparingTo("120");
        assertThat(ctl.getDevise()).isEqualTo("USD");
        assertThat(ctl.getDecomposition()).isEqualTo("base 100 + extra 20");
        ctl = grilles.enregistrer(c.getId(), null, "contrôleur", ModeRemuneration.JOURNALIER, null, null, null,
                new BigDecimal("30"), null, "dga");
        assertThat(ctl.getMontant()).isEqualByComparingTo("130");

        Agent chef = compte(AgentRole.CHEF_EQUIPE);
        Agent agent = compte(AgentRole.AGENT);
        Dossier d = dossier(agent, "Agent recenseur");
        campagnes.ajouter(c.getId(), List.of(agent.getId()), false, "Agent recenseur", "t");
        presence(agent, m.plusDays(1), AttendanceStatus.PRESENT, chef);
        presence(agent, m.plusDays(2), AttendanceStatus.PRESENT, chef);
        presence(agent, m.plusDays(3), AttendanceStatus.ABSENT, chef);
        presence(chef, m.plusDays(1), AttendanceStatus.PRESENT, chef);

        Agent tech = compte(AgentRole.DGA_TECH);
        Agent dga = compte(AgentRole.DGA_FINANCES);
        String url = "/dashboard/presences/" + agent.getId() + "/prime-speciale";
        // DGA Tech, DGA Finances et RH et super admin principal saisissent ; pas l'administrateur ; jamais un jour d'absence.
        Agent admin = compte(AgentRole.ADMIN);
        mvc.perform(post(url).param("jour", m.plusDays(1).toString()).param("montant", "3000").with(as(admin)).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post(url).param("jour", m.plusDays(2).toString()).param("montant", "1000").with(as(dga)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(presences.findByAgent_IdAndJour(agent.getId(), m.plusDays(2)).orElseThrow().getPrimeSpecialeMontant())
                .isEqualByComparingTo("1000");
        mvc.perform(post(url).param("jour", m.plusDays(2).toString()).param("montant", "").with(as(dga)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(url).param("jour", m.plusDays(1).toString()).param("montant", "3000").with(as(tech)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post(url).param("jour", m.plusDays(3).toString()).param("montant", "3000").with(as(tech)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(presences.findByAgent_IdAndJour(agent.getId(), m.plusDays(1)).orElseThrow().getPrimeSpecialeMontant())
                .isEqualByComparingTo("3000");
        assertThat(presences.findByAgent_IdAndJour(agent.getId(), m.plusDays(3)).orElseThrow().isPrimeSpeciale()).isFalse();
        // Le chef d'équipe a aussi sa fiche de présence et sa prime spéciale.
        mvc.perform(post("/dashboard/presences/" + chef.getId() + "/prime-speciale").param("jour", m.plusDays(1).toString())
                .param("montant", "4500").with(as(tech)).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(presences.findByAgent_IdAndJour(chef.getId(), m.plusDays(1)).orElseThrow().getPrimeSpecialeMontant())
                .isEqualByComparingTo("4500");
        String fiche = mvc.perform(get("/dashboard/presences/" + agent.getId()).param("mois", YearMonth.from(m).toString()).with(as(tech)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(fiche).contains("name=\"montant\"").contains("value=\"3000\"");
        String vue = mvc.perform(get("/dashboard/presences/" + agent.getId()).param("mois", YearMonth.from(m).toString()).with(as(compte(AgentRole.ADMIN))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(vue).contains("★ 3 000").doesNotContain("name=\"montant\"");

        // Paie : 2 × 17 000 + 3 000.
        EtatPaie e = paie.creer(m, "rh");
        assertThat(paie.lignes(e.getId())).filteredOn(x -> x.getDossier().getId().equals(d.getId())).singleElement().satisfies(l -> {
            assertThat(l.getMontantBase()).isEqualByComparingTo("37000");
            assertThat(l.getDetailCalcul()).contains("prime spéciale 3 000 CDF (1 jour(s))");
        });
        // État journalier et montant dû dans les présences.
        Campagne cc = campagneRepository.findById(c.getId()).orElseThrow();
        var jour1 = remunerations.etat(cc, m.plusDays(1));
        assertThat(jour1.lignes().get(0).duJour()).isEqualByComparingTo("20000");
        assertThat(jour1.lignes().get(0).primeSpeciale()).isEqualByComparingTo("3000");
        assertThat(remunerations.etat(cc, m.plusDays(2)).lignes().get(0).cumul()).isEqualByComparingTo("37000");
        assertThat(remunerations.dusParCompte(List.of(agent.getId()), m.plusDays(3)).get(agent.getId()))
                .singleElement().satisfies(x -> assertThat(x.cumul()).isEqualByComparingTo("37000"));

        // Vider le montant retire la prime.
        mvc.perform(post(url).param("jour", m.plusDays(1).toString()).param("montant", "").with(as(tech)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(remunerations.etat(cc, m.plusDays(2)).lignes().get(0).cumul()).isEqualByComparingTo("34000");
    }

    @Test
    void arriveeApresLaFinDeSaCampagneActuelle() {
        LocalDate m = YearMonth.now(KIN).minusMonths(9).atDay(10);
        Campagne formation = campagnes.creer(new CampagneService.Formulaire("Formation " + u(), null, m.minusDays(5), m.plusDays(2),
                null, List.of(), 100, null, null), "t");
        Campagne masina = campagnes.creer(new CampagneService.Formulaire("Masina " + u(), null, m, m.plusDays(25),
                null, List.of(), 100, null, null), "t");
        Campagne longue = campagnes.creer(new CampagneService.Formulaire("Longue " + u(), null, m.minusDays(5), m.plusDays(9),
                null, List.of(), 100, null, null), "t");
        grilles.enregistrer(formation.getId(), null, "Agent", ModeRemuneration.JOURNALIER, new BigDecimal("10000"), null, null, null, "CDF", "t");
        grilles.enregistrer(masina.getId(), null, "Agent", ModeRemuneration.JOURNALIER, new BigDecimal("20000"), null, null, null, "CDF", "t");
        grilles.enregistrer(longue.getId(), null, "Agent", ModeRemuneration.JOURNALIER, new BigDecimal("10000"), null, null, null, "CDF", "t");
        Agent chef = compte(AgentRole.CHEF_EQUIPE);
        Agent agent = compte(AgentRole.AGENT);
        Agent occupe = compte(AgentRole.AGENT);
        Dossier d = dossier(agent, "Agent");
        campagnes.ajouter(formation.getId(), List.of(agent.getId()), false, "Agent", "t");
        campagnes.ajouter(longue.getId(), List.of(occupe.getId()), false, "Agent", "t");

        // 3 jours restants : proposé, arrivée le lendemain de sa fin. 10 jours restants : encore pris.
        var cands = campagnes.candidatsTous(masina);
        assertThat(cands).filteredOn(k -> k.agent().getId().equals(agent.getId())).singleElement().satisfies(k -> {
            assertThat(k.etat()).isEqualTo("BIENTOT");
            assertThat(k.selectionnable()).isTrue();
            assertThat(k.detail()).contains("arrivée le " + m.plusDays(3).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        });
        assertThat(cands).filteredOn(k -> k.agent().getId().equals(occupe.getId())).singleElement()
                .satisfies(k -> assertThat(k.etat()).isEqualTo("PRIS"));
        assertThatThrownBy(() -> campagnes.ajouter(masina.getId(), List.of(occupe.getId()), false, "Agent", "t"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("moins de 7 jours");
        CampagneService.Ajout r = campagnes.ajouter(masina.getId(), List.of(agent.getId()), false, "Agent", "t");
        assertThat(r.arrivees()).singleElement().asString().contains(agent.getFullName());

        for (int i = 0; i < 6; i++) {
            presence(agent, m.plusDays(i), AttendanceStatus.PRESENT, chef);
        }
        // Jours 0-2 payés par la formation, jours 3-5 par Masina : jamais deux fois.
        Campagne f = campagneRepository.findById(formation.getId()).orElseThrow();
        Campagne ms = campagneRepository.findById(masina.getId()).orElseThrow();
        var avant = remunerations.etat(ms, m.plusDays(1));
        assertThat(avant.lignes().get(0).statutJour()).startsWith("arrive le");
        assertThat(avant.lignes().get(0).duJour()).isEqualByComparingTo("0");
        assertThat(remunerations.etat(ms, m.plusDays(5)).lignes().get(0).cumul()).isEqualByComparingTo("60000");
        assertThat(remunerations.etat(f, m.plusDays(5)).lignes().get(0).cumul()).isEqualByComparingTo("30000");
        assertThat(remunerations.dusParCompte(List.of(agent.getId()), m.plusDays(5)).get(agent.getId()))
                .singleElement().satisfies(x -> assertThat(x.cumul()).isEqualByComparingTo("90000"));
        assertThat(campagnes.tableau(ms).groupes()).flatExtracting(g -> g.lignes())
                .filteredOn(l -> l.agent().getId().equals(agent.getId())).singleElement()
                .satisfies(l -> assertThat(l.arrivee()).isEqualTo(m.plusDays(3)));

        EtatPaie e = paie.creer(m, "rh");
        assertThat(paie.lignes(e.getId())).filteredOn(x -> x.getDossier().getId().equals(d.getId()) && x.getCampagne() != null)
                .extracting(x -> x.getCampagne().getId(), x -> x.getMontantBase().intValue())
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple(f.getId(), 30000), org.assertj.core.groups.Tuple.tuple(ms.getId(), 60000));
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

        // Grille : transport + prime + extra de la catégorie, le montant par jour est leur somme.
        Bareme b = grilles.enregistrer(c.getId(), null, "Agent recenseur", ModeRemuneration.JOURNALIER, null,
                new BigDecimal("5000"), new BigDecimal("10000"), new BigDecimal("2000"), "CDF", "rh");
        assertThat(b.getMontant()).isEqualByComparingTo("17000");
        assertThat(b.getDecomposition()).isEqualTo("transport 5 000 + prime 10 000 + extra 2 000");
        // Autres modes : pas de décomposition.
        Bareme r = grilles.enregistrer(c.getId(), null, "Superviseur", ModeRemuneration.RENDEMENT, new BigDecimal("500"),
                new BigDecimal("1"), new BigDecimal("1"), "CDF", "rh");
        assertThat(r.getTransport()).isNull();
        assertThat(r.getMontant()).isEqualByComparingTo("500");

        Agent chef = compte(AgentRole.CHEF_EQUIPE);
        Agent agent = compte(AgentRole.AGENT);
        Agent sansCat = compte(AgentRole.AGENT);
        Dossier d = dossier(agent, "Agent recenseur");
        // Ancien contrat rattaché à la campagne : plus payé quand la personne a une catégorie (pas de double paiement).
        contrats.creer(new ContratService.Formulaire(d.getId(), TypeContrat.CONTRAT_CAMPAGNE, c.getId(), "Agent recenseur", null,
                m, m.plusMonths(1).minusDays(1), ModeRemuneration.JOURNALIER, new BigDecimal("17000"), "CDF", null, null, null), "t");

        // Catégorie choisie à l'affectation ; une catégorie hors grille est refusée.
        assertThatThrownBy(() -> campagnes.fixerCategorie(c.getId(), agent.getId(), "Pilote"))
                .hasMessageContaining("n'est pas dans la grille");
        campagnes.fixerCategorie(c.getId(), agent.getId(), "agent  recenseur");
        assertThat(campagnes.membres(c.getId())).filteredOn(x -> x.getAgent().getId().equals(agent.getId()))
                .singleElement().satisfies(x -> assertThat(x.getCategorie()).isEqualTo("Agent recenseur"));
        campagnes.ajouter(c.getId(), List.of(sansCat.getId()), false, null, "t");
        // Ajouté sans choix : il prend la catégorie de son rôle ; on la lui retire (« Aucune »).
        assertThat(campagnes.membres(c.getId())).filteredOn(x -> x.getAgent().getId().equals(sansCat.getId()))
                .singleElement().satisfies(x -> assertThat(x.getCategorie()).isEqualTo("Agent recenseur"));
        campagnes.fixerCategorie(c.getId(), sansCat.getId(), null);
        assertThat(grilles.lignes(c.getId())).filteredOn(l -> l.bareme().getFonction().equals("Agent recenseur"))
                .singleElement().satisfies(l -> assertThat(l.membres()).isEqualTo(1));

        presence(agent, m.plusDays(1), AttendanceStatus.PRESENT, chef);
        presence(agent, m.plusDays(2), AttendanceStatus.RETARD, chef);
        presence(agent, m.plusDays(3), AttendanceStatus.ABSENT, chef);

        // Paie du mois : (5 000 + 10 000 + 2 000) × 2 présences, une seule ligne pour la campagne.
        EtatPaie e = paie.creer(m, "rh");
        List<LignePaie> siennes = paie.lignes(e.getId()).stream().filter(x -> x.getDossier().getId().equals(d.getId())).toList();
        assertThat(siennes).singleElement().satisfies(l -> {
            assertThat(l.getContrat()).isNull();
            assertThat(l.getQuantite()).isEqualByComparingTo("2");
            assertThat(l.getMontantBase()).isEqualByComparingTo("34000");
            assertThat(l.getDetailCalcul()).contains("2 jour(s) de présence × 17 000 CDF (transport 5 000 + prime 10 000 + extra 2 000)");
        });

        // État journalier : dû le jour de présence, rien le jour d'absence, cumul de la campagne.
        Campagne cc = campagneRepository.findById(c.getId()).orElseThrow();
        var jour1 = remunerations.etat(cc, m.plusDays(1));
        assertThat(jour1.lignes()).hasSize(1);
        assertThat(jour1.lignes().get(0).duJour()).isEqualByComparingTo("17000");
        assertThat(jour1.lignes().get(0).cumul()).isEqualByComparingTo("17000");
        assertThat(jour1.sansCategorie()).containsExactly(sansCat.getFullName());
        var jour3 = remunerations.etat(cc, m.plusDays(3));
        assertThat(jour3.lignes().get(0).duJour()).isEqualByComparingTo("0");
        assertThat(jour3.lignes().get(0).statutJour()).isEqualTo("ABSENT");
        assertThat(jour3.cumulCdf()).isEqualByComparingTo("34000");
        assertThat(jour3.pourcentBudget(new BigDecimal("1000000"))).isEqualTo(3);

        // Pages : consultation comme la paie (DG compris), pas pour le chef d'équipe.
        Agent dga = compte(AgentRole.DGA_FINANCES);
        Agent admin = compte(AgentRole.ADMIN);
        Agent dg = compte(AgentRole.DIRECTION_GENERALE);
        String page = "/dashboard/campagnes/" + c.getId() + "/remuneration";
        String html = mvc.perform(get(page).param("jour", m.plusDays(1).toString()).with(as(dg)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("Membres payés par jour de présence").contains("sans catégorie");
        mvc.perform(get(page).with(as(chef))).andExpect(status().isForbidden());
        String csv = mvc.perform(get(page + "/jour.csv").param("jour", m.plusDays(1).toString()).with(as(dga)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("Catégorie;Transport;Prime;Extra;Par jour").contains("5000;10000;2000;17000;CDF;\"PRESENT\";17000;1;17000");
        String detail = mvc.perform(get("/dashboard/campagnes/" + c.getId()).with(as(dga)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(detail).contains("Prévisions et estimations").doesNotContain("Estimation INS");
        // Budget prévisionnel et coût par ménage : Direction générale et super admin principal ;
        // ni les DGA, ni l'administrateur (ni le super admin non principal).
        assertThat(detail).doesNotContain("Budget prévisionnel").doesNotContain("Coût prévu par ménage");
        String vueAdmin = mvc.perform(get("/dashboard/campagnes/" + c.getId()).with(as(admin)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(vueAdmin).doesNotContain("Budget prévisionnel").doesNotContain("Coût prévu par ménage")
                .doesNotContain("Présences payées").doesNotContain("Rémunération des agents");
        String vueDg = mvc.perform(get("/dashboard/campagnes/" + c.getId()).with(as(compte(AgentRole.DIRECTION_GENERALE))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(vueDg).contains("Budget prévisionnel").contains("Coût prévu par ménage");

        // Présences : montant dû à chacun (taux journalier × présences notées).
        var dus = remunerations.dusParCompte(List.of(agent.getId(), chef.getId(), sansCat.getId()), m.plusDays(3));
        assertThat(dus).containsOnlyKeys(agent.getId());
        assertThat(dus.get(agent.getId())).singleElement().satisfies(x -> {
            assertThat(x.devise()).isEqualTo("CDF");
            assertThat(x.presences()).isEqualTo(2);
            assertThat(x.parJour()).isEqualByComparingTo("17000");
            assertThat(x.cumul()).isEqualByComparingTo("34000");
        });
        // Colonne « Montant dû » : la direction (et le super admin principal), pas l'ADMIN.
        String pres = mvc.perform(get("/dashboard/presences").param("q", agent.getFullName()).with(as(dg)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(pres).contains("Montant dû").contains("34 000 FC").contains("17 000 / jour × 2 j");
        String presAdmin = mvc.perform(get("/dashboard/presences").param("q", agent.getFullName()).with(as(admin)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(presAdmin).doesNotContain("Montant dû");
        // Fiche de présence : carte « Cumul dû », mêmes droits.
        String ficheDg = mvc.perform(get("/dashboard/presences/" + agent.getId()).with(as(dg)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(ficheDg).contains("Cumul dû").contains("34 000 FC").contains("17 000 / jour × 2 j");
        String ficheAdmin = mvc.perform(get("/dashboard/presences/" + agent.getId()).with(as(admin)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(ficheAdmin).doesNotContain("Cumul dû");
        // DGA Tech et DGA Finances et RH : mêmes chiffres que la Direction générale.
        for (AgentRole role : List.of(AgentRole.DGA_TECH, AgentRole.DGA_FINANCES)) {
            Agent x = compte(role);
            assertThat(mvc.perform(get("/dashboard/presences").param("q", agent.getFullName()).with(as(x)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .as(role.name()).contains("Montant dû").contains("34 000 FC");
            assertThat(mvc.perform(get("/dashboard/presences/" + agent.getId()).with(as(x)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .as(role.name()).contains("Cumul dû").contains("34 000 FC");
        }
    }

    @Test
    void transportPrimeEtExtraAuMois() throws Exception {
        LocalDate m = YearMonth.now(KIN).minusMonths(8).atDay(1);
        Campagne c = campagnes.creer(new CampagneService.Formulaire("Remu mois " + u(), null, m.minusMonths(1), m.plusMonths(2).minusDays(1),
                null, List.of(), null, null, null), "t");

        // Grille au mois : le montant mensuel est la somme du transport, de la prime et de l'extra.
        Bareme b = grilles.enregistrer(c.getId(), null, "Superviseur", ModeRemuneration.FORFAIT, null,
                new BigDecimal("50000"), new BigDecimal("30000"), new BigDecimal("20000"), "CDF", "rh");
        assertThat(b.getMontant()).isEqualByComparingTo("100000");
        assertThat(b.getDecomposition()).isEqualTo("transport 50 000 + prime 30 000 + extra 20 000");

        Agent agent = compte(AgentRole.SUPERVISEUR);
        Dossier d = dossier(agent, "Superviseur");
        campagnes.ajouter(c.getId(), List.of(agent.getId()), false, "Superviseur", "t");

        // Paie du mois complet : 50 000 + 30 000 + 20 000.
        EtatPaie e = paie.creer(m, "rh");
        LignePaie l = paie.lignes(e.getId()).stream().filter(x -> x.getDossier().getId().equals(d.getId())).findFirst().orElseThrow();
        assertThat(l.getMontantBase()).isEqualByComparingTo("100000");
        assertThat(l.getDetailCalcul()).contains("100 000 CDF par mois (transport 50 000 + prime 30 000 + extra 20 000)");

        // Page « Rémunération des agents » : le membre au mois y figure.
        Campagne cc = campagneRepository.findById(c.getId()).orElseThrow();
        assertThat(remunerations.etat(cc, m.plusDays(1)).mensuels()).singleElement()
                .satisfies(x -> assertThat(x.parMois()).isEqualByComparingTo("100000"));
        Agent dga = compte(AgentRole.DGA_FINANCES);
        String page = mvc.perform(get("/dashboard/campagnes/" + c.getId() + "/remuneration").param("jour", m.plusDays(1).toString()).with(as(dga)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("Membres payés au mois").contains("100 000 CDF");
    }
}
