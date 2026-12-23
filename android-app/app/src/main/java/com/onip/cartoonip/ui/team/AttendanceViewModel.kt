package com.onip.cartoonip.ui.team

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onip.cartoonip.data.AppContainer
import com.onip.cartoonip.data.model.AgentDto
import com.onip.cartoonip.data.model.AttendanceDay
import com.onip.cartoonip.data.model.AttendanceEntry
import com.onip.cartoonip.data.LocationHelper
import com.onip.cartoonip.data.model.Pointage
import com.onip.cartoonip.data.model.PointageRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException
import java.time.LocalDate

/** Statuts proposés, dans l'ordre des boutons (codes attendus par le serveur). */
enum class Presence(val code: String, val label: String) {
    PRESENT("PRESENT", "Présent"),
    RETARD("RETARD", "Retard"),
    ABSENT("ABSENT", "Absent"),
    EXCUSE("EXCUSE", "Justifié");

    companion object {
        fun of(code: String?) = entries.firstOrNull { it.code == code }
    }
}

data class AttendanceUiState(
    val date: LocalDate = LocalDate.now(),
    val agents: List<AgentDto> = emptyList(),
    val statuses: Map<String, Presence> = emptyMap(),
    val notes: Map<String, String> = emptyMap(),
    // Heure à laquelle chaque présence enregistrée a été notée (HH:mm).
    val heures: Map<String, String> = emptyMap(),
    val loading: Boolean = true,
    val saving: Boolean = false,
    val offline: Boolean = false,
    // Présences de ce jour gardées sur le téléphone, pas encore envoyées.
    val pending: Boolean = false,
    // Modifiées à l'écran depuis le dernier enregistrement.
    val dirty: Boolean = false,
    val message: String? = null,
    val error: String? = null,
) {
    val markedCount get() = agents.count { statuses[it.id] != null }
    val allMarked get() = agents.isNotEmpty() && markedCount == agents.size
    val isToday get() = date == LocalDate.now()
    val canGoBack get() = date.isAfter(LocalDate.now().minusDays(JOURS_RATTRAPAGE.toLong()))
    fun count(p: Presence) = agents.count { statuses[it.id] == p }
}

/** Pointage du chef d'équipe lui-même, pour aujourd'hui. */
data class PointageUi(
    val pointage: Pointage? = null,
    // Pointé hors connexion : l'heure de l'appui est gardée, envoi dès que le réseau revient.
    val enAttente: String? = null,
    val enCours: Boolean = false,
    val chargement: Boolean = true,
) {
    val pointe get() = pointage?.status != null || enAttente != null
}

// Comme le serveur : aujourd'hui ou l'un des 7 derniers jours.
const val JOURS_RATTRAPAGE = 7

/**
 * Présences du jour, notées par le chef d'équipe pour ses agents actifs. Hors connexion, elles
 * sont gardées sur le téléphone et envoyées dès que le réseau revient (cf. AppContainer.flushAttendance).
 */
class AttendanceViewModel : ViewModel() {

    private val _state = MutableStateFlow(AttendanceUiState())
    val state: StateFlow<AttendanceUiState> = _state.asStateFlow()

    private val _pointage = MutableStateFlow(PointageUi())
    val pointage: StateFlow<PointageUi> = _pointage.asStateFlow()

    init {
        load(LocalDate.now())
        loadPointage()
    }

    private fun heureLocale(iso: String): String = runCatching {
        java.time.Instant.parse(iso).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withSecond(0).withNano(0).toString()
    }.getOrDefault("")

    private fun loadPointage() {
        viewModelScope.launch {
            val sent = AppContainer.flushPointage()
            val pending = AppContainer.pendingPointage()?.let { heureLocale(it.at) }
            val p = sent ?: runCatching { AppContainer.api().team.pointage() }.getOrNull()
            _pointage.value = PointageUi(pointage = p, enAttente = pending, chargement = false)
        }
    }

    /** Le chef pointe sa présence : heure de l'appui, et position si la tablette en a une. */
    fun pointer() {
        if (_pointage.value.enCours || _pointage.value.pointe) return
        val at = java.time.Instant.now().toString()
        _pointage.value = _pointage.value.copy(enCours = true)
        viewModelScope.launch {
            val helper = LocationHelper(AppContainer.appContext)
            val fix = if (!helper.hasPermission()) null else helper.recentLastKnown()
                ?: helper.bestFix(targetAccuracyMeters = 30f, firstFixWaitMs = 20_000, refineWaitMs = 0)
            val request = PointageRequest(at, fix?.latitude, fix?.longitude, fix?.accuracyMeters?.toDouble())
            _pointage.value = try {
                val p = AppContainer.api().team.pointer(request)
                _state.value = _state.value.copy(message = "Présence pointée à ${p.heure} : ${if (p.status == "RETARD") "en retard" else "à l'heure"}.")
                PointageUi(pointage = p, chargement = false)
            } catch (e: IOException) {
                AppContainer.queuePointage(request)
                _state.value = _state.value.copy(message = "Hors connexion : pointage gardé (${heureLocale(at)}), envoyé dès que le réseau revient.")
                PointageUi(enAttente = heureLocale(at), chargement = false)
            } catch (e: Exception) {
                _state.value = _state.value.copy(message = errorText(e))
                _pointage.value.copy(enCours = false)
            }
        }
    }

    fun previousDay() {
        if (_state.value.canGoBack) load(_state.value.date.minusDays(1))
    }

    fun nextDay() {
        if (!_state.value.isToday) load(_state.value.date.plusDays(1))
    }

    fun refresh() = load(_state.value.date)

    fun setStatus(agentId: String, p: Presence) {
        val s = _state.value
        val notes = if (p == Presence.PRESENT) s.notes - agentId else s.notes
        _state.value = s.copy(statuses = s.statuses + (agentId to p), notes = notes, heures = s.heures - agentId, dirty = true)
    }

    fun setNote(agentId: String, note: String) {
        val s = _state.value
        _state.value = s.copy(notes = s.notes + (agentId to note.take(200)), dirty = true)
    }

    /** « Tous présents » : seulement les agents pas encore notés. */
    fun markRestPresent() {
        val s = _state.value
        val added = s.agents.filter { s.statuses[it.id] == null }.associate { it.id to Presence.PRESENT }
        if (added.isNotEmpty()) _state.value = s.copy(statuses = s.statuses + added, dirty = true)
    }

    fun messageShown() {
        _state.value = _state.value.copy(message = null)
    }

    fun save() {
        val s = _state.value
        val day = AttendanceDay(
            date = s.date.toString(),
            entries = s.agents.mapNotNull { a ->
                s.statuses[a.id]?.let { AttendanceEntry(a.id, it.code, s.notes[a.id]?.trim()?.ifBlank { null }) }
            },
        )
        if (day.entries.isEmpty()) {
            _state.value = s.copy(message = "Choisissez au moins une présence avant d'enregistrer.")
            return
        }
        _state.value = s.copy(saving = true)
        viewModelScope.launch {
            val next = try {
                AppContainer.flushAttendance()
                val saved = AppContainer.api().team.markAttendance(day)
                _state.value.copy(
                    heures = saved.entries.mapNotNull { e -> e.heure?.let { e.agentId to it } }.toMap(),
                    saving = false, dirty = false, offline = false, pending = false,
                    message = "Présences ${ofDay(s.date)} enregistrées (${day.entries.size} agent(s)).",
                )
            } catch (e: IOException) {
                AppContainer.queueAttendance(day)
                _state.value.copy(
                    saving = false, dirty = false, offline = true, pending = true,
                    message = "Hors connexion : présences gardées sur le téléphone, envoyées dès que le réseau revient.",
                )
            } catch (e: Exception) {
                _state.value.copy(saving = false, message = errorText(e))
            }
            _state.value = next
        }
    }

    private fun load(date: LocalDate) {
        val agents = AppContainer.cachedTeam().first.filter { it.active }
        _state.value = AttendanceUiState(date = date, agents = agents, loading = true)
        viewModelScope.launch {
            val refused = AppContainer.flushAttendance()
            val pendingDay = AppContainer.pendingAttendance().firstOrNull { it.date == date.toString() }
            try {
                // Équipe à jour (un agent a pu être ajouté), puis les présences déjà notées.
                val team = AppContainer.refreshTeamCache()?.filter { it.active } ?: agents
                val day = pendingDay ?: AppContainer.api().team.attendance(date.toString())
                apply(date, team, day, offline = false, pending = pendingDay != null, message = refused.firstOrNull())
            } catch (e: IOException) {
                apply(date, agents, pendingDay, offline = true, pending = pendingDay != null, message = null)
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = errorText(e))
            }
        }
    }

    private fun apply(date: LocalDate, agents: List<AgentDto>, day: AttendanceDay?, offline: Boolean, pending: Boolean, message: String?) {
        val entries = day?.entries.orEmpty()
        _state.value = AttendanceUiState(
            date = date,
            agents = agents,
            statuses = entries.mapNotNull { e -> Presence.of(e.status)?.let { e.agentId to it } }.toMap(),
            notes = entries.mapNotNull { e -> e.note?.let { e.agentId to it } }.toMap(),
            heures = entries.mapNotNull { e -> e.heure?.let { e.agentId to it } }.toMap(),
            loading = false,
            offline = offline,
            pending = pending,
            message = message,
            error = if (agents.isEmpty() && offline && AppContainer.cachedTeam().second == 0L)
                "Hors connexion, et l'équipe n'a encore jamais été chargée sur ce téléphone. Connectez-vous une fois au réseau."
            else null,
        )
    }

    private fun errorText(e: Exception): String = when (e) {
        is HttpException -> e.response()?.errorBody()?.string()
            ?.let { Regex("\"error\"\\s*:\\s*\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
            ?: "Erreur serveur (${e.code()})."
        else -> "Réponse inattendue du serveur : réessayez plus tard."
    }

    companion object {
        /** « d'aujourd'hui », « d'hier » ou « du 19/12/2026 ». */
        fun ofDay(date: LocalDate): String = when (date) {
            LocalDate.now() -> "d'aujourd'hui"
            LocalDate.now().minusDays(1) -> "d'hier"
            else -> "du " + label(date)
        }

        /** Titre de l'écran : « Aujourd'hui », « Hier », sinon le jour de la semaine (« Samedi »). */
        fun title(date: LocalDate): String = when (date) {
            LocalDate.now() -> "Aujourd'hui"
            LocalDate.now().minusDays(1) -> "Hier"
            else -> date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.FRENCH)
                .replaceFirstChar { it.uppercase() }
        }

        fun label(date: LocalDate): String {
            val today = LocalDate.now()
            return when (date) {
                today -> "aujourd'hui"
                today.minusDays(1) -> "hier"
                else -> "%02d/%02d/%d".format(date.dayOfMonth, date.monthValue, date.year)
            }
        }
    }
}
