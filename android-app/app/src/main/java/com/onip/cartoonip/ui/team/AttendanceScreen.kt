package com.onip.cartoonip.ui.team

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.onip.cartoonip.data.model.AgentDto

private val PresenceColors = mapOf(
    Presence.PRESENT to Color(0xFF1D8A3E),
    Presence.RETARD to Color(0xFFC98A12),
    Presence.ABSENT to Color(0xFFC0392B),
    Presence.EXCUSE to Color(0xFF2D63B8),
)

/**
 * Onglet « Présences » de « Mon équipe » (chef d'équipe) : chaque jour, il note pour chacun de
 * ses agents Présent, Retard, Absent ou Absence justifiée, et peut corriger les 7 derniers jours.
 * Les superviseurs, l'admin et la Direction générale les consultent sur le tableau de bord web.
 */
@Composable
fun AttendanceContent(snackbar: SnackbarHostState, viewModel: AttendanceViewModel) {
    val state by viewModel.state.collectAsState()
    val pointage by viewModel.pointage.collectAsState()

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            state.loading && state.agents.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            state.error != null -> Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                Button(onClick = viewModel::refresh, modifier = Modifier.padding(top = 12.dp)) { Text("Réessayer") }
            }
            state.agents.isEmpty() -> Column(Modifier.padding(16.dp)) {
                PointageCard(pointage, viewModel::pointer)
                Text(
                    "Aucun agent actif ne vous est encore affecté.",
                    modifier = Modifier.padding(top = 24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { PointageCard(pointage, viewModel::pointer) }
                item { DayHeader(state, viewModel) }
                if (state.offline || state.pending) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (state.pending) "Présences de ce jour gardées sur le téléphone : elles seront envoyées dès que le réseau revient."
                                else "Hors connexion : vos présences seront gardées sur le téléphone et envoyées dès que le réseau revient.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
                items(state.agents, key = { it.id }) { agent ->
                    AgentPresenceCard(
                        agent = agent,
                        status = state.statuses[agent.id],
                        note = state.notes[agent.id].orEmpty(),
                        heure = state.heures[agent.id],
                        onStatus = { viewModel.setStatus(agent.id, it) },
                        onNote = { viewModel.setNote(agent.id, it) },
                    )
                }
                item {
                    if (!state.allMarked) {
                        Text(
                            "${state.agents.size - state.markedCount} agent(s) pas encore noté(s).",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    Button(
                        onClick = viewModel::save,
                        enabled = !state.saving && state.markedCount > 0,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.saving) CircularProgressIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Enregistrer les présences (${state.markedCount}/${state.agents.size})")
                    }
                }
            }
        }
    }
}

@Composable
private fun DayHeader(state: AttendanceUiState, viewModel: AttendanceViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = viewModel::previousDay, enabled = state.canGoBack) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "Jour précédent")
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        AttendanceViewModel.title(state.date),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "%02d/%02d/%d".format(state.date.dayOfMonth, state.date.monthValue, state.date.year),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = viewModel::nextDay, enabled = !state.isToday) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = "Jour suivant")
                }
            }
            Text(
                Presence.entries.joinToString(" · ") { "${it.label} ${state.count(it)}" },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp),
            )
            OutlinedButton(
                onClick = viewModel::markRestPresent,
                enabled = !state.allMarked,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Marquer les autres « Présent »") }
            if (state.dirty) {
                Text(
                    "Modifications non enregistrées.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentPresenceCard(
    agent: AgentDto,
    status: Presence?,
    note: String,
    heure: String?,
    onStatus: (Presence) -> Unit,
    onNote: (String) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(agent.fullName, fontWeight = FontWeight.SemiBold)
            agent.matricule?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                Presence.entries.forEach { p ->
                    val color = PresenceColors.getValue(p)
                    FilterChip(
                        selected = status == p,
                        onClick = { onStatus(p) },
                        label = { Text(p.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = color,
                            selectedLabelColor = Color.White,
                        ),
                    )
                }
            }
            if (status != null && heure != null) {
                Text(
                    "${status.label} — noté à $heure",
                    style = MaterialTheme.typography.bodySmall,
                    color = PresenceColors.getValue(status),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (status == null) {
                Text("Pas encore noté.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            } else if (status != Presence.PRESENT) {
                OutlinedTextField(
                    value = note,
                    onValueChange = onNote,
                    label = { Text(if (status == Presence.EXCUSE) "Motif (maladie, permission…)" else "Remarque (facultatif)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
    }
}

/**
 * « Ma présence » : le chef d'équipe pointe lui-même chaque jour (heure de l'appui, position si la
 * tablette en a une). Présent jusqu'à l'heure limite, en retard ensuite ; le premier pointage du
 * jour fait foi.
 */
@Composable
private fun PointageCard(state: PointageUi, onPointer: () -> Unit) {
    val p = state.pointage
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text("Ma présence aujourd'hui", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            when {
                state.chargement -> Text("Chargement…", style = MaterialTheme.typography.bodySmall)
                p?.status != null -> {
                    val retard = p.status == "RETARD"
                    Text(
                        (if (retard) "En retard" else "Présent") + " — pointé à ${p.heure}",
                        color = if (retard) PresenceColors.getValue(Presence.RETARD) else PresenceColors.getValue(Presence.PRESENT),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                state.enAttente != null -> Text(
                    "Pointé à ${state.enAttente}, hors connexion : envoi dès que le réseau revient.",
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(top = 4.dp),
                )
                else -> {
                    Text(
                        "Pas encore pointé. Après ${p?.heureLimite ?: "08:30"}, la présence est notée « en retard ».",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                    )
                    Button(onClick = onPointer, enabled = !state.enCours, modifier = Modifier.fillMaxWidth()) {
                        if (state.enCours) CircularProgressIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Je suis présent")
                    }
                }
            }
        }
    }
}
