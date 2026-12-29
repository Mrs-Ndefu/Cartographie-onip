package com.onip.facm01.agent;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Version de l'application mobile utilisée par chaque compte, et adresse par laquelle elle joint
 * le serveur. L'app (2.7 et suivantes) envoie sa version dans les en-têtes X-App-Version-* ; une
 * app plus ancienne n'envoie rien et est reconnue à son client HTTP (okhttp). Relevé à la
 * connexion et à chaque ouverture de l'accueil (GET /api/me) : le tableau de bord liste ainsi
 * les tablettes à mettre à jour, et l'app compare sa version à {@link #latest()}.
 */
@Component
public class MobileAppTracker {

    public static final String VERSION_CODE_HEADER = "X-App-Version-Code";
    public static final String VERSION_NAME_HEADER = "X-App-Version-Name";

    private static final DateTimeFormatter SEEN_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
            .withZone(ZoneId.of("Africa/Kinshasa"));

    /** Dernière version publiée de l'app, et où la télécharger. */
    public record Latest(int versionCode, String versionName, String downloadUrl) {
    }

    /** Dernier usage connu de l'app pour un compte. */
    public record Usage(String version, String host, Instant seenAt, boolean outdated, String reason) {
        public String seenText() {
            return SEEN_FORMAT.format(seenAt);
        }
    }

    private final JdbcTemplate jdbc;
    private final Latest latest;
    private final String origine;
    private final Set<String> legacyHosts;

    public MobileAppTracker(
            JdbcTemplate jdbc,
            @Value("${app.mobile.latest-version-code:19}") int latestCode,
            @Value("${app.mobile.latest-version-name:2.8}") String latestName,
            @Value("${app.mobile.download-url:https://adressage.onip.gouv.cd/download/index.html}") String downloadUrl,
            @Value("${app.mobile.legacy-hosts:172.16.0.214}") String legacyHosts) {
        this.jdbc = jdbc;
        this.latest = new Latest(latestCode, latestName, downloadUrl);
        java.net.URI u = java.net.URI.create(downloadUrl);
        this.origine = u.getScheme() + "://" + u.getRawAuthority();
        this.legacyHosts = Arrays.stream(legacyHosts.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }

    /**
     * Dernière version : l'APK publié depuis les Paramètres s'il y en a un (téléchargé par
     * /telecharger/application), sinon celle de la configuration.
     */
    public Latest latest() {
        try {
            List<Latest> l = jdbc.query("SELECT version_code, version_name FROM applications_apk WHERE actif = true",
                    (rs, i) -> new Latest(rs.getInt(1), rs.getString(2), origine + "/telecharger/application"));
            if (!l.isEmpty()) return l.get(0);
        } catch (org.springframework.dao.DataAccessException e) {
            // Table pas encore créée : version de la configuration.
        }
        return latest;
    }

    /** Requête venue de l'app Android (et non de l'app web ou d'un navigateur). */
    public static boolean isMobileApp(HttpServletRequest request) {
        if (request.getHeader(VERSION_CODE_HEADER) != null) return true;
        String agent = request.getHeader("User-Agent");
        return agent != null && agent.toLowerCase(Locale.ROOT).startsWith("okhttp");
    }

    /** Enregistre la version et l'adresse utilisées par ce compte, si la requête vient de l'app. */
    public void record(UUID agentId, HttpServletRequest request) {
        if (agentId == null || !isMobileApp(request)) return;
        Integer code = parseCode(request.getHeader(VERSION_CODE_HEADER));
        String name = code == null ? null : clean(request.getHeader(VERSION_NAME_HEADER), 20);
        String host = clean(request.getServerName(), 100);
        jdbc.update("UPDATE agents SET app_version_code = ?, app_version_name = ?, app_host = ?, app_seen_at = ? WHERE id = ?",
                code, name, host == null ? null : host.toLowerCase(Locale.ROOT), Timestamp.from(Instant.now()), agentId);
    }

    /** Dernier usage connu du compte, ou null s'il ne s'est jamais connecté depuis l'app depuis ce relevé. */
    public Usage usage(Agent agent) {
        if (agent.getAppSeenAt() == null) return null;
        Integer code = agent.getAppVersionCode();
        String host = agent.getAppHost();
        List<String> reasons = new ArrayList<>();
        String version;
        if (code == null) {
            version = "2.6 ou avant";
            reasons.add("installer la version " + latest.versionName());
        } else {
            version = agent.getAppVersionName() != null ? agent.getAppVersionName() : String.valueOf(code);
            if (code < latest.versionCode()) reasons.add("installer la version " + latest.versionName());
        }
        boolean legacyHost = host != null && legacyHosts.contains(host);
        if (legacyHost && reasons.isEmpty()) reasons.add("se reconnecter avec la nouvelle adresse");
        boolean outdated = !reasons.isEmpty();
        String reason = outdated ? String.join(" ; ", reasons) : null;
        if (reason != null) reason = Character.toUpperCase(reason.charAt(0)) + reason.substring(1);
        return new Usage(version, host, agent.getAppSeenAt(), outdated, reason);
    }

    private static Integer parseCode(String value) {
        if (value == null) return null;
        try {
            int code = Integer.parseInt(value.trim());
            return code > 0 && code < 1_000_000 ? code : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String clean(String value, int max) {
        if (value == null) return null;
        String v = value.trim().replaceAll("[^\\p{Alnum}._:-]", "");
        if (v.isEmpty()) return null;
        return v.length() > max ? v.substring(0, max) : v;
    }
}
