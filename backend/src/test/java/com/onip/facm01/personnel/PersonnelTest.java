package com.onip.facm01.personnel;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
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

// Dossiers du personnel (SIRH) : règles de saisie, import Excel (tout ou rien, sans doublons),
// liaison aux comptes, pièces jointes et droits d'accès par rôle.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PersonnelTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    PersonnelService service;
    @Autowired
    PersonnelImportService importService;
    @Autowired
    DossierRepository repository;
    @Autowired
    AgentRepository agentRepository;

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    private static PersonnelService.Formulaire form(String matricule, String nom, TypePersonnel type) {
        PersonnelService.Formulaire v = PersonnelService.Formulaire.vide();
        return new PersonnelService.Formulaire(matricule, nom, v.postnom(), "Test", "F", LocalDate.of(1995, 1, 1),
                null, null, null, v.nationalite(), null, null, "820000001", null, null, null, type, "Agent recenseur",
                null, LocalDate.of(2026, 12, 1), StatutPersonnel.ACTIF, null, null, null, null, null);
    }

    private Agent agent(AgentRole role) {
        String login = "pers." + role.name().toLowerCase() + "." + unique().toLowerCase() + "@test.local";
        return agentRepository.save(new Agent(UUID.randomUUID(), login, "x", "PERS " + role.name(), role));
    }

    @Test
    void entryRules() {
        Dossier recrue = service.creer(form(null, "RECRUE" + unique(), TypePersonnel.RECRUE_CAMPAGNE), "t");
        assertThat(recrue.getMatricule()).matches("REC-\\d{4}-\\d{4}");
        assertThat(recrue.getTelephone()).isEqualTo("0820000001");

        assertThatThrownBy(() -> service.creer(form(null, "ONIP" + unique(), TypePersonnel.AGENT_ONIP), "t"))
                .hasMessageContaining("matricule est obligatoire");
        assertThatThrownBy(() -> service.creer(form(recrue.getMatricule(), "AUTRE", TypePersonnel.RECRUE_CAMPAGNE), "t"))
                .hasMessageContaining("déjà celui de");

        PersonnelService.Formulaire f = PersonnelService.Formulaire.de(recrue);
        PersonnelService.Formulaire sortiSansDate = new PersonnelService.Formulaire(f.matricule(), f.nom(), f.postnom(), f.prenom(),
                f.sexe(), f.dateNaissance(), f.lieuNaissance(), f.etatCivil(), f.nombreEnfants(), f.nationalite(), f.pieceType(),
                f.pieceNumero(), f.telephone(), f.email(), f.adresse(), f.niveauEtudes(), f.type(), f.fonction(), f.grade(),
                f.dateEntree(), StatutPersonnel.SORTI, null, null, null, null, null);
        assertThatThrownBy(() -> service.modifier(recrue.getId(), sortiSansDate, "t")).hasMessageContaining("date de sortie");

        // Seuls PDF, JPEG et PNG sont acceptés, d'après le contenu du fichier.
        assertThat(PersonnelService.typeReel("%PDF-1.4".getBytes())).isEqualTo("application/pdf");
        assertThat(PersonnelService.typeReel("MZ executable".getBytes())).isNull();
        assertThatThrownBy(() -> service.ajouterPiece(recrue.getId(), CategoriePiece.CV,
                new MockMultipartFile("fichier", "cv.pdf", "application/pdf", "MZ".getBytes()), "t"))
                .hasMessageContaining("Format refusé");
        service.ajouterPiece(recrue.getId(), CategoriePiece.CV,
                new MockMultipartFile("fichier", "../../cv.pdf", "application/octet-stream", "%PDF-1.4 test".getBytes()), "t");
        assertThat(service.pieces(recrue.getId())).singleElement()
                .satisfies(p -> assertThat(p.nomFichier()).isEqualTo("cv.pdf"));
        assertThat(service.journal(recrue.getId())).extracting(JournalDossier::getAction)
                .anyMatch(a -> a.startsWith("Pièce ajoutée"));
    }

    private static MockMultipartFile xlsx(String[]... rows) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("Personnel");
            for (int i = 0; i < rows.length; i++) {
                var r = sheet.createRow(i);
                for (int j = 0; j < rows[i].length; j++) {
                    r.createCell(j).setCellValue(rows[i][j]);
                }
            }
            wb.write(out);
            return new MockMultipartFile("fichier", "personnel.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", out.toByteArray());
        }
    }

    @Test
    void importIsAllOrNothingAndDoesNotDuplicate() throws Exception {
        String u = unique();
        Agent compte = agent(AgentRole.AGENT);
        compte.setMatricule(com.onip.facm01.agent.Identifiers.format(90000 + new java.util.Random().nextInt(9999)));
        agentRepository.save(compte);
        String[] titres = {"Matricule", "Nom", "Prénom", "Sexe", "Date de naissance", "Téléphone", "Type"};
        MockMultipartFile ok = xlsx(titres,
                new String[]{compte.getMatricule(), "ONIP" + u, "Agent", "M", "02/05/1995", "0810000001", "ONIP"},
                new String[]{"", "RECRUE" + u, "Une", "F", "03/01/2000", "0820000003", "Recrue"});
        long avant = repository.count();

        PersonnelImportService.Rapport r = importService.importer(ok, "t");
        assertThat(r.crees()).isEqualTo(2);
        assertThat(repository.count()).isEqualTo(avant + 2);
        // Le dossier au même matricule qu'un compte y est lié automatiquement.
        assertThat(repository.findByMatriculeIgnoreCase(compte.getMatricule()).orElseThrow().getAgent().getId())
                .isEqualTo(compte.getId());

        // Réimporter le même fichier ne crée rien (le recruté sans matricule est reconnu par son nom).
        PersonnelImportService.Rapport r2 = importService.importer(ok, "t");
        assertThat(r2.crees()).isZero();
        assertThat(repository.count()).isEqualTo(avant + 2);

        // Une ligne en erreur : rien n'est importé, et la ligne est signalée.
        MockMultipartFile ko = xlsx(titres,
                new String[]{"", "NOUVEAU" + u, "Un", "M", "", "", "Recrue"},
                new String[]{"", "ERREUR" + u, "Deux", "X", "", "", "Recrue"});
        assertThatThrownBy(() -> importService.importer(ko, "t"))
                .isInstanceOf(PersonnelImportService.ImportRefuse.class)
                .satisfies(e -> assertThat(((PersonnelImportService.ImportRefuse) e).getErreurs())
                        .singleElement().asString().startsWith("ligne 3"));
        assertThat(repository.count()).isEqualTo(avant + 2);

        // Le modèle se télécharge et se relit.
        assertThat(importService.modele()).isNotEmpty();
    }

    @Test
    void accessByRole() throws Exception {
        Dossier d = service.creer(form(null, "ACCES" + unique(), TypePersonnel.RECRUE_CAMPAGNE), "t");
        String fiche = "/dashboard/personnel/" + d.getId();
        Agent rh = agent(AgentRole.GESTIONNAIRE_RH);

        // Les RH gèrent : liste, création, import, fiche avec formulaires.
        for (String p : List.of("/dashboard/personnel", "/dashboard/personnel/new", "/dashboard/personnel/import", fiche + "/edit")) {
            mvc.perform(get(p).with(user(rh.getUsername()).roles("GESTIONNAIRE_RH"))).andExpect(status().isOk());
        }
        assertThat(mvc.perform(get(fiche).with(user(rh.getUsername()).roles("GESTIONNAIRE_RH")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains(d.getNomComplet(), "method=\"post\"");
        // ... mais n'ont pas accès aux foyers ni aux comptes.
        mvc.perform(get("/dashboard").with(user(rh.getUsername()).roles("GESTIONNAIRE_RH"))).andExpect(status().isForbidden());
        mvc.perform(get("/dashboard/agents").with(user(rh.getUsername()).roles("GESTIONNAIRE_RH"))).andExpect(status().isForbidden());

        // Direction générale : pas de dossiers du personnel, ni dans le menu.
        Agent dgRh = agent(AgentRole.DIRECTION_GENERALE);
        for (String p : List.of("/dashboard/personnel", fiche)) {
            mvc.perform(get(p).with(user(dgRh.getUsername()).roles("DIRECTION_GENERALE"))).andExpect(status().isForbidden());
        }
        String accueilDg = mvc.perform(get("/dashboard/stats").with(user(dgRh.getUsername()).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(accueilDg).doesNotContain("Dossiers du personnel", "/dashboard/contrats", "/dashboard/affectations")
                .contains("/dashboard/conges");
        String accueilDgPage = mvc.perform(get("/dashboard/accueil").with(user(dgRh.getUsername()).roles("DIRECTION_GENERALE")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(accueilDgPage).doesNotContain(">Ressources humaines<", "Effectif ONIP / recrutés", "Contrats qui se terminent");

        // DGA Finances et RH (rôle fusionné) : gère les dossiers comme les RH ; le DGA Tech n'y a pas accès.
        Agent dgaRh = agent(AgentRole.DGA_FINANCES);
        for (String p : List.of("/dashboard/personnel", fiche, "/dashboard/personnel/new")) {
            mvc.perform(get(p).with(user(dgaRh.getUsername()).roles("DGA_FINANCES"))).andExpect(status().isOk());
        }
        // DGA Tech : dossiers en lecture seule (pas de création, de modification ni d'import).
        Agent techRh = agent(AgentRole.DGA_TECH);
        for (String p : List.of("/dashboard/personnel", fiche)) {
            String html = mvc.perform(get(p).with(user(techRh.getUsername()).roles("DGA_TECH"))).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(html).as(p).doesNotContain("/dashboard/personnel/new").doesNotContain("/edit\"").doesNotContain("/dashboard/personnel/import");
        }
        mvc.perform(get("/dashboard/personnel/new").with(user(techRh.getUsername()).roles("DGA_TECH"))).andExpect(status().isForbidden());
        mvc.perform(post("/dashboard/personnel").with(user(techRh.getUsername()).roles("DGA_TECH")).with(csrf())).andExpect(status().isForbidden());

        // Superviseur, chef d'équipe et agent : pas d'accès aux dossiers (données personnelles).
        for (AgentRole role : List.of(AgentRole.SUPERVISEUR, AgentRole.CHEF_EQUIPE, AgentRole.AGENT)) {
            mvc.perform(get("/dashboard/personnel").with(user("x@test.local").roles(role.name()))).andExpect(status().isForbidden());
            mvc.perform(get(fiche).with(user("x@test.local").roles(role.name()))).andExpect(status().isForbidden());
        }
    }
}
