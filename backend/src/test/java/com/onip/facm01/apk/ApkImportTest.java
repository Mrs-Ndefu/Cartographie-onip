package com.onip.facm01.apk;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// L'administrateur importe l'APK dans les Paramètres : vérifié, rangé dans le dossier du serveur,
// publié ; le bouton « Télécharger » de l'accueil donne cette version, sans compte.
@SpringBootTest(properties = "app.apk.dir=target/test-apk")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApkImportTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ApkService service;
    @Autowired
    ApkVersionRepository versions;
    @Autowired
    AgentRepository agents;
    @Autowired
    com.onip.facm01.agent.MobileAppTracker tracker;

    private Agent compte(AgentRole role) {
        return agents.save(new Agent(UUID.randomUUID(), "apk." + UUID.randomUUID().toString().substring(0, 8) + "@test.local",
                "x", "APK " + role.name(), role));
    }

    private static byte[] apk(String contenu) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            z.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            z.write(contenu.getBytes(StandardCharsets.UTF_8));
            z.putNextEntry(new ZipEntry("classes.dex"));
            z.write(new byte[]{1, 2, 3});
        }
        return b.toByteArray();
    }

    @Test
    void importPublicationEtTelechargement() throws Exception {
        Agent admin = compte(AgentRole.ADMIN);
        Agent tech = compte(AgentRole.DGA_TECH);
        int base = versions.findFirstByOrderByVersionCodeDesc().map(ApkVersion::getVersionCode).orElse(0);
        byte[] v1 = apk("v1");
        MockMultipartFile f1 = new MockMultipartFile("fichier", "app-release.apk", "application/vnd.android.package-archive", v1);

        // Un autre profil n'importe pas.
        mvc.perform(multipart("/dashboard/parametres/apk").file(f1).param("version", "3.0").param("code", String.valueOf(base + 1))
                .with(user(tech.getUsername()).roles("DGA_TECH")).with(csrf())).andExpect(status().isForbidden());
        // Un faux APK est refusé.
        mvc.perform(multipart("/dashboard/parametres/apk")
                .file(new MockMultipartFile("fichier", "faux.apk", "application/octet-stream", "pas un zip".getBytes()))
                .param("version", "3.0").param("code", String.valueOf(base + 1))
                .with(user(admin.getUsername()).roles("ADMIN")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andExpect(flash().attribute("error", "Ce fichier n'est pas une application Android (APK) valide."));

        // L'administrateur (en lecture seule ailleurs) importe : rangé dans le dossier, publié.
        mvc.perform(multipart("/dashboard/parametres/apk").file(f1).param("version", "3.0").param("code", String.valueOf(base + 1))
                .with(user(admin.getUsername()).roles("ADMIN")).with(csrf())).andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("success"));
        ApkVersion a = service.actif().orElseThrow();
        assertThat(a.getVersionName()).isEqualTo("3.0");
        assertThat(Files.readAllBytes(service.fichier(a).orElseThrow())).isEqualTo(v1);
        assertThat(service.dossier().toString()).endsWith("target/test-apk");

        // Téléchargement public de la version publiée ; l'app voit la mise à jour.
        byte[] recu = mvc.perform(get("/telecharger/application")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/vnd.android.package-archive"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("adressage-onip-3.0.apk")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(recu).isEqualTo(v1);
        var latest = tracker.latest();
        assertThat(latest.versionName()).isEqualTo("3.0");
        assertThat(latest.downloadUrl()).startsWith("https://").endsWith("/telecharger/application");
        // Bouton sur la page de connexion.
        assertThat(mvc.perform(get("/login")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("/telecharger/application").contains("version 3.0");

        // Numéro de version plus petit : refusé.
        mvc.perform(multipart("/dashboard/parametres/apk").file(new MockMultipartFile("fichier", "b.apk", null, apk("b")))
                .param("version", "2.9").param("code", String.valueOf(base + 1))
                .with(user(admin.getUsername()).roles("ADMIN")).with(csrf()))
                .andExpect(flash().attribute("error", org.hamcrest.Matchers.containsString("doit dépasser")));
        // Nouvelle version, puis retour à l'ancienne, puis suppression de la nouvelle.
        mvc.perform(multipart("/dashboard/parametres/apk").file(new MockMultipartFile("fichier", "c.apk", null, apk("v2")))
                .param("version", "3.1").param("code", String.valueOf(base + 2))
                .with(user(admin.getUsername()).roles("ADMIN")).with(csrf())).andExpect(flash().attributeExists("success"));
        ApkVersion b = service.actif().orElseThrow();
        assertThat(b.getVersionName()).isEqualTo("3.1");
        mvc.perform(post("/dashboard/parametres/apk/" + b.getId() + "/supprimer")
                .with(user(admin.getUsername()).roles("ADMIN")).with(csrf())).andExpect(flash().attributeExists("error"));
        mvc.perform(post("/dashboard/parametres/apk/" + a.getId() + "/publier")
                .with(user(admin.getUsername()).roles("ADMIN")).with(csrf())).andExpect(flash().attributeExists("success"));
        assertThat(service.actif().orElseThrow().getId()).isEqualTo(a.getId());
        mvc.perform(post("/dashboard/parametres/apk/" + b.getId() + "/supprimer")
                .with(user(admin.getUsername()).roles("ADMIN")).with(csrf())).andExpect(flash().attributeExists("success"));
        assertThat(versions.findById(b.getId())).isEmpty();
        assertThat(Files.exists(service.dossier().resolve(b.getFichier()))).isFalse();

        // Page Paramètres : formulaire pour l'administrateur, pas pour le DGA Tech.
        assertThat(mvc.perform(get("/dashboard/parametres").with(user(admin.getUsername()).roles("ADMIN")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("Importer et publier");
        assertThat(mvc.perform(get("/dashboard/parametres").with(user(tech.getUsername()).roles("DGA_TECH")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("Importer et publier").contains("Version publiée");
    }
}
