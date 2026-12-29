package com.onip.facm01.paie;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.attendance.Attendance;
import com.onip.facm01.attendance.AttendanceRepository;
import com.onip.facm01.attendance.AttendanceStatus;
import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.campagne.CampagneService;
import com.onip.facm01.conge.CongeService;
import com.onip.facm01.conge.TypeConge;
import com.onip.facm01.contrat.ContratService;
import com.onip.facm01.contrat.ModeRemuneration;
import com.onip.facm01.contrat.TypeContrat;
import com.onip.facm01.household.AddressEmbeddable;
import com.onip.facm01.household.Household;
import com.onip.facm01.household.HouseholdMember;
import com.onip.facm01.household.HouseholdRepository;
import com.onip.facm01.household.HouseholdStatus;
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
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Paie : calcul selon les trois modes (jours de présence + congés payés, foyers enregistrés, forfait),
// salaire de base ONIP, retenues configurées, ajustements conservés au recalcul, circuit
// brouillon → soumis → validé → payé, séparation des tâches RH / DGA Finances, lecture seule de la DG.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaieTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    PaieService paie;
    @Autowired
    RetenueRepository retenues;
    @Autowired
    PersonnelService personnel;
    @Autowired
    ContratService contrats;
    @Autowired
    CampagneService campagnes;
    @Autowired
    CongeService conges;
    @Autowired
    AgentRepository agentRepository;
    @Autowired
    AttendanceRepository presences;
    @Autowired
    HouseholdRepository households;
    @Autowired
    com.onip.facm01.notification.NotificationService notifications;

    private static final ZoneId KIN = ZoneId.of("Africa/Kinshasa");

    private static String u() {
        return UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    private Agent compte(AgentRole role) {
        return agentRepository.save(new Agent(UUID.randomUUID(), "paie." + u().toLowerCase() + "@test.local", "x", "PAIE " + u(), role));
    }

    private static RequestPostProcessor as(Agent a) {
        return user(a.getUsername()).roles(a.getRole().name());
    }

    private Dossier dossier(TypePersonnel type, Agent lie) {
        PersonnelService.Formulaire v = PersonnelService.Formulaire.vide();
        Dossier d = personnel.creer(new PersonnelService.Formulaire(type == TypePersonnel.AGENT_ONIP ? "ONIP-P" + u() : null,
                "PAIE" + u(), null, "Test", "F", null, null, null, null, v.nationalite(), null, null, null, null, null, null,
                type, "Agent recenseur", null, null, StatutPersonnel.ACTIF, null, null, null, null, null), "t");
        if (lie != null) {
            personnel.lier(d.getId(), lie.getId(), "t");
        }
        return d;
    }

    private Campagne campagne(LocalDate mois) {
        return campagnes.creer(new CampagneService.Formulaire("Paie " + u(), null, mois.minusMonths(1), mois.plusMonths(2).minusDays(1),
                BigDecimal.ZERO, List.of()), "t");
    }

    private void contrat(Dossier d, Campagne c, LocalDate debut, LocalDate fin, ModeRemuneration mode, String montant) {
        contrats.creer(new ContratService.Formulaire(d.getId(), TypeContrat.CONTRAT_CAMPAGNE, c.getId(), "Agent recenseur", null,
                debut, fin, mode, new BigDecimal(montant), "CDF", null, null, null), "t");
    }

    private void presence(Agent agent, LocalDate jour, AttendanceStatus s, Agent chef) {
        Attendance a = new Attendance(agent, jour);
        a.mark(s, null, chef);
        presences.save(a);
    }

    private void foyer(Agent agent, LocalDate jour) {
        Household h = new Household(UUID.randomUUID());
        h.setCodeMenage("P" + u());
        h.setStatus(HouseholdStatus.COMPLET);
        h.setAddress(new AddressEmbeddable("Kinshasa", "Kinshasa", "Gombe", null, null, null, null, null, null));
        h.setCreatedAt(jour.atTime(10, 0).atZone(KIN).toInstant());
        h.setUpdatedAt(h.getCreatedAt());
        h.setAgent(agent);
        h.replaceMembers(List.of(new HouseholdMember(UUID.randomUUID(), h, true, 0, "CHEF", null, null, null, null, null)));
        households.save(h);
    }

    private static LignePaie ligne(List<LignePaie> ls, Dossier d) {
        return ls.stream().filter(l -> l.getDossier().getId().equals(d.getId())).findFirst().orElseThrow();
    }

    @Test
    void calculSelonLesTroisModes() {
        LocalDate m = YearMonth.now(KIN).minusMonths(2).atDay(1);
        Campagne c = campagne(m);
        Agent chef = compte(AgentRole.CHEF_EQUIPE);

        // Journalier : 3 jours venus (présent ou en retard) + jours ouvrables d'un congé payé approuvé.
        Agent a1 = compte(AgentRole.AGENT);
        Dossier journalier = dossier(TypePersonnel.RECRUE_CAMPAGNE, a1);
        contrat(journalier, c, m, m.plusMonths(1).minusDays(1), ModeRemuneration.JOURNALIER, "10000");
        presence(a1, m.plusDays(1), AttendanceStatus.PRESENT, chef);
        presence(a1, m.plusDays(2), AttendanceStatus.RETARD, chef);
        presence(a1, m.plusDays(3), AttendanceStatus.ABSENT, chef);
        presence(a1, m.plusDays(4), AttendanceStatus.EXCUSE, chef);
        presence(a1, m.plusDays(5), AttendanceStatus.PRESENT, chef);
        presence(a1, m.minusDays(1), AttendanceStatus.PRESENT, chef); // mois précédent : ne compte pas
        var conge = conges.creer(journalier.getId(), TypeConge.CONGE_ANNUEL, m.plusDays(19), m.plusDays(20), null, null, "t");
        conges.decider(conge.getId(), true, null, "t");
        long joursConge = Stream.of(m.plusDays(19), m.plusDays(20)).filter(j -> j.getDayOfWeek() != DayOfWeek.SUNDAY).count();

        // Rendement : 4 foyers dans le mois, 1 hors du mois.
        Agent a2 = compte(AgentRole.AGENT);
        Dossier rendement = dossier(TypePersonnel.RECRUE_CAMPAGNE, a2);
        contrat(rendement, c, m, m.plusMonths(1).minusDays(1), ModeRemuneration.RENDEMENT, "500");
        for (int i = 0; i < 4; i++) {
            foyer(a2, m.plusDays(9));
        }
        foyer(a2, m.minusDays(2));

        // Forfait sur la première quinzaine : au prorata.
        Dossier forfait = dossier(TypePersonnel.RECRUE_CAMPAGNE, compte(AgentRole.SUPERVISEUR));
        contrat(forfait, c, m, m.plusDays(14), ModeRemuneration.FORFAIT, "300000");

        // Selon le target : target propre de 2 foyers par jour, atteint 2 jours sur 3.
        Agent a3 = compte(AgentRole.AGENT);
        Dossier target = dossier(TypePersonnel.RECRUE_CAMPAGNE, a3);
        contrat(target, c, m, m.plusMonths(1).minusDays(1), ModeRemuneration.OBJECTIF, "7000");
        campagnes.fixerObjectif(c.getId(), a3.getId(), 2);
        Stream.of(10, 10, 11, 11, 11, 12).forEach(i -> foyer(a3, m.plusDays(i)));

        // Chef d'équipe : jugé sur les foyers qu'il enregistre lui-même (target propre 3) : 3 le
        // 16e jour (atteint), 2 le 17e (non atteint) ; les foyers de son agent ne comptent pas.
        Agent chef2 = compte(AgentRole.CHEF_EQUIPE);
        Agent a4 = compte(AgentRole.AGENT);
        a4.setSuperviseur(chef2);
        agentRepository.save(a4);
        Dossier chefTarget = dossier(TypePersonnel.RECRUE_CAMPAGNE, chef2);
        contrat(chefTarget, c, m, m.plusMonths(1).minusDays(1), ModeRemuneration.OBJECTIF, "10000");
        campagnes.fixerObjectif(c.getId(), chef2.getId(), 3);
        Stream.of(15, 15, 15, 16, 16).forEach(i -> foyer(chef2, m.plusDays(i)));
        Stream.of(16, 16, 16, 16).forEach(i -> foyer(a4, m.plusDays(i)));

        // Agent ONIP : salaire de base, retenue réservée aux agents ONIP.
        Dossier onip = dossier(TypePersonnel.AGENT_ONIP, null);
        assertThatThrownBy(() -> paie.enregistrerProfil(journalier.getId(), new BigDecimal("1"), "CDF", null, null, null, "t"))
                .hasMessageContaining("agents de l'ONIP");
        assertThatThrownBy(() -> paie.enregistrerProfil(onip.getId(), new BigDecimal("900000"), "CDF", "Mobile Money", "M-Pesa", null, "t"))
                .hasMessageContaining("numéro");
        // Moyen de paiement : la banque ou Mobile Money (M-Pesa, Orange Money, Afrimoney, Airtel Money).
        assertThatThrownBy(() -> paie.enregistrerProfil(onip.getId(), null, "CDF", "Espèces", null, null, "t"))
                .hasMessageContaining("la banque ou Mobile Money");
        assertThatThrownBy(() -> paie.enregistrerProfil(onip.getId(), null, "CDF", "Mobile Money", "Vodacash", "0810000000", "t"))
                .hasMessageContaining("Afrimoney");
        assertThatThrownBy(() -> paie.enregistrerProfil(onip.getId(), null, "CDF", "Mobile Money", "Orange Money", "12345", "t"))
                .hasMessageContaining("invalide");
        assertThatThrownBy(() -> paie.enregistrerProfil(onip.getId(), null, "CDF", "Banque", null, "00011-0123", "t"))
                .hasMessageContaining("nom de la banque");
        assertThatThrownBy(() -> paie.enregistrerProfil(onip.getId(), null, "CDF", "Banque", "Rawbank", null, "t"))
                .hasMessageContaining("numéro de compte");
        assertThat(paie.enregistrerProfil(onip.getId(), null, "CDF", "Mobile Money", "airtel money", "+243 97 123 4567", "t")
                .getPaiementLisible()).isEqualTo("Mobile Money · Airtel Money · +243971234567");
        assertThat(paie.enregistrerProfil(onip.getId(), null, "CDF", "Banque", "Rawbank", "00011-0123", "t")
                .getPaiementLisible()).isEqualTo("Banque · Rawbank · 00011-0123");
        paie.enregistrerProfil(onip.getId(), new BigDecimal("900000"), "CDF", "Mobile Money", "M-Pesa", "0810000000", "t");
        Retenue r = retenues.save(new Retenue("Test ONIP " + u(), new BigDecimal("5"), Retenue.Cible.AGENT_ONIP));

        try {
            EtatPaie e = paie.creer(m, "rh");
            assertThatThrownBy(() -> paie.creer(m, "rh")).hasMessageContaining("existe déjà");
            assertThatThrownBy(() -> paie.creer(YearMonth.now(KIN).plusMonths(1).atDay(1), "rh")).hasMessageContaining("pas commencé");
            List<LignePaie> ls = paie.lignes(e.getId());

            LignePaie j = ligne(ls, journalier);
            assertThat(j.getQuantite()).isEqualByComparingTo(BigDecimal.valueOf(3 + joursConge));
            assertThat(j.getMontantBase()).isEqualByComparingTo(BigDecimal.valueOf((3 + joursConge) * 10000));
            assertThat(j.getDetailCalcul()).contains("3 jour(s) de présence");
            assertThat(j.getAlerte()).isEqualTo("Moyen de paiement non renseigné");

            assertThat(ligne(ls, rendement).getMontantBase()).isEqualByComparingTo("2000");
            assertThat(ligne(ls, rendement).getDetailCalcul()).startsWith("4 foyer(s)");

            LignePaie t = ligne(ls, target);
            assertThat(t.getQuantite()).isEqualByComparingTo("2");
            assertThat(t.getMontantBase()).isEqualByComparingTo("14000");
            assertThat(t.getDetailCalcul()).startsWith("2 jour(s) avec le target atteint (2 foyers par jour");
            LignePaie ct = ligne(ls, chefTarget);
            assertThat(ct.getQuantite()).isEqualByComparingTo("1");
            assertThat(ct.getMontantBase()).isEqualByComparingTo("10000");

            BigDecimal attendu = new BigDecimal("300000").multiply(BigDecimal.valueOf(15))
                    .divide(BigDecimal.valueOf(m.lengthOfMonth()), 2, RoundingMode.HALF_UP);
            assertThat(ligne(ls, forfait).getMontantBase()).isEqualByComparingTo(attendu);

            LignePaie base = ligne(ls, onip);
            assertThat(base.getContrat()).isNull();
            assertThat(base.getMontantBase()).isEqualByComparingTo("900000");
            assertThat(base.getRetenuesLegales()).isEqualByComparingTo("45000");
            assertThat(base.getNet()).isEqualByComparingTo("855000");
            assertThat(base.getPaiement()).isEqualTo("Mobile Money · M-Pesa · 0810000000");
            assertThat(j.getRetenuesLegales()).isEqualByComparingTo("0");

            // Prime avec motif obligatoire, conservée au recalcul.
            assertThatThrownBy(() -> paie.ajuster(e.getId(), j.getId(), new BigDecimal("5000"), null, " ", "rh"))
                    .hasMessageContaining("motif");
            paie.ajuster(e.getId(), j.getId(), new BigDecimal("5000"), new BigDecimal("1000"), "Prime de rendement", "rh");
            presence(a1, m.plusDays(6), AttendanceStatus.PRESENT, chef);
            paie.recalculer(e.getId(), "rh");
            LignePaie j2 = ligne(paie.lignes(e.getId()), journalier);
            assertThat(j2.getQuantite()).isEqualByComparingTo(BigDecimal.valueOf(4 + joursConge));
            assertThat(j2.getPrimes()).isEqualByComparingTo("5000");
            assertThat(j2.getNet()).isEqualByComparingTo(BigDecimal.valueOf((4 + joursConge) * 10000 + 4000));
            assertThat(paie.journal(e.getId())).extracting(JournalPaie::getAction).anyMatch(a -> a.startsWith("Recalcul"));
        } finally {
            r.setActif(false);
            retenues.save(r);
        }
    }

    @Test
    void circuitEtSeparationDesTaches() throws Exception {
        LocalDate m = YearMonth.now(KIN).minusMonths(4).atDay(1);
        Campagne c = campagne(m);
        Dossier d = dossier(TypePersonnel.RECRUE_CAMPAGNE, compte(AgentRole.AGENT));
        contrat(d, c, m, m.plusMonths(1).minusDays(1), ModeRemuneration.FORFAIT, "150000");

        Agent tech = compte(AgentRole.DGA_TECH);
        Agent dga = compte(AgentRole.DGA_FINANCES);
        Agent rh = compte(AgentRole.GESTIONNAIRE_RH);
        Agent dg = compte(AgentRole.DIRECTION_GENERALE);
        Agent sup = compte(AgentRole.SUPERVISEUR);

        // Le DGA Tech et la DGA Finances et RH préparent ; pas la Direction générale.
        mvc.perform(post("/dashboard/paie").param("mois", YearMonth.from(m).toString()).with(csrf()).with(as(dg)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/dashboard/paie").param("mois", YearMonth.from(m).toString()).with(csrf()).with(as(tech)))
                .andExpect(status().is3xxRedirection());
        EtatPaie e = paie.etats().stream().filter(x -> x.getMois().equals(m)).findFirst().orElseThrow();
        String url = "/dashboard/paie/" + e.getId();
        // La DGA Finances (et l'ancien rôle RH) peut aussi préparer : recalcul et page avec « Soumettre ».
        mvc.perform(post(url + "/recalculer").with(csrf()).with(as(dga))).andExpect(status().is3xxRedirection());
        assertThat(mvc.perform(get(url).with(as(rh))).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Soumettre à la DGA Finances").contains("Recalculer");
        LignePaie l = ligne(paie.lignes(e.getId()), d);
        assertThat(l.getMontantBase()).isEqualByComparingTo("150000");

        String page = mvc.perform(get(url).with(as(tech))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("Soumettre à la DGA Finances").contains("name=\"commentaire\"").contains("150 000 CDF").doesNotContain("/valider");

        mvc.perform(post(url + "/lignes/" + l.getId()).param("primes", "10 000").param("motif", "Heures sup.").with(csrf()).with(as(tech)))
                .andExpect(status().is3xxRedirection());
        assertThat(ligne(paie.lignes(e.getId()), d).getNet()).isEqualByComparingTo("160000");

        // La Direction générale ne voit pas un brouillon (ni dans la liste, ni par son lien).
        mvc.perform(get(url).with(as(dg))).andExpect(status().isNotFound());
        mvc.perform(get(url + "/export.xlsx").with(as(dg))).andExpect(status().isNotFound());
        assertThat(mvc.perform(get("/dashboard/paie").with(as(dg))).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain(url);

        // Soumission toujours avec un commentaire.
        mvc.perform(post(url + "/soumettre").with(csrf()).with(as(tech))).andExpect(status().is3xxRedirection());
        assertThat(paie.get(e.getId()).getStatut()).isEqualTo(StatutPaie.BROUILLON);
        mvc.perform(post(url + "/soumettre").param("commentaire", "Mois complet, primes vérifiées").with(csrf()).with(as(tech)))
                .andExpect(status().is3xxRedirection());
        assertThat(paie.get(e.getId()).getStatut()).isEqualTo(StatutPaie.SOUMIS);
        assertThat(paie.get(e.getId()).getSoumisCommentaire()).isEqualTo("Mois complet, primes vérifiées");

        // Notification à la DGA Finances (à valider, avec le commentaire) ; rien encore pour la Direction générale.
        var pourDga = notifications.nonLues(dga.getId());
        assertThat(pourDga).anyMatch(n -> n.getTitre().endsWith("à valider") && n.getLien().equals(url)
                && n.getMessage().contains("160 000 CDF") && n.getMessage().contains(tech.getFullName())
                && n.getMessage().contains("primes vérifiées"));
        assertThat(notifications.nonLues(rh.getId())).anyMatch(n -> n.getTitre().endsWith("à valider"));
        assertThat(notifications.nonLues(tech.getId())).anyMatch(n -> n.getTitre().contains("soumis à la DGA Finances"));
        assertThat(notifications.nonLues(dg.getId())).noneMatch(n -> url.equals(n.getLien()));
        mvc.perform(get(url).with(as(dg))).andExpect(status().isNotFound());
        String cloche = mvc.perform(get("/dashboard/accueil").with(as(dga))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(cloche).contains("pending-notif-bell").contains(pourDga.get(0).getTitre());
        // Ouvrir la notification la marque lue et mène à l'état ; une notification d'un autre compte ne s'ouvre pas.
        UUID notifDga = pourDga.stream().filter(n -> n.getLien().equals(url)).findFirst().orElseThrow().getId();
        mvc.perform(get("/dashboard/notifications/" + notifDga).with(as(dg))).andExpect(redirectedUrl("/dashboard/accueil"));
        mvc.perform(get("/dashboard/notifications/" + notifDga).with(as(dga))).andExpect(redirectedUrl(url));
        assertThat(notifications.nonLues(dga.getId())).noneMatch(n -> n.getId().equals(notifDga));

        // Ni la Direction générale ni le DGA Tech ne valident.
        mvc.perform(post(url + "/valider").with(csrf()).with(as(dg))).andExpect(status().isForbidden());
        mvc.perform(post(url + "/valider").with(csrf()).with(as(tech))).andExpect(status().isForbidden());
        assertThatThrownBy(() -> paie.ajuster(e.getId(), l.getId(), BigDecimal.ONE, null, "x", "rh")).hasMessageContaining("ne peut plus");

        // Rejet avec motif : retour en brouillon chez le DGA Tech, qui est prévenu.
        mvc.perform(post(url + "/rejeter").param("motif", "Vérifier la prime").with(csrf()).with(as(dga))).andExpect(status().is3xxRedirection());
        assertThat(paie.get(e.getId()).getStatut()).isEqualTo(StatutPaie.BROUILLON);
        assertThat(paie.get(e.getId()).getRejetMotif()).isEqualTo("Vérifier la prime");
        assertThat(notifications.nonLues(tech.getId())).anyMatch(n -> n.getTitre().endsWith("rejeté") && n.getMessage().contains("Vérifier la prime"));
        mvc.perform(post(url + "/soumettre").param("commentaire", "Prime corrigée").with(csrf()).with(as(tech))).andExpect(status().is3xxRedirection());

        String vueDga = mvc.perform(get(url).with(as(dga))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(vueDga).contains("/valider").contains("/rejeter").contains("Prime corrigée").doesNotContain("Recalculer");
        mvc.perform(post(url + "/valider").param("commentaire", "Bon pour paiement").with(csrf()).with(as(dga))).andExpect(status().is3xxRedirection());
        assertThat(paie.get(e.getId()).getStatut()).isEqualTo(StatutPaie.VALIDE);
        assertThat(paie.get(e.getId()).getValideCommentaire()).isEqualTo("Bon pour paiement");
        // Validation : le DGA Tech et la Direction générale sont prévenus.
        assertThat(notifications.nonLues(tech.getId())).anyMatch(n -> n.getTitre().endsWith("validé") && n.getMessage().contains("Bon pour paiement"));
        assertThat(notifications.nonLues(dg.getId())).anyMatch(n -> n.getTitre().contains("validé par la DGA Finances") && url.equals(n.getLien()));
        // Une fois validé, le DGA Tech et la Direction générale voient tout, en lecture seule.
        for (Agent x : List.of(tech, dg)) {
            String vue = mvc.perform(get(url).with(as(x))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
                    .replaceAll("(?s)<form action=\"/dashboard/notifications/lues\".*?</form>", "");
            assertThat(vue).contains("160 000 CDF").contains("Prime corrigée").contains("Bon pour paiement").doesNotContain("method=\"post\"");
        }
        mvc.perform(post(url + "/recalculer").with(csrf()).with(as(tech))).andExpect(status().is3xxRedirection());
        assertThat(paie.get(e.getId()).getStatut()).isEqualTo(StatutPaie.VALIDE);
        mvc.perform(post(url + "/payer").with(csrf()).with(as(dga))).andExpect(status().is3xxRedirection());
        assertThat(paie.get(e.getId()).getStatut()).isEqualTo(StatutPaie.PAYE);
        assertThat(notifications.nonLues(dg.getId())).anyMatch(n -> n.getTitre().endsWith("payé"));
        mvc.perform(post("/dashboard/notifications/lues").with(csrf()).with(as(dg))).andExpect(status().is3xxRedirection());
        assertThat(notifications.nombreNonLues(dg.getId())).isZero();

        // La Direction générale consulte tout, sans aucun formulaire d'action (seul celui de sa
        // cloche, « Tout marquer comme lu », peut apparaître : il ne touche que ses notifications).
        for (String p : List.of("/dashboard/paie", url, "/dashboard/paie/retenues", "/dashboard/rapports/masse-salariale", "/dashboard/rapports/journal")) {
            String html = mvc.perform(get(p).with(as(dg))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
                    .replaceAll("(?s)<form action=\"/dashboard/notifications/lues\".*?</form>", "");
            assertThat(html).as(p).doesNotContain("method=\"post\"");
        }
        assertThat(mvc.perform(get("/dashboard/rapports/masse-salariale").with(as(dg))).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8)).contains(c.getNom());
        mvc.perform(get(url + "/export.xlsx").with(as(dg))).andExpect(status().isOk());
        assertThat(mvc.perform(get(url + "/bulletins").param("dossier", d.getId().toString()).with(as(dg))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains(d.getNomComplet()).contains("160 000 CDF");

        // Retenues : la DGA Finances et RH les fixe, pas la Direction générale ; un superviseur ne voit pas la paie.
        mvc.perform(post("/dashboard/paie/retenues").param("libelle", "X").param("taux", "1").with(csrf()).with(as(dg)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/dashboard/paie/retenues").param("libelle", "Essai " + u()).param("taux", "0").param("cible", "RECRUE_CAMPAGNE")
                .with(csrf()).with(as(dga))).andExpect(status().is3xxRedirection());
        for (String p : List.of("/dashboard/paie", url, "/dashboard/rapports/journal")) {
            mvc.perform(get(p).with(as(sup))).andExpect(status().isForbidden());
        }
        assertThat(paie.journal(e.getId())).extracting(JournalPaie::getAction)
                .contains("Validé par la DGA Finances : Bon pour paiement", "Marqué payé", "Rejeté par la DGA Finances : Vérifier la prime",
                        "Soumis à la validation de la DGA Finances : Prime corrigée");
    }
}
