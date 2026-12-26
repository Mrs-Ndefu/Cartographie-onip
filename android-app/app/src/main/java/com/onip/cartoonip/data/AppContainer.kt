package com.onip.cartoonip.data

import android.content.Context
import com.onip.cartoonip.data.model.ActiveRequest
import com.onip.cartoonip.data.model.AgentDto
import com.onip.cartoonip.data.model.AttendanceDay
import com.onip.cartoonip.data.model.TeamOp
import com.onip.cartoonip.data.model.TerritoryRequest
import com.onip.cartoonip.data.model.AgentZone
import com.onip.cartoonip.data.model.ZoneInfo
import com.onip.cartoonip.data.model.ZoneSiteOption
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.onip.cartoonip.data.network.ApiServices
import com.onip.cartoonip.data.network.buildRetrofit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import retrofit2.Retrofit

object AppContainer {

    lateinit var sessionManager: SessionManager
        private set

    lateinit var captureStore: CaptureStore
        private set

    lateinit var siteStore: SiteStore
        private set

    lateinit var appContext: Context
        private set

    // Mise en cache légère de la photo de profil de l'agent connecté (affichée dans la barre du
    // haut) — pas persistée : rechargée depuis /api/me au démarrage et mise à jour après upload.
    private val _agentPhoto = MutableStateFlow<String?>(null)
    val agentPhoto: StateFlow<String?> = _agentPhoto.asStateFlow()

    fun setAgentPhoto(photoDataUrl: String?) {
        _agentPhoto.value = photoDataUrl
    }

    // Rôle de l'agent connecté — restreint l'accès au Repérage de site sur la page d'accueil
    // (cf. HomeScreen) : CHEF_EQUIPE (et admin-tier) y a accès, un AGENT non.
    private val _agentRole = MutableStateFlow<String?>(null)
    val agentRole: StateFlow<String?> = _agentRole.asStateFlow()

    fun setAgentRole(role: String?) {
        _agentRole.value = role
        sessionManager.role = role
    }

    // Zone d'affectation de l'agent connecté : rechargée depuis /api/me (l'ADMIN ou le superviseur
    // peut la changer à tout moment) et gardée en session pour rester visible hors connexion.
    private val _agentZone = MutableStateFlow<AgentZone?>(null)
    val agentZone: StateFlow<AgentZone?> = _agentZone.asStateFlow()

    fun setAgentZone(
        code: String?,
        place: String?,
        province: String? = null,
        ville: String? = null,
        communes: List<String> = emptyList(),
        quartiers: List<String> = emptyList(),
        zones: List<ZoneInfo> = emptyList(),
    ) {
        _agentZone.value = if (code.isNullOrBlank()) null else AgentZone(code, place.orEmpty(), province, ville, communes, quartiers, zones)
        sessionManager.zonesJson = Gson().toJson(zones)
        sessionManager.zoneCode = code
        sessionManager.zonePlace = place
        sessionManager.zoneProvince = province
        sessionManager.zoneVille = ville
        sessionManager.zoneCommunes = communes
        sessionManager.zoneQuartiers = quartiers
    }

    // Sites de la zone de l'agent (fiche de repérage du chef d'équipe) : chargés depuis le cache
    // au démarrage, puis rafraîchis depuis le serveur à l'ouverture de la fiche.
    private val _zoneSites = MutableStateFlow<List<ZoneSiteOption>>(emptyList())
    val zoneSites: StateFlow<List<ZoneSiteOption>> = _zoneSites.asStateFlow()

    /** Recharge les sites de la zone depuis le serveur ; sans réseau, garde la dernière liste. */
    suspend fun refreshZoneSites() {
        val sites = runCatching { api().agent.zoneSites() }.getOrNull() ?: return
        _zoneSites.value = sites
        sessionManager.zoneSitesJson = Gson().toJson(sites)
    }

    private fun cachedZones(): List<ZoneInfo> {
        val json = sessionManager.zonesJson ?: return emptyList()
        return runCatching {
            Gson().fromJson<List<ZoneInfo>>(json, object : TypeToken<List<ZoneInfo>>() {}.type)
        }.getOrNull().orEmpty()
    }

    /** Équipe gardée sur l'appareil (chef d'équipe), avec l'heure de sa mise à jour (0 = jamais). */
    fun cachedTeam(): Pair<List<AgentDto>, Long> {
        val json = sessionManager.teamJson ?: return emptyList<AgentDto>() to 0L
        val agents = runCatching {
            Gson().fromJson<List<AgentDto>>(json, object : TypeToken<List<AgentDto>>() {}.type)
        }.getOrNull().orEmpty()
        return agents to sessionManager.teamUpdatedAt
    }

    fun saveTeam(agents: List<AgentDto>) {
        sessionManager.teamJson = Gson().toJson(agents)
        sessionManager.teamUpdatedAt = System.currentTimeMillis()
    }

    /** Recharge l'équipe depuis le serveur (après envoi des changements en attente) et la garde
     *  sur l'appareil ; sans réseau, garde l'ancienne. */
    suspend fun refreshTeamCache(): List<AgentDto>? {
        flushAttendance()
        flushTeamOps()
        if (pendingTeamOps().isNotEmpty()) return null
        val agents = runCatching { api().team.list() }.getOrNull() ?: return null
        saveTeam(agents)
        return agents
    }

    /** Présences notées hors connexion, en attente d'envoi (une par jour). */
    fun pendingAttendance(): List<AttendanceDay> {
        val json = sessionManager.attendanceOpsJson ?: return emptyList()
        return runCatching {
            Gson().fromJson<List<AttendanceDay>>(json, object : TypeToken<List<AttendanceDay>>() {}.type)
        }.getOrNull().orEmpty()
    }

    /** Garde les présences d'un jour à envoyer plus tard (remplace celles déjà gardées pour ce jour). */
    fun queueAttendance(day: AttendanceDay) {
        val days = pendingAttendance().filterNot { it.date == day.date } + day
        sessionManager.attendanceOpsJson = Gson().toJson(days)
    }

    /**
     * Envoie les présences notées hors connexion. S'arrête au premier problème de réseau ; un jour
     * refusé par le serveur (trop ancien, agent changé d'équipe…) est abandonné et son message renvoyé.
     */
    /** Pointage du chef fait hors connexion, pas encore envoyé (ou null). */
    fun pendingPointage(): com.onip.cartoonip.data.model.PointageRequest? =
        sessionManager.pointageOpJson?.let {
            runCatching { Gson().fromJson(it, com.onip.cartoonip.data.model.PointageRequest::class.java) }.getOrNull()
        }

    fun queuePointage(request: com.onip.cartoonip.data.model.PointageRequest) {
        // Le premier pointage fait foi : on ne remplace pas celui déjà gardé.
        if (pendingPointage() == null) sessionManager.pointageOpJson = Gson().toJson(request)
    }

    /** Envoie le pointage gardé hors connexion ; renvoie le pointage enregistré, ou null. */
    suspend fun flushPointage(): com.onip.cartoonip.data.model.Pointage? {
        val pending = pendingPointage() ?: return null
        return try {
            api().team.pointer(pending).also { sessionManager.pointageOpJson = null }
        } catch (e: java.io.IOException) {
            null
        } catch (e: retrofit2.HttpException) {
            if (e.code() != 401) sessionManager.pointageOpJson = null
            null
        }
    }

    suspend fun flushAttendance(): List<String> {
        flushPointage()
        val refused = mutableListOf<String>()
        var remaining = pendingAttendance()
        while (remaining.isNotEmpty()) {
            val day = remaining.first()
            try {
                api().team.markAttendance(day)
            } catch (e: java.io.IOException) {
                break
            } catch (e: retrofit2.HttpException) {
                if (e.code() == 401) break
                refused += "Présences du ${day.date} refusées par le serveur (erreur ${e.code()})."
            }
            remaining = remaining.drop(1)
            sessionManager.attendanceOpsJson = Gson().toJson(remaining)
        }
        return refused
    }

    fun pendingTeamOps(): List<TeamOp> {
        val json = sessionManager.teamOpsJson ?: return emptyList()
        return runCatching {
            Gson().fromJson<List<TeamOp>>(json, object : TypeToken<List<TeamOp>>() {}.type)
        }.getOrNull().orEmpty()
    }

    /** Garde un changement d'équipe à envoyer plus tard (remplace le précédent du même type). */
    fun queueTeamOp(op: TeamOp) {
        val ops = pendingTeamOps().filterNot { it.agentId == op.agentId && it.type == op.type } + op
        sessionManager.teamOpsJson = Gson().toJson(ops)
    }

    /**
     * Envoie les changements d'équipe faits hors connexion, dans l'ordre. S'arrête au premier
     * problème de réseau (le reste attend) ; un changement refusé par le serveur est abandonné et
     * son message renvoyé.
     */
    suspend fun flushTeamOps(): List<String> {
        val refused = mutableListOf<String>()
        var remaining = pendingTeamOps()
        while (remaining.isNotEmpty()) {
            val op = remaining.first()
            try {
                if (op.type == "active") api().team.active(op.agentId, ActiveRequest(op.active))
                else api().team.territory(op.agentId, TerritoryRequest(op.communes, op.quartiers, op.zoneId))
            } catch (e: java.io.IOException) {
                break
            } catch (e: retrofit2.HttpException) {
                if (e.code() == 401) break
                refused += "${op.agentName} : changement refusé par le serveur (erreur ${e.code()})."
            }
            remaining = remaining.drop(1)
            sessionManager.teamOpsJson = Gson().toJson(remaining)
        }
        return refused
    }

    fun clearZoneSites() {
        _zoneSites.value = emptyList()
    }

    private fun loadCachedZoneSites(): List<ZoneSiteOption> {
        val json = sessionManager.zoneSitesJson ?: return emptyList()
        return runCatching {
            Gson().fromJson<List<ZoneSiteOption>>(json, object : TypeToken<List<ZoneSiteOption>>() {}.type)
        }.getOrNull().orEmpty()
    }

    // Jeton refusé par le serveur : on ferme la session (l'écran de connexion s'affiche, cf.
    // CartoOnipNavHost). Les foyers enregistrés sur l'appareil ne sont pas touchés ; leur
    // synchronisation reprend après la reconnexion.
    private fun onSessionExpired() {
        if (sessionManager.session.value == null) return
        sessionManager.expire()
        _agentPhoto.value = null
        _agentZone.value = null
        _agentRole.value = null
        _zoneSites.value = emptyList()
    }

    /** Met à jour photo, zone et rôle d'après la fiche de l'agent renvoyée par le serveur. */
    fun applyAgent(agent: AgentDto) {
        setAgentPhoto(agent.photoDataUrl)
        setAgentZone(
            agent.zoneCode, agent.zonePlace, agent.zoneProvince, agent.zoneVille,
            agent.zoneCommunes.orEmpty(), agent.zoneQuartiers.orEmpty(), agent.zones.orEmpty(),
        )
        setAgentRole(agent.role)
    }

    private var retrofit: Retrofit? = null
    private var cachedBaseUrl: String? = null
    private var initialized = false

    /**
     * Dernière version publiée de l'app, gardée sur l'appareil : la proposition de mise à jour
     * reste affichée hors connexion, jusqu'à l'installation de cette version.
     */
    fun cachedLatestApp(): com.onip.cartoonip.data.model.LatestAppDto? {
        val p = appContext.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)
        val code = p.getInt("versionCode", 0)
        val name = p.getString("versionName", null)
        val url = p.getString("downloadUrl", null)
        return if (code > 0 && name != null && url != null) com.onip.cartoonip.data.model.LatestAppDto(code, name, url) else null
    }

    fun saveLatestApp(latest: com.onip.cartoonip.data.model.LatestAppDto) {
        appContext.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE).edit()
            .putInt("versionCode", latest.versionCode)
            .putString("versionName", latest.versionName)
            .putString("downloadUrl", latest.downloadUrl)
            .apply()
    }

    private const val UPDATE_PREFS = "app_update"

    fun init(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        // Référentiel provinces/villes/communes/quartiers (assets/drc-geo.json).
        DrcGeo.load(appContext)
        sessionManager = SessionManager(appContext)
        captureStore = CaptureStore(appContext)
        siteStore = SiteStore(appContext)
        sessionManager.zoneCode?.let {
            _agentZone.value = AgentZone(
                it, sessionManager.zonePlace.orEmpty(),
                sessionManager.zoneProvince, sessionManager.zoneVille, sessionManager.zoneCommunes,
                sessionManager.zoneQuartiers,
                cachedZones(),
            )
        }
        _agentRole.value = sessionManager.role
        _zoneSites.value = loadCachedZoneSites()
        initialized = true
        // Données envoyées depuis plus de 24 h : effacées de l'appareil (cf. SecureSync).
        SecureSync.purgeSynced()
    }

    fun apiFor(baseUrl: String): ApiServices {
        if (retrofit == null || cachedBaseUrl != baseUrl) {
            retrofit = buildRetrofit(
                baseUrl,
                tokenProvider = { sessionManager.session.value?.token },
                onUnauthorized = ::onSessionExpired,
            )
            cachedBaseUrl = baseUrl
        }
        return ApiServices(retrofit!!)
    }

    fun api(): ApiServices {
        val baseUrl = sessionManager.session.value?.baseUrl
            ?: error("Aucune session active : appelez apiFor() avant la connexion.")
        return apiFor(baseUrl)
    }
}
