package com.onip.cartoonip.ui.journal

import com.onip.cartoonip.data.SecureSync
import com.onip.cartoonip.ui.common.PlaceFilterBar
import com.onip.cartoonip.ui.common.SyncPasswordDialog
import com.onip.cartoonip.ui.common.PlaceValues

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.onip.cartoonip.data.model.CapturedHousehold
import com.onip.cartoonip.ui.theme.OnipBlue
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
private val DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault())

// L'heure seule pour un foyer du jour, la date en plus pour un foyer plus ancien.
private fun savedAt(createdAt: String): String {
    val instant = runCatching { Instant.parse(createdAt) }.getOrDefault(Instant.now())
    val today = instant.atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now()
    return (if (today) TIME_FORMAT else DATE_TIME_FORMAT).format(instant)
}
private val DATE_HEADER_FORMAT = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JournalScreen(onBack: () -> Unit, onEdit: (String) -> Unit, onAddToParcelle: (String) -> Unit, viewModel: JournalViewModel = viewModel()) {
    val allHouseholds by viewModel.households.collectAsState()
    val placeFilter by viewModel.placeFilter.collectAsState()
    val households = allHouseholds.filter { placeFilter.matches(it.place) }
    // Données à envoyer : ouvre la fenêtre de mot de passe (cf. SyncPasswordDialog).
    var sendTarget by remember { mutableStateOf<List<CapturedHousehold>?>(null) }
    val errorMessage by viewModel.errorMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var deleteTarget by remember { mutableStateOf<CapturedHousehold?>(null) }

    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            scope.launch { snackbarHostState.showSnackbar(it) }
            viewModel.clearError()
        }
    }

    val pendingCount = allHouseholds.count { !it.isFullySynced }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Journal", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Retour") }
                },
                actions = {
                    if (pendingCount > 0) {
                        TextButton(onClick = { sendTarget = allHouseholds.filterNot { it.isFullySynced } }) { Text("Tout synchroniser") }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            JournalSummaryHeader(total = households.size, pending = pendingCount)
            if (allHouseholds.isNotEmpty()) {
                PlaceFilterBar(
                    entries = allHouseholds.map { it.place },
                    filter = placeFilter,
                    onChange = viewModel::setPlaceFilter,
                )
            }

            if (households.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Filled.Inbox,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.outline,
                        )
                        Text(
                            if (placeFilter.isActive) "Aucun foyer pour ce filtre." else "Aucun foyer sur l'appareil.",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(households, key = { it.id }) { household ->
                        JournalRow(
                            household = household,
                            isSyncing = false,
                            onRetry = { sendTarget = listOf(household) },
                            onEdit = { onEdit(household.id) },
                            onDelete = { deleteTarget = household },
                            onAddToParcelle = { onAddToParcelle(household.id) },
                            foyersParcelle = allHouseholds.count { it.parcelleKey == household.parcelleKey },
                        )
                    }
                }
            }
        }

        sendTarget?.let { target ->
            SyncPasswordDialog(
                count = target.size,
                onDismiss = { sendTarget = null },
                onFinished = { message ->
                    sendTarget = null
                    viewModel.showMessage(message)
                },
                send = { password -> SecureSync.send(password, households = target) },
            )
        }

        deleteTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("Supprimer ce foyer ?") },
                text = { Text("${target.codeMenage} — ${target.chefFullName.ifBlank { "(sans nom)" }} sera supprimé de cet appareil. Cette action est définitive.") },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.delete(target)
                        deleteTarget = null
                    }) { Text("Supprimer") }
                },
                dismissButton = {
                    TextButton(onClick = { deleteTarget = null }) { Text("Annuler") }
                },
            )
        }
    }
}

@Composable
private fun JournalSummaryHeader(total: Int, pending: Int) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            DATE_HEADER_FORMAT.format(LocalDate.now()).replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = OnipBlue,
        )
        Row(modifier = Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$total foyer${if (total != 1) "s" else ""} sur l'appareil",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (pending > 0) {
                Text(
                    " · $pending en attente",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun JournalRow(
    household: CapturedHousehold,
    isSyncing: Boolean,
    onRetry: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAddToParcelle: () -> Unit,
    foyersParcelle: Int,
) {
    val accentColor = if (household.isFullySynced) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(),
        elevation = CardDefaults.cardElevation(2.dp),
    ) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(accentColor))

            household.photoPaths.firstOrNull()?.let { path ->
                JournalThumbnail(path = path)
            }

            Column(Modifier.weight(1f).padding(14.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                    Text(household.codeMenage, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = OnipBlue)
                    SyncBadge(household = household, isSyncing = isSyncing, onRetry = onRetry)
                }
                Text(
                    household.chefFullName.ifBlank { "(sans nom)" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    listOfNotNull(household.commune.ifBlank { null }, household.quartier.ifBlank { null }).joinToString(" / "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val parcelle = listOfNotNull(
                    household.emplacement.ifBlank { null },
                    if (foyersParcelle > 1) "Parcelle de $foyersParcelle foyers" else null,
                ).joinToString(" — ")
                if (parcelle.isNotEmpty()) {
                    Text(parcelle, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = OnipBlue)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text(
                        savedAt(household.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    if (household.membres.isNotEmpty()) {
                        Icon(
                            Icons.Filled.Groups, contentDescription = "Membres",
                            modifier = Modifier.size(14.dp).padding(start = 10.dp), tint = MaterialTheme.colorScheme.outline,
                        )
                        Text(
                            " ${household.membres.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                    if (household.photoPaths.isNotEmpty()) {
                        Icon(
                            Icons.Filled.PhotoCamera, contentDescription = "Photos jointes",
                            modifier = Modifier.size(14.dp).padding(start = 10.dp), tint = MaterialTheme.colorScheme.outline,
                        )
                        if (household.photoPaths.size > 1) {
                            Text(
                                " ${household.photoPaths.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                            )
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(modifier = Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (household.latitude != null && household.longitude != null) {
                        TextButton(onClick = onAddToParcelle) {
                            Text("+ Foyer sur cette parcelle", style = MaterialTheme.typography.labelMedium)
                        }
                        Spacer(Modifier.weight(1f))
                    }
                    // Envoyé au serveur : plus de bouton Modifier (cf. CartoOnipNavHost, verrou).
                    if (household.syncedAt == null) {
                        IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.Edit, contentDescription = "Modifier", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp).padding(start = 4.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = "Supprimer", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun JournalThumbnail(path: String) {
    val bitmapState = produceState<Bitmap?>(initialValue = null, key1 = path) {
        value = runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
    }
    bitmapState.value?.let { bitmap ->
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Photo de la fiche",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(88.dp).padding(8.dp).clip(RoundedCornerShape(8.dp)),
        )
    }
}

@Composable
private fun SyncBadge(household: CapturedHousehold, isSyncing: Boolean, onRetry: () -> Unit) {
    when {
        isSyncing -> CircularProgressIndicator(modifier = Modifier.size(20.dp))
        household.isFullySynced -> Icon(Icons.Filled.CheckCircle, contentDescription = "Synchronisé", tint = MaterialTheme.colorScheme.secondary)
        else -> IconButton(onClick = onRetry, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Filled.Sync, contentDescription = "Envoyer au serveur (mot de passe demandé)", tint = MaterialTheme.colorScheme.error)
        }
    }
}

// Lieu d'un foyer pour les filtres du Journal.
private val CapturedHousehold.place: PlaceValues
    get() = PlaceValues(province, ville, commune, quartier)
