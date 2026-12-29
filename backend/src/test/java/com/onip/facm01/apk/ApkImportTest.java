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

    /** Manifeste Android binaire minimal (pool UTF-16, table des ressources, élément manifest). */
    static byte[] manifeste(int code, String nom) {
        String[] chaines = {"versionCode", "versionName", "manifest", nom};
        java.io.ByteArrayOutputStream textes = new java.io.ByteArrayOutputStream();
        int[] offsets = new int[chaines.length];
        for (int i = 0; i < chaines.length; i++) {
            offsets[i] = textes.size();
            byte[] c = chaines[i].getBytes(StandardCharsets.UTF_16LE);
            textes.write(chaines[i].length() & 0xff);
            textes.write(chaines[i].length() >> 8);
            textes.writeBytes(c);
            textes.write(0);
            textes.write(0);
        }
        while (textes.size() % 4 != 0) textes.write(0);
        int poolTaille = 28 + 4 * chaines.length + textes.size();
        int elementTaille = 16 + 20 + 20 * 2;
        int total = 8 + poolTaille + 16 + elementTaille;
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(total).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) 3).putShort((short) 8).putInt(total);
        b.putShort((short) 1).putShort((short) 28).putInt(poolTaille).putInt(chaines.length).putInt(0).putInt(0)
                .putInt(28 + 4 * chaines.length).putInt(0);
        for (int o : offsets) b.putInt(o);
        b.put(textes.toByteArray());
        b.putShort((short) 0x180).putShort((short) 8).putInt(16).putInt(0x0101021b).putInt(0x0101021c);
        b.putShort((short) 0x102).putShort((short) 16).putInt(elementTaille).putInt(1).putInt(-1);
        b.putInt(-1).putInt(2).putShort((short) 20).putShort((short) 20).putShort((short) 2)
                .putShort((short) 0).putShort((short) 0).putShort((short) 0);
        b.putInt(-1).putInt(0).putInt(-1).putShort((short) 8).put((byte) 0).put((byte) 0x10).putInt(code);
        b.putInt(-1).putInt(1).putInt(3).putShort((short) 8).put((byte) 0).put((byte) 0x03).putInt(3);
        return b.array();
    }

    private static byte[] apk(int code, String nom) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            z.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            z.write(manifeste(code, nom));
            z.putNextEntry(new ZipEntry("classes.dex"));
            z.write(new byte[]{1, 2, 3});
        }
        return b.toByteArray();
    }

    // Lecture sur un vrai APK compilé du projet, s'il a été construit sur ce poste.
    @Test
    void versionLueDansUnVraiApk() throws Exception {
        java.nio.file.Path vrai = java.nio.file.Path.of("../android-app/app/build/outputs/apk/debug/app-debug.apk");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(vrai));
        ApkManifest.Version v = ApkService.verifierApk(vrai);
        assertThat(v.code()).isPositive();
        assertThat(v.name()).startsWith("2.");
    }

    @Test
    void importPublicationEtTelechargement() throws Exception {
        Agent admin = compte(AgentRole.ADMIN);
        Agent tech = compte(AgentRole.DGA_TECH);
        int base = versions.findFirstByOrderByVersionCodeDesc().map(ApkVersion::getVersionCode).orElse(0);
        byte[] v1 = apk(base + 1, "3.0");
        MockMultipartFile f1 = new MockMultipartFile("fichier", "app-release.apk", "application/vnd.android.package-archive", v1);

        // Un autre profil n'importe pas.
        mvc.perform(multipart("/dashboard/parametres/apk").file(f1)
                .with(user(tech.getUsername()).roles("DGA_TECH")).with(csrf())).andExpect(status().isForbidden());
        // Un faux APK est refusé.
        mvc.perform(multipart("/dashboard/parametres/apk")
                .file(new MockMultipartFile("fichier", "faux.apk", "application/octet-stream", "pas un zip".getBytes()))
                .with(user(admin.getUsername()).roles("ADMIN")).with(csrf()))
                .andExpect(status().is3xxRedirection()).andExpect(flash().attribute("error", "Ce fichier n'est pas une application Android (APK) valide."));

        // L'administrateur (en lecture seule ailleurs) importe : version lue dans l'APK, rangé, publié.
        mvc.perform(multipart("/dashboard/parametres/apk").file(f1)
                .with(user(admin.getUsername()).roles("ADMIN")).with(csrf())).andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("success"));
        ApkVersion a = service.actif().orElseThrow();
        assertThat(a.getVersionName()).isEqualTo("3.0");
        assertThat(a.getVersionCode()).isEqualTo(base + 1);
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
        // Bouton sur l'accueil : administrateurs, super admins et superviseurs ; rien sur la page de connexion.
        assertThat(mvc.perform(get("/login")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("/telecharger/application");
        assertThat(mvc.perform(get("/dashboard/accueil").with(user(admin.getUsername()).roles("ADMIN")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("/telecharger/application");
        Agent sup = compte(AgentRole.SUPERVISEUR);
        assertThat(mvc.perform(get("/dashboard/accueil").with(user(sup.getUsername()).roles("SUPERVISEUR")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("/telecharger/application");
        assertThat(mvc.perform(get("/dashboard/accueil").with(user(tech.getUsername()).roles("DGA_TECH")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("/telecharger/application");

        // Même numéro de version (APK pas plus récent) : refusé.
        mvc.perform(multipart("/dashboard/parametres/apk").file(new MockMultipartFile("fichier", "b.apk", null, apk(base + 1, "2.9")))
                .with(user(admin.getUsername()).roles("ADMIN")).with(csrf()))
                .andExpect(flash().attribute("error", org.hamcrest.Matchers.containsString("plus récente")));
        // Nouvelle version, puis retour à l'ancienne, puis suppression de la nouvelle.
        mvc.perform(multipart("/dashboard/parametres/apk").file(new MockMultipartFile("fichier", "c.apk", null, apk(base + 2, "3.1")))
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

        // Page Paramètres : formulaire pour l'administrateur.
        assertThat(mvc.perform(get("/dashboard/parametres").with(user(admin.getUsername()).roles("ADMIN")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("Importer et publier");
        // Les autres profils n'ont pas la page Paramètres.
        mvc.perform(get("/dashboard/parametres").with(user(tech.getUsername()).roles("DGA_TECH"))).andExpect(status().isForbidden());
    }
}
