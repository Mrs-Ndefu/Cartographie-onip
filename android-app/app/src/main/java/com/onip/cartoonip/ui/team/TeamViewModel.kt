package com.onip.cartoonip.ui.team

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onip.cartoonip.data.AppContainer
import com.onip.cartoonip.data.model.ActiveRequest
import com.onip.cartoonip.data.model.AgentDto
import com.onip.cartoonip.data.model.TerritoryRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException

data class TeamUiState(
    val loading: Boolean = true,
    val agents: List<AgentDto> = emptyList(),
    val error: String? = null,
    val message: String? = null,
    val busyId: String? = null,
)

/** Équipe du chef d'équipe : chargée depuis le serveur (connexion nécessaire). */
class TeamViewModel : ViewModel() {

    private val _state = MutableStateFlow(TeamUiState())
    val state: StateFlow<TeamUiState> = _state.asStateFlow()

    /** Communes / quartiers du chef lui-même : il ne peut confier que ceux-là. */
    val myZone = AppContainer.agentZone

    init {
        refresh()
    }

    fun refresh() {
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                // Rafraîchit aussi le périmètre du chef (il a pu changer).
                runCatching { AppContainer.api().agent.me() }.getOrNull()?.let { AppContainer.applyAgent(it) }
                val agents = AppContainer.api().team.list()
                _state.value = _state.value.copy(loading = false, agents = agents)
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = errorText(e))
            }
        }
    }

    fun saveTerritory(agent: AgentDto, communes: List<String>, quartiers: List<String>) = act(agent) {
        val updated = AppContainer.api().team.territory(agent.id, TerritoryRequest(communes, quartiers))
        replace(updated)
        if (quartiers.isEmpty() && communes.isEmpty()) "${agent.fullName} : toute votre zone."
        else "${agent.fullName} : ${quartiers.size} quartier(s) confié(s)."
    }

    fun setActive(agent: AgentDto, active: Boolean) = act(agent) {
        val updated = AppContainer.api().team.active(agent.id, ActiveRequest(active))
        replace(updated)
        if (active) "${agent.fullName} est débloqué." else "${agent.fullName} est bloqué : il ne peut plus se connecter ni envoyer."
    }

    fun messageShown() {
        _state.value = _state.value.copy(message = null)
    }

    private fun act(agent: AgentDto, block: suspend () -> String) {
        _state.value = _state.value.copy(busyId = agent.id)
        viewModelScope.launch {
            val message = try {
                block()
            } catch (e: Exception) {
                errorText(e)
            }
            _state.value = _state.value.copy(busyId = null, message = message)
        }
    }

    private fun replace(updated: AgentDto) {
        _state.value = _state.value.copy(agents = _state.value.agents.map { if (it.id == updated.id) updated else it })
    }

    private fun errorText(e: Exception): String = when (e) {
        is HttpException -> e.response()?.errorBody()?.string()
            ?.let { Regex("\"error\"\\s*:\\s*\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
            ?: "Erreur serveur (${e.code()})."
        else -> "Serveur injoignable : vérifiez la connexion."
    }
}
