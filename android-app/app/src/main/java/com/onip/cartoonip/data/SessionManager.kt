package com.onip.cartoonip.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.onip.cartoonip.data.model.AgentDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Session(
    val baseUrl: String,
    val token: String,
    val agentId: String,
    val username: String,
    val fullName: String,
)

/** Session chiffrée sur l'appareil : URL du serveur, jeton JWT, identité de l'agent connecté. */
class SessionManager(context: Context) {

    // Le Keystore Android ne supporte les clés AES symétriques (requises par MasterKey) qu'à
    // partir de l'API 23 — sur les appareils plus anciens (la tablette terrain tourne en API 21),
    // la génération de la clé plante. On retombe sur des SharedPreferences en clair dans ce cas :
    // moins bien, mais préférable à un crash au démarrage de l'app.
    private val prefs: SharedPreferences = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "carto_onip_session",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } else {
        context.getSharedPreferences("carto_onip_session_legacy", Context.MODE_PRIVATE)
    }

    // Passage du serveur local (adresse IP du bureau) au serveur public : les téléphones qui
    // gardent l'ancienne adresse basculent seuls sur la nouvelle, session et fiches en attente
    // comprises (même serveur, même base, mêmes jetons).
    init {
        val edit = prefs.edit()
        listOf(KEY_BASE_URL, KEY_LAST_BASE_URL).forEach { key ->
            val url = prefs.getString(key, null)?.trim()?.trimEnd('/')
            if (url != null && LEGACY_BASE_URLS.contains(url)) edit.putString(key, DEFAULT_BASE_URL)
        }
        edit.commit()
    }

    private val _session = MutableStateFlow(loadSession())
    val session: StateFlow<Session?> = _session.asStateFlow()

    // Version publiée : toujours l'adresse ONIP, jamais une adresse enregistrée sur l'appareil
    // (sécurité : impossible de faire pointer l'app vers un autre serveur). L'adresse ne se
    // choisit que dans la version de développement (émulateur, poste local).
    var lastBaseUrl: String
        get() = if (!SERVER_EDITABLE) DEFAULT_BASE_URL
            else prefs.getString(KEY_LAST_BASE_URL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_BASE_URL
        set(value) = prefs.edit().putString(KEY_LAST_BASE_URL, value).apply()

    // Identifiant de l'agent dont la session vient d'expirer : l'écran de connexion le
    // pré-remplit et affiche "session expirée". Effacé à la connexion suivante.
    val expiredUsername: String?
        get() = prefs.getString(KEY_EXPIRED_USERNAME, null)

    /** Session refusée par le serveur : on la ferme en gardant l'identifiant pour la reconnexion. */
    fun expire() {
        val username = _session.value?.username ?: return
        // Enregistré avant de fermer la session : l'écran de connexion, qui s'affiche dès la
        // fermeture, doit déjà le trouver.
        prefs.edit().putString(KEY_EXPIRED_USERNAME, username).commit()
        clear()
    }

    // Derniers sites connus de la zone (JSON de List<ZoneSiteOption>), pour remplir la fiche de
    // repérage hors connexion.
    var zoneSitesJson: String?
        get() = prefs.getString(KEY_ZONE_SITES, null)
        set(value) = prefs.edit().putString(KEY_ZONE_SITES, value).apply()

    // Équipe du chef d'équipe (JSON de List<AgentDto>) et date de sa dernière mise à jour, pour
    // afficher « Mon équipe » hors connexion (cf. AppContainer.refreshTeamCache).
    var teamJson: String?
        get() = prefs.getString(KEY_TEAM, null)
        set(value) = prefs.edit().putString(KEY_TEAM, value).apply()

    // Changements faits hors connexion par le chef d'équipe (JSON de List<TeamOp>), envoyés dès
    // que le réseau revient (cf. AppContainer.flushTeamOps).
    var teamOpsJson: String?
        get() = prefs.getString(KEY_TEAM_OPS, null)
        set(value) = prefs.edit().putString(KEY_TEAM_OPS, value).apply()

    // Présences notées hors connexion par le chef d'équipe (JSON de List<AttendanceDay>, une par
    // jour), envoyées dès que le réseau revient (cf. AppContainer.flushAttendance).
    var attendanceOpsJson: String?
        get() = prefs.getString(KEY_ATTENDANCE_OPS, null)
        set(value) = prefs.edit().putString(KEY_ATTENDANCE_OPS, value).apply()

    // Pointage du chef d'équipe fait hors connexion, en attente d'envoi (un seul : le premier du jour).
    var pointageOpJson: String?
        get() = prefs.getString(KEY_POINTAGE_OP, null)
        set(value) = prefs.edit().putString(KEY_POINTAGE_OP, value).apply()

    var teamUpdatedAt: Long
        get() = prefs.getLong(KEY_TEAM_UPDATED_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_TEAM_UPDATED_AT, value).apply()

    // Dernière zone d'affectation connue, pour l'afficher même sans réseau sur le terrain.
    var zoneCode: String?
        get() = prefs.getString(KEY_ZONE_CODE, null)
        set(value) = prefs.edit().putString(KEY_ZONE_CODE, value).apply()

    // Rôle de l'agent connecté (ex. "CHEF_EQUIPE") — sert à restreindre l'accès au Repérage de
    // site sur la page d'accueil (cf. HomeScreen) : réservé au chef d'équipe (et aux comptes
    // admin-tier de test), un AGENT ne voit que l'Adressage.
    var role: String?
        get() = prefs.getString(KEY_ROLE, null)
        set(value) = prefs.edit().putString(KEY_ROLE, value).apply()

    var zonePlace: String?
        get() = prefs.getString(KEY_ZONE_PLACE, null)
        set(value) = prefs.edit().putString(KEY_ZONE_PLACE, value).apply()

    var zoneProvince: String?
        get() = prefs.getString(KEY_ZONE_PROVINCE, null)
        set(value) = prefs.edit().putString(KEY_ZONE_PROVINCE, value).apply()

    var zoneVille: String?
        get() = prefs.getString(KEY_ZONE_VILLE, null)
        set(value) = prefs.edit().putString(KEY_ZONE_VILLE, value).apply()

    // Communes de la zone : SharedPreferences ne stocke pas de liste directement, d'où le join
    // sur un séparateur improbable dans un nom de commune.
    // Zones de travail (JSON de List<ZoneInfo>) : plusieurs pour un chef d'équipe.
    var zonesJson: String?
        get() = prefs.getString(KEY_ZONES, null)
        set(value) = prefs.edit().putString(KEY_ZONES, value).apply()

    var zoneQuartiers: List<String>
        get() = prefs.getString(KEY_ZONE_QUARTIERS, null)?.split(ZONE_COMMUNES_SEPARATOR)?.filter { it.isNotBlank() } ?: emptyList()
        set(value) = prefs.edit().putString(KEY_ZONE_QUARTIERS, value.joinToString(ZONE_COMMUNES_SEPARATOR)).apply()

    var zoneCommunes: List<String>
        get() = prefs.getString(KEY_ZONE_COMMUNES, null)?.split(ZONE_COMMUNES_SEPARATOR)?.filter { it.isNotBlank() } ?: emptyList()
        set(value) = prefs.edit().putString(KEY_ZONE_COMMUNES, value.joinToString(ZONE_COMMUNES_SEPARATOR)).apply()

    fun save(baseUrl: String, token: String, agent: AgentDto) {
        prefs.edit()
            .putString(KEY_BASE_URL, baseUrl)
            .putString(KEY_TOKEN, token)
            .putString(KEY_AGENT_ID, agent.id)
            .putString(KEY_USERNAME, agent.username)
            .putString(KEY_FULL_NAME, agent.fullName)
            .putString(KEY_LAST_BASE_URL, baseUrl)
            .remove(KEY_EXPIRED_USERNAME)
            .apply()
        _session.value = loadSession()
        refreshPurged()
    }

    // Données synchronisées puis effacées de l'appareil après 24 h (cf. SecureSync.purgeSynced),
    // comptées par agent pour que l'accueil affiche le vrai total envoyé. Non effacées à la
    // déconnexion (compteur propre à chaque identifiant).
    data class PurgedCounts(val households: Int = 0, val sites: Int = 0)

    private val _purged = MutableStateFlow(loadPurged())
    val purged: StateFlow<PurgedCounts> = _purged.asStateFlow()

    private fun purgedKey(kind: String) = "purged_${kind}_" + (prefs.getString(KEY_USERNAME, null) ?: "anonyme")

    private fun loadPurged() = PurgedCounts(prefs.getInt(purgedKey("households"), 0), prefs.getInt(purgedKey("sites"), 0))

    fun addPurged(households: Int, sites: Int) {
        val next = PurgedCounts(_purged.value.households + households, _purged.value.sites + sites)
        prefs.edit()
            .putInt(purgedKey("households"), next.households)
            .putInt(purgedKey("sites"), next.sites)
            .apply()
        _purged.value = next
    }

    /** Recharge les compteurs de l'agent connecté (après une connexion). */
    fun refreshPurged() {
        _purged.value = loadPurged()
    }

    fun clear() {
        prefs.edit()
            .remove(KEY_BASE_URL).remove(KEY_TOKEN).remove(KEY_AGENT_ID)
            .remove(KEY_USERNAME).remove(KEY_FULL_NAME)
            .remove(KEY_ZONE_CODE).remove(KEY_ZONE_PLACE)
            .remove(KEY_ZONE_PROVINCE).remove(KEY_ZONE_VILLE).remove(KEY_ZONE_COMMUNES).remove(KEY_ZONE_QUARTIERS).remove(KEY_ZONES)
            .remove(KEY_ROLE).remove(KEY_ZONE_SITES).remove(KEY_TEAM).remove(KEY_TEAM_UPDATED_AT).remove(KEY_TEAM_OPS).remove(KEY_ATTENDANCE_OPS).remove(KEY_POINTAGE_OP)
            .apply()
        _session.value = null
    }

    private fun loadSession(): Session? {
        val baseUrl = prefs.getString(KEY_BASE_URL, null) ?: return null
        val token = prefs.getString(KEY_TOKEN, null) ?: return null
        val agentId = prefs.getString(KEY_AGENT_ID, null) ?: return null
        val username = prefs.getString(KEY_USERNAME, null) ?: return null
        val fullName = prefs.getString(KEY_FULL_NAME, null) ?: return null
        return Session(if (SERVER_EDITABLE) baseUrl else DEFAULT_BASE_URL, token, agentId, username, fullName)
    }

    companion object {
        /**
         * Adresse du serveur ONIP proposée à la connexion. Les tablettes qui utilisaient encore
         * une ancienne adresse (serveur du bureau) passent seules à celle-ci après la mise à jour.
         */
        val DEFAULT_BASE_URL: String = com.onip.cartoonip.BuildConfig.DEFAULT_SERVER_URL
        // Adresse du serveur modifiable seulement dans la version de développement.
        val SERVER_EDITABLE = com.onip.cartoonip.BuildConfig.DEBUG
        private val LEGACY_BASE_URLS = setOf("https://172.16.0.214", "http://172.16.0.214", "http://172.16.0.214:8080")
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_ZONE_CODE = "zone_code"
        private const val KEY_EXPIRED_USERNAME = "expired_username"
        private const val KEY_ZONE_PLACE = "zone_place"
        private const val KEY_ZONE_PROVINCE = "zone_province"
        private const val KEY_ZONE_VILLE = "zone_ville"
        private const val KEY_ZONE_COMMUNES = "zone_communes"
        private const val KEY_ZONE_QUARTIERS = "zone_quartiers"
        private const val KEY_ZONES = "zones"
        private const val KEY_ROLE = "role"
        private const val KEY_ZONE_SITES = "zone_sites"
        private const val KEY_TEAM = "team"
        private const val KEY_TEAM_UPDATED_AT = "team_updated_at"
        private const val KEY_TEAM_OPS = "team_ops"
        private const val KEY_ATTENDANCE_OPS = "attendance_ops"
        private const val KEY_POINTAGE_OP = "pointage_op"
        private const val ZONE_COMMUNES_SEPARATOR = "|||"
        private const val KEY_TOKEN = "token"
        private const val KEY_AGENT_ID = "agent_id"
        private const val KEY_USERNAME = "username"
        private const val KEY_FULL_NAME = "full_name"
        private const val KEY_LAST_BASE_URL = "last_base_url"
    }
}
