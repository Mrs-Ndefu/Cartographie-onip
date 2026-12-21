package com.onip.cartoonip.ui.team

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.onip.cartoonip.data.model.AgentDto
import com.onip.cartoonip.data.model.AgentZone
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ActiveGreen = Color(0xFF178A17)

/**
 * « Mon équipe » (chef d'équipe) : ses agents, les communes / quartiers confiés à chacun (pris
 * dans son propre périmètre) et le blocage d'un agent qui ne fait pas son travail.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamScreen(onBack: () -> Unit, viewModel: TeamViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    val myZone by viewModel.myZone.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<AgentDto?>(null) }
    var blocking by remember { mutableStateOf<AgentDto?>(null) }
    // Onglets : 0 = agents (quartiers, blocage), 1 = présences du jour.
    var tab by rememberSaveable { mutableStateOf(0) }
    val attendanceViewModel: AttendanceViewModel = viewModel()

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mon équipe", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Retour") } },
                actions = {
                    IconButton(onClick = { if (tab == 0) viewModel.refresh() else attendanceViewModel.refresh() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Actualiser")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Agents") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Présences") })
        }
        if (tab == 1) {
            AttendanceContent(snackbar, attendanceViewModel)
        } else Box(Modifier.fillMaxSize()) {
            when {
                state.loading && state.agents.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.error != null -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    Button(onClick = viewModel::refresh, modifier = Modifier.padding(top = 12.dp)) { Text("Réessayer") }
                }
                state.agents.isEmpty() -> Text(
                    "Aucun agent ne vous est encore affecté.",
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> LazyColumn(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.offline) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    "Hors connexion : équipe enregistrée sur ce téléphone le ${formatDate(state.cachedAt)}. " +
                                        "Vos changements sont gardés et envoyés dès que le réseau revient." +
                                        (if (state.pendingIds.isNotEmpty()) " ${state.pendingIds.size} agent(s) en attente d'envoi." else ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                    item {
                        Text(
                            if (myZone == null) "Vous n'êtes affecté à aucune zone : impossible de confier des quartiers."
                            else "Confiez à chaque agent des quartiers de votre périmètre (" +
                                (if (myZone?.isMultiZone == true) "zones ${myZone?.codesLabel}" else "zone ${myZone?.code}") +
                                "). Rien de coché = tout votre périmètre.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(state.agents, key = { it.id }) { agent ->
                        TeamAgentCard(
                            agent = agent,
                            busy = state.busyId == agent.id,
                            pending = agent.id in state.pendingIds,
                            canAssign = myZone != null,
                            onAssign = { editing = agent },
                            onToggleActive = {
                                if (agent.active) blocking = agent else viewModel.setActive(agent, true)
                            },
                        )
                    }
                }
            }
        }
        }
    }

    editing?.let { agent ->
        myZone?.let { zone ->
            TerritoryDialog(
                agent = agent,
                zone = zone,
                onDismiss = { editing = null },
                onSave = { zoneId, communes, quartiers ->
                    editing = null
                    viewModel.saveTerritory(agent, zoneId, communes, quartiers)
                },
            )
        }
    }

    blocking?.let { agent ->
        AlertDialog(
            onDismissRequest = { blocking = null },
            title = { Text("Bloquer ${agent.fullName} ?") },
            text = { Text("Il ne pourra plus se connecter ni envoyer de fiches. Ses fiches non envoyées restent sur son téléphone. Vous pourrez le débloquer à tout moment.") },
            confirmButton = {
                TextButton(onClick = {
                    blocking = null
                    viewModel.setActive(agent, false)
                }) { Text("Bloquer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { blocking = null }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun TeamAgentCard(
    agent: AgentDto,
    busy: Boolean,
    pending: Boolean,
    canAssign: Boolean,
    onAssign: () -> Unit,
    onToggleActive: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (agent.active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
        ),
        elevation = CardDefaults.cardElevation(2.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(agent.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        // Personne sans e-mail : son identifiant est déjà son matricule.
                        agent.username + (agent.matricule?.takeIf { it != agent.username }?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    if (agent.active) "Actif" else "Bloqué",
                    color = if (agent.active) ActiveGreen else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            val quartiers = agent.assignedQuartiers.orEmpty()
            val communes = agent.assignedCommunes.orEmpty()
            Text(
                when {
                    agent.zoneCode == null -> "Aucune zone"
                    quartiers.isEmpty() && communes.isEmpty() -> "Zone ${agent.zoneCode} — tout votre périmètre"
                    else -> "Zone ${agent.zoneCode}" +
                        (if (communes.isNotEmpty()) " — ${communes.joinToString(", ")}" else "") +
                        (if (quartiers.isNotEmpty()) "\nQuartiers : ${quartiers.joinToString(", ")}" else "")
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (pending) {
                Text(
                    "⏳ En attente d'envoi (hors connexion)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAssign, enabled = canAssign && !busy) { Text("Quartiers") }
                if (agent.active) {
                    OutlinedButton(
                        onClick = onToggleActive,
                        enabled = !busy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Bloquer") }
                } else {
                    OutlinedButton(onClick = onToggleActive, enabled = !busy) { Text("Débloquer") }
                }
                if (busy) CircularProgressIndicator(Modifier.padding(start = 4.dp).heightIn(max = 24.dp))
            }
        }
    }
}

/** Choix des communes et quartiers confiés, parmi ceux du chef d'équipe lui-même. */
@Composable
private fun TerritoryDialog(
    agent: AgentDto,
    zone: AgentZone,
    onDismiss: () -> Unit,
    onSave: (String?, List<String>, List<String>) -> Unit,
) {
    // Chef d'équipe à plusieurs zones : l'agent n'en a qu'une, choisie ici ; communes et quartiers
    // proposés = ceux du chef dans cette zone.
    var zoneId by remember {
        mutableStateOf(zone.zones.firstOrNull { it.code == agent.zoneCode }?.id ?: zone.zones.firstOrNull()?.id)
    }
    val selected = zone.zones.firstOrNull { it.id == zoneId }
    val zoneCommunes = if (selected == null) zone.communes else zone.communes.filter { c -> selected.communes.any { it.equals(c, true) } }
    val zoneQuartiers = if (selected == null) zone.quartiers else zone.quartiers.filter { q -> selected.quartiers.any { it.equals(q, true) } }
    val communes = remember { mutableStateListOf<String>().apply { addAll(agent.assignedCommunes.orEmpty().filter { it in zone.communes }) } }
    val quartiers = remember { mutableStateListOf<String>().apply { addAll(agent.assignedQuartiers.orEmpty().filter { it in zone.quartiers }) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quartiers de ${agent.fullName}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (zone.isMultiZone) {
                    Text("Zone de l'agent", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    zone.zones.forEach { z ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (zoneId != z.id) { zoneId = z.id; communes.clear(); quartiers.clear() }
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = zoneId == z.id, onClick = {
                                if (zoneId != z.id) { zoneId = z.id; communes.clear(); quartiers.clear() }
                            })
                            Text("Zone ${z.code}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Text("Communes", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                zoneCommunes.forEach { c -> CheckRow(c, c in communes) { if (it) communes.add(c) else communes.remove(c) } }
                Text("Quartiers", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                if (zoneQuartiers.isEmpty()) {
                    Text("Pas de quartier disponible dans cette zone.", style = MaterialTheme.typography.bodySmall)
                }
                zoneQuartiers.forEach { q -> CheckRow(q, q in quartiers) { if (it) quartiers.add(q) else quartiers.remove(q) } }
                Text(
                    "Rien de coché : l'agent travaille dans tout votre périmètre.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                // Seulement ce qui appartient à la zone choisie.
                onSave(zoneId, communes.filter { it in zoneCommunes }, quartiers.filter { it in zoneQuartiers })
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatDate(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy à HH:mm", Locale.FRANCE).format(Date(millis))
