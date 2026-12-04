package com.onip.cartoonip.ui.team

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onip.cartoonip.data.AppContainer
import com.onip.cartoonip.data.model.ActiveRequest
import com.onip.cartoonip.data.model.AgentDto
import com.onip.cartoonip.data.model.TeamOp
import com.onip.cartoonip.data.model.TerritoryRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException

data class TeamUiState(
    val loading: Boolean = true,
    val agents: List<AgentDto> = emptyList(),
    val error: String? = null,
    val message: String? = null,
    val busyId: String? = null,
    // Hors connexion : équipe affichée depuis l'appareil (enregistrée à cachedAt).
    val offline: Boolean = false,
    val cachedAt: Long = 0L,
    // Agents dont un changement fait hors connexion attend d'être envoyé.
    val pendingIds: Set<String> = emptySet(),
)

/**
 * Équipe du chef d'équipe. Sur le terrain, le chef est souvent hors connexion : l'équipe est gardée
 * sur l'appareil, et les quartiers confiés / blocages faits hors connexion sont enregistrés puis
 * envoyés automatiquement dès que le réseau revient (cf. AppContainer.flushTeamOps).
 */
class TeamViewModel : ViewModel() {

    private val _state = MutableStateFlow(TeamUiState())
    val state: StateFlow<TeamUiState> = _state.asStateFlow()

    /** Communes / quartiers du chef lui-même : il ne peut confier que ceux-là. */
    val myZone = AppContainer.agentZone

    init {
        // Copie de l'appareil affichée tout de suite, puis rechargée depuis le serveur.
        val (cached, at) = AppContainer.cachedTeam()
        if (at > 0L) _state.value = TeamUiState(loading = true, agents = cached, cachedAt = at, pendingIds = pendingIds())
        refresh()
    }

    fun refresh() {
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val refused = AppContainer.flushTeamOps()
            try {
                if (AppContainer.pendingTeamOps().isNotEmpty()) throw IOException("changements en attente")
                // Rafraîchit aussi le périmètre du chef (il a pu changer).
                runCatching { AppContainer.api().agent.me() }.getOrNull()?.let { AppContainer.applyAgent(it) }
                val agents = AppContainer.api().team.list()
                AppContainer.saveTeam(agents)
                _state.value = _state.value.copy(
                    loading = false, agents = agents, offline = false,
                    cachedAt = System.currentTimeMillis(), pendingIds = emptySet(),
                    message = refused.firstOrNull() ?: _state.value.message,
                )
            } catch (e: Exception) {
                val (cached, at) = AppContainer.cachedTeam()
                _state.value = when {
                    e is IOException && at > 0L -> _state.value.copy(
                        loading = false, agents = cached, offline = true, cachedAt = at, pendingIds = pendingIds(),
                    )
                    e is IOException -> _state.value.copy(
                        loading = false,
                        error = "Hors connexion, et l'équipe n'a encore jamais été chargée sur ce téléphone. Connectez-vous une fois au réseau.",
                    )
                    else -> _state.value.copy(loading = false, error = errorText(e))
                }
            }
        }
    }

    fun saveTerritory(agent: AgentDto, zoneId: String?, communes: List<String>, quartiers: List<String>) = act(
        agent,
        op = TeamOp("territory", agent.id, agent.fullName, zoneId = zoneId, communes = communes, quartiers = quartiers),
        local = { a ->
            val code = myZone.value?.zones?.firstOrNull { it.id == zoneId }?.code
            a.copy(zoneCode = code ?: a.zoneCode, assignedCommunes = communes, assignedQuartiers = quartiers)
        },
        online = { AppContainer.api().team.territory(agent.id, TerritoryRequest(communes, quartiers, zoneId)) },
        done = if (quartiers.isEmpty() && communes.isEmpty()) "${agent.fullName} : tout votre périmètre."
        else "${agent.fullName} : ${quartiers.size} quartier(s) confié(s).",
    )

    fun setActive(agent: AgentDto, active: Boolean) = act(
        agent,
        op = TeamOp("active", agent.id, agent.fullName, active = active),
        local = { it.copy(active = active) },
        online = { AppContainer.api().team.active(agent.id, ActiveRequest(active)) },
        done = if (active) "${agent.fullName} est débloqué." else "${agent.fullName} est bloqué : il ne peut plus se connecter ni envoyer.",
    )

    fun messageShown() {
        _state.value = _state.value.copy(message = null)
    }

    /**
     * En ligne : envoi direct. Hors connexion (ou réseau coupé pendant l'envoi) : changement
     * appliqué sur l'appareil et mis en attente d'envoi.
     */
    private fun act(
        agent: AgentDto,
        op: TeamOp,
        local: (AgentDto) -> AgentDto,
        online: suspend () -> AgentDto,
        done: String,
    ) {
        _state.value = _state.value.copy(busyId = agent.id)
        viewModelScope.launch {
            val message = if (_state.value.offline) {
                queue(agent, op, local)
            } else try {
                replace(online())
                done
            } catch (e: IOException) {
                queue(agent, op, local)
            } catch (e: Exception) {
                errorText(e)
            }
            _state.value = _state.value.copy(busyId = null, message = message)
        }
    }

    private fun queue(agent: AgentDto, op: TeamOp, local: (AgentDto) -> AgentDto): String {
        AppContainer.queueTeamOp(op)
        replace(local(agent))
        _state.value = _state.value.copy(offline = true, pendingIds = pendingIds())
        return "Hors connexion : enregistré sur le téléphone, envoyé dès que le réseau revient."
    }

    private fun replace(updated: AgentDto) {
        val agents = _state.value.agents.map { if (it.id == updated.id) updated else it }
        AppContainer.saveTeam(agents)
        _state.value = _state.value.copy(agents = agents)
    }

    private fun pendingIds(): Set<String> = AppContainer.pendingTeamOps().map { it.agentId }.toSet()

    private fun errorText(e: Exception): String = when (e) {
        is HttpException -> e.response()?.errorBody()?.string()
            ?.let { Regex("\"error\"\\s*:\\s*\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
            ?: "Erreur serveur (${e.code()})."
        else -> "Réponse inattendue du serveur : réessayez plus tard."
    }
}
