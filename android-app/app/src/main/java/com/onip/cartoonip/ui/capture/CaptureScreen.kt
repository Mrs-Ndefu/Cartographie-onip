package com.onip.cartoonip.ui.capture

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.onip.cartoonip.data.AppContainer
import com.onip.cartoonip.data.DRC_PROVINCES
import com.onip.cartoonip.data.DRC_VILLES
import com.onip.cartoonip.data.communesForVille
import com.onip.cartoonip.data.villesForProvince
import com.onip.cartoonip.ui.common.QuartierField
import com.onip.cartoonip.data.model.AgentZone
import com.onip.cartoonip.data.model.MAX_HOUSEHOLD_PHOTOS
import com.onip.cartoonip.ui.navigation.Routes
import com.onip.cartoonip.ui.theme.OnipBlue
import com.onip.cartoonip.data.GPS_TARGET_PRECISION_METERS
import com.onip.cartoonip.data.GPS_MAX_PRECISION_METERS
import com.onip.cartoonip.data.RelationOptions
import com.onip.cartoonip.data.displayMeters
import kotlinx.coroutines.launch

// Au-delà, le relevé peut placer le foyer sur la parcelle voisine (cf. GPS_TARGET_PRECISION_METERS).
private const val POOR_GPS_PRECISION_METERS = GPS_TARGET_PRECISION_METERS

private val fieldKeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters)
private val dateKeyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureScreen(onNavigate: (String) -> Unit, editId: String? = null, parcelleFrom: String? = null, viewModel: CaptureViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showSaveConfirm by remember { mutableStateOf(false) }
    // Enregistrement demandé par « … et ajouter un autre foyer sur cette parcelle ».
    var autreFoyer by remember { mutableStateOf(false) }
    // Après l'enregistrement d'un foyer, le formulaire vidé repart du début (coordonnées GPS).
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Fiche incomplète : rien n'est enregistré, les champs manquants s'affichent en rouge et on
    // remonte en haut du formulaire pour les corriger.
    fun askSave() {
        if (uiState.canSubmit) {
            showSaveConfirm = true
        } else {
            viewModel.revealErrors()
            Toast.makeText(context, "Foyer non enregistré : complétez les champs en rouge.", Toast.LENGTH_LONG).show()
            scope.launch { listState.animateScrollToItem(0) }
        }
    }

    val focusManager = LocalFocusManager.current

    LaunchedEffect(editId) {
        if (editId != null) viewModel.loadForEdit(editId)
    }
    LaunchedEffect(parcelleFrom) {
        if (parcelleFrom != null) viewModel.loadParcelle(parcelleFrom)
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.any { it }) viewModel.captureLocation()
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success -> viewModel.onPhotoCaptured(success) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {},
                    actions = {
                        val agentPhoto by AppContainer.agentPhoto.collectAsState()
                        TextButton(onClick = { onNavigate(Routes.HOME) }) { Text("Accueil") }
                        TextButton(onClick = { onNavigate(Routes.OVERVIEW) }) { Text("Aperçu") }
                        TextButton(onClick = { onNavigate(Routes.JOURNAL) }) { Text("Journal") }
                        IconButton(onClick = { onNavigate(Routes.PROFILE) }) {
                            TopBarAvatar(photoDataUrl = agentPhoto)
                        }
                    },
                )
                Text(
                    if (uiState.isEditing) "Modifier le foyer"
                    else if (uiState.parcelle != null) "Autre foyer sur la même parcelle"
                    else "Nouveau foyer",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = OnipBlue,
                    modifier = Modifier.padding(start = 16.dp, top = 2.dp, bottom = 8.dp),
                )
                val agentZone by AppContainer.agentZone.collectAsState()
                ZoneBanner(agentZone)
            }
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                StepCard(number = 1, title = if (uiState.parcelle != null) "GPS de la parcelle" else "Coordonnées GPS*") {
                    if (uiState.hasLocation) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text(
                                "  Lat ${"%.5f".format(uiState.latitude)} · Lon ${"%.5f".format(uiState.longitude)}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    uiState.parcelle?.let { parcelle ->
                        Text(
                            "Position de la parcelle, reprise automatiquement : aucun relevé à refaire. " +
                                "${parcelle.autresFoyers} autre(s) foyer(s) de cette parcelle sur l'appareil.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        return@StepCard
                    }
                    uiState.locationPrecision?.let { precision ->
                        Text(
                            "Précision ±${displayMeters(precision)} m (objectif ${POOR_GPS_PRECISION_METERS.toInt()} m)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (precision > POOR_GPS_PRECISION_METERS) MaterialTheme.colorScheme.error else Color.Unspecified,
                        )
                    }
                    if (uiState.hasLocation && uiState.locationStale) {
                        Text(
                            "Position récente du téléphone, pas un relevé à l'instant — relevez à nouveau à découvert si possible.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else if ((uiState.locationPrecision ?: 0.0) > GPS_MAX_PRECISION_METERS) {
                        Text(
                            "Précision insuffisante (plus de ${GPS_MAX_PRECISION_METERS.toInt()} m) : le foyer ne peut pas être enregistré. La précision doit être entre 2 et ${GPS_MAX_PRECISION_METERS.toInt()} m. Placez-vous à découvert, devant l'entrée de la parcelle, restez immobile et relevez à nouveau.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else if ((uiState.locationPrecision ?: 0.0) > POOR_GPS_PRECISION_METERS) {
                        Text(
                            "Précision acceptable mais au-dessus de l'objectif : si possible, relevez à nouveau à découvert, devant l'entrée de la parcelle.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (uiState.showErrors && !uiState.hasLocation && !uiState.gpsLoading) {
                        Text("Relevé GPS obligatoire : appuyez sur « Localiser ».", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (uiState.gpsLoading) {
                        Text(uiState.gpsProgress ?: "Recherche des satellites…", style = MaterialTheme.typography.bodySmall)
                    }
                    uiState.gpsError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    OutlinedButton(
                        onClick = {
                            // Pendant la recherche, le bouton devient « Arrêter » (garde le
                            // meilleur relevé déjà reçu).
                            if (uiState.gpsLoading) {
                                viewModel.stopLocation()
                            } else {
                                locationPermissionLauncher.launch(
                                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        if (uiState.gpsLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Arrêter")
                        } else {
                            Text(if (uiState.hasLocation) "Relever à nouveau" else "Localiser")
                        }
                    }
                }
            }

            item {
                StepCard(number = 2, title = "Adresse complète") {
                    val agentZone by AppContainer.agentZone.collectAsState()
                    val parcelle = uiState.parcelle
                    if (parcelle != null) {
                        Text(parcelle.adresse, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Adresse de la parcelle. Indiquez l'emplacement de ce foyer : l'appartement ou l'étage, " +
                                "ou une précision (annexe, fond de cour…).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                        )
                    } else {
                        VilleCommuneFields(
                            province = uiState.province,
                            ville = uiState.ville,
                            commune = uiState.commune,
                            onProvinceChange = viewModel::onProvinceChange,
                            onVilleChange = viewModel::onVilleChange,
                            onCommuneChange = viewModel::onCommuneChange,
                            zone = agentZone,
                            showErrors = uiState.showErrors,
                        )
                    }
                    if (parcelle == null || parcelle.quartierManquant) {
                        QuartierField(
                            ville = uiState.ville,
                            commune = uiState.commune,
                            value = uiState.quartier,
                            onValueChange = viewModel::onQuartierChange,
                            allowed = agentZone?.quartiers.orEmpty(),
                            error = if (uiState.showErrors && uiState.quartierManquant) "Quartier obligatoire." else null,
                            required = true,
                        )
                    }
                    val showRue = parcelle == null || parcelle.rueManquante
                    val showNumero = parcelle == null || parcelle.numeroManquant
                    if (showRue || showNumero) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (showRue) {
                                OutlinedTextField(
                                    value = uiState.rue, onValueChange = viewModel::onRueChange,
                                    label = { Text("Rue/Avenue/Village*") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                                    isError = uiState.showErrors && uiState.rueManquante,
                                    supportingText = if (uiState.showErrors && uiState.rueManquante) { { Text("Rue obligatoire.", color = MaterialTheme.colorScheme.error) } } else null,
                                    modifier = Modifier.weight(2f),
                                )
                            }
                            if (showNumero) {
                                OutlinedTextField(
                                    value = uiState.numero, onValueChange = viewModel::onNumeroChange,
                                    label = { Text("N°*") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                                    isError = uiState.showErrors && uiState.numeroManquant,
                                    supportingText = if (uiState.showErrors && uiState.numeroManquant) { { Text("N° obligatoire.", color = MaterialTheme.colorScheme.error) } } else null,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedTextField(
                            value = uiState.immeuble, onValueChange = viewModel::onImmeubleChange,
                            label = { Text("Immeuble") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = uiState.appartement, onValueChange = viewModel::onAppartementChange,
                            label = { Text(if (uiState.parcelleId != null) "Appartement*" else "Appartement") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OutlinedTextField(
                        value = uiState.etage, onValueChange = viewModel::onEtageChange,
                        label = { Text("Étage") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors()) {
                    Column(Modifier.padding(16.dp)) {
                        OutlinedTextField(
                            value = uiState.declaredMembersText,
                            onValueChange = viewModel::onDeclaredMembersChange,
                            label = { Text("Nombre de membres*") },
                            supportingText = {
                                if (uiState.showErrors && uiState.declaredMembers == null) {
                                    Text("Nombre de membres obligatoire (au moins 1).", color = MaterialTheme.colorScheme.error)
                                } else {
                                    Text("1 = le chef vit seul ; 5 = le chef + jusqu'à 4 membres à ajouter.")
                                }
                            },
                            isError = (uiState.declaredMembersText.isNotBlank() || uiState.showErrors) && uiState.declaredMembers == null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item {
                StepCard(number = 3, title = "Chef de foyer") {
                    OutlinedTextField(
                        value = uiState.chefNom, onValueChange = viewModel::onChefNomChange,
                        label = { Text("Nom*") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                        isError = uiState.showErrors && uiState.chefNom.isBlank(),
                        supportingText = if (uiState.showErrors && uiState.chefNom.isBlank()) {
                            { Text("Nom du chef de foyer obligatoire.", color = MaterialTheme.colorScheme.error) }
                        } else null,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    )
                    OutlinedTextField(
                        value = uiState.chefPostnom, onValueChange = viewModel::onChefPostnomChange,
                        label = { Text("Postnom") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    )
                    OutlinedTextField(
                        value = uiState.chefPrenom, onValueChange = viewModel::onChefPrenomChange,
                        label = { Text("Prénom") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    )
                    OutlinedTextField(
                        // TextFieldValue avec sélection forcée en fin de texte : le formatage auto (ajout
                        // des "/") réécrit la chaîne à chaque frappe, et sans forcer la sélection, Compose
                        // replace parfois le curseur n'importe où dans le texte reformaté au lieu de le
                        // laisser là où l'utilisateur tape.
                        value = TextFieldValue(uiState.chefDateNaissance, TextRange(uiState.chefDateNaissance.length)),
                        onValueChange = { viewModel.onChefDateNaissanceChange(it.text) },
                        label = { Text("Date de naissance (JJ-MM-AAAA)*") }, singleLine = true, keyboardOptions = dateKeyboardOptions,
                        isError = dateErrorShown(uiState.chefDateNaissance, uiState.showErrors) != null,
                        supportingText = dateErrorShown(uiState.chefDateNaissance, uiState.showErrors)?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    )
                    SexeSelector(value = uiState.chefSexe, onChange = viewModel::onChefSexeChange)
                    if (uiState.showErrors && uiState.chefSexeManquant) FieldError("Sexe obligatoire : cochez Masculin ou Féminin.")
                }
            }

            item {
                MembersSection(
                    members = uiState.members,
                    declaredMembers = uiState.declaredMembers,
                    limitMessage = uiState.memberLimitMessage,
                    expanded = uiState.membersExpanded,
                    onToggle = viewModel::toggleMembersExpanded,
                    onAdd = viewModel::addMember,
                    onRemove = viewModel::removeMember,
                    onNomChange = viewModel::onMemberNomChange,
                    onPostnomChange = viewModel::onMemberPostnomChange,
                    onPrenomChange = viewModel::onMemberPrenomChange,
                    onDateNaissanceChange = viewModel::onMemberDateNaissanceChange,
                    onSexeChange = viewModel::onMemberSexeChange,
                    onRelationChange = viewModel::onMemberRelationChange,
                    showErrors = uiState.showErrors,
                )
            }

            item {
                StepCard(number = 4, title = "Code du foyer") {
                    if (uiState.generatedCode != null) {
                        Text(
                            uiState.generatedCode!!,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Text(
                            if (uiState.isEditing) {
                                "Code définitif de ce foyer."
                            } else {
                                "Le code dépend du nom, du postnom, du prénom du chef et de l'adresse (appartement compris) : vérifiez-les avant de " +
                                    "recopier ce code sur la fiche papier. Il devient définitif à l'enregistrement."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            "Le code est généré automatiquement dès que le GPS, le chef de foyer et l'adresse (province, ville, commune) sont renseignés.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                StepCard(number = 5, title = "Photos de la fiche complétée") {
                    uiState.photoError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    Text(
                        "Facultatif, mais recommandé : jusqu'à ${MAX_HOUSEHOLD_PHOTOS} photos servent de référence complète de la fiche papier.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    if (uiState.photoPaths.isNotEmpty()) {
                        PhotoGallery(paths = uiState.photoPaths, onRemove = viewModel::removePhoto)
                    }
                    // Un seul bouton, réutilisé pour chaque prise successive (pas un bouton par
                    // emplacement de la galerie) — masqué une fois les 4 emplacements remplis.
                    if (uiState.canAddPhoto) {
                        OutlinedButton(
                            onClick = { cameraLauncher.launch(viewModel.photoFileUri()) },
                            modifier = Modifier.fillMaxWidth().padding(top = if (uiState.photoPaths.isNotEmpty()) 8.dp else 0.dp),
                        ) {
                            Text("Prendre une photo")
                        }
                    } else {
                        Text(
                            "Galerie complète (${MAX_HOUSEHOLD_PHOTOS}/${MAX_HOUSEHOLD_PHOTOS}) — retirez une photo pour en reprendre une autre.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            item {
                uiState.saveError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp))
                }
                if (uiState.dejaEnregistre) {
                    Text(
                        "Ce chef de foyer est déjà enregistré à cet emplacement de la parcelle. Vérifiez le nom, l'étage ou l'appartement.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                if (!uiState.canSubmit && uiState.missingForSubmit.isNotEmpty()) {
                    Text(
                        "Pour enregistrer, renseignez : ${uiState.missingForSubmit.joinToString(", ")}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (uiState.showErrors) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Button(
                    onClick = { autreFoyer = false; askSave() },
                    enabled = !uiState.isSaving && !uiState.dejaEnregistre,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text(if (uiState.isEditing) "Mettre à jour le foyer" else "Enregistrer le foyer")
                    }
                }
                // Toujours visible : plusieurs foyers (appartements, annexes) sur la même parcelle.
                if (!uiState.isEditing) {
                    OutlinedButton(
                        onClick = { autreFoyer = true; askSave() },
                        enabled = !uiState.isSaving && !uiState.dejaEnregistre,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) { Text("Enregistrer et ajouter un autre foyer sur cette parcelle") }
                    Text(
                        "Immeuble ou parcelle avec plusieurs foyers : le GPS et l'adresse seront repris pour le foyer suivant.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }

    // autreFoyer : enchaîne sur un nouveau foyer de la même parcelle (GPS et adresse repris).
    fun save() {
        showSaveConfirm = false
        val editing = uiState.isEditing
        viewModel.submit { saved ->
            Toast.makeText(context, "Foyer enregistré avec succès", Toast.LENGTH_SHORT).show()
            if (editing) {
                onNavigate(Routes.JOURNAL)
            } else {
                // Foyer suivant : formulaire vidé, clavier fermé, retour en haut.
                focusManager.clearFocus()
                if (autreFoyer) viewModel.startOnParcelle(saved.id) else viewModel.resetForm()
                scope.launch { listState.scrollToItem(0) }
            }
        }
    }

    if (showSaveConfirm) {
        // Position de la parcelle déjà contrôlée au premier foyer : pas de nouvel avertissement.
        val warning = if (uiState.parcelle != null) null else gpsWarning(uiState.locationPrecision, uiState.locationStale)
        AlertDialog(
            onDismissRequest = { showSaveConfirm = false },
            title = { Text("Voulez-vous enregistrer ce foyer ?") },
            text = {
                Column {
                    warning?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp)) }
                    if (autreFoyer) Text("Vous saisirez ensuite un autre foyer de la même parcelle, sans refaire le GPS ni l'adresse.")
                }
            },
            confirmButton = {
                TextButton(onClick = { save() }) {
                    Text(if (warning != null) "Enregistrer quand même" else "Oui")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveConfirm = false }) { Text("Annuler") }
            },
        )
    }
}

/**
 * Avertissement affiché dans la confirmation d'enregistrement (foyer ou site) quand le relevé GPS
 * n'atteint pas l'objectif de précision : l'agent doit alors confirmer en connaissance de cause.
 * null = relevé assez précis (ou pas de relevé, cas déjà bloqué par la validation du formulaire).
 */
fun gpsWarning(precision: Double?, stale: Boolean = false): String? {
    val target = GPS_TARGET_PRECISION_METERS.toInt()
    return when {
        precision == null -> null
        stale -> "Attention : la position n'a pas été relevée à l'instant (précision ±${displayMeters(precision)} m, objectif $target m). Elle peut correspondre à une autre parcelle."
        precision > GPS_TARGET_PRECISION_METERS -> "Attention : précision GPS ±${displayMeters(precision)} m (objectif $target m). Le point risque d'être sur la parcelle voisine. Relevez à nouveau à découvert si possible."
        else -> null
    }
}

@Composable
private fun SexeSelector(value: String?, onChange: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
        Text("Sexe :", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 4.dp))
        listOf("M" to "Masculin", "F" to "Féminin").forEach { (code, label) ->
            // Toute la ligne (bouton + libellé) est cliquable, pas seulement le rond.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .selectable(selected = value == code, onClick = { onChange(code) }, role = Role.RadioButton)
                    .padding(end = 12.dp),
            ) {
                RadioButton(selected = value == code, onClick = null)
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VilleCommuneFields(
    province: String,
    ville: String,
    commune: String,
    onProvinceChange: (String) -> Unit,
    onVilleChange: (String) -> Unit,
    onCommuneChange: (String) -> Unit,
    zone: AgentZone? = null,
    // Après un appui sur « Enregistrer » : champ vide = cadre et message rouges.
    showErrors: Boolean = false,
) {
    // Agent affecté à une zone : province, ville et communes limitées à celle-ci (pas de "Autre"
    // de secours, le choix n'est pas censé sortir de la zone). Agent sans zone (compte de test,
    // ou pas encore affecté) : listes complètes de la RDC, comportement d'avant.
    val zoneRestricted = zone != null && !zone.province.isNullOrBlank() && !zone.ville.isNullOrBlank()
    // (Plusieurs zones possibles pour un chef d'équipe : leurs provinces / villes.)
    val provinceOptions = if (zoneRestricted) zone!!.provinces() else DRC_PROVINCES
    val allVilleNames = remember { DRC_VILLES.map { it.name } }
    val villeNames = if (zoneRestricted) zone!!.villesIn(province) else remember(province) { villesForProvince(province).map { it.name } }
    var villeOther by remember { mutableStateOf(!zoneRestricted && ville.isNotBlank() && allVilleNames.none { it.equals(ville, ignoreCase = true) }) }
    var provinceExpanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = provinceExpanded, onExpandedChange = { provinceExpanded = it },
        modifier = Modifier.padding(bottom = 8.dp),
    ) {
        OutlinedTextField(
            value = provinceOptions.firstOrNull { it.equals(province, ignoreCase = true) } ?: province,
            onValueChange = {},
            readOnly = true,
            label = { Text("Province/Région*") }, isError = showErrors && province.isBlank(), supportingText = if (showErrors && province.isBlank()) { { Text("Province obligatoire.", color = MaterialTheme.colorScheme.error) } } else null,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = provinceExpanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(),
        )
        ExposedDropdownMenu(expanded = provinceExpanded, onDismissRequest = { provinceExpanded = false }) {
            provinceOptions.forEach { name ->
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    villeOther = false
                    onProvinceChange(name)
                    provinceExpanded = false
                })
            }
        }
    }

    val communeOptions = if (zoneRestricted) zone!!.communesIn(ville) else if (villeOther) emptyList() else communesForVille(ville)
    var communeOther by remember(ville) {
        mutableStateOf(commune.isNotBlank() && communeOptions.none { it.equals(commune, ignoreCase = true) })
    }
    var villeExpanded by remember { mutableStateOf(false) }
    var communeExpanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = villeExpanded, onExpandedChange = { villeExpanded = it },
        modifier = Modifier.padding(bottom = 8.dp),
    ) {
        OutlinedTextField(
            value = if (villeOther) "Autre (saisie libre)" else ville,
            onValueChange = {},
            readOnly = true,
            label = { Text("Ville/Territoire*") }, isError = showErrors && ville.isBlank(), supportingText = if (showErrors && ville.isBlank()) { { Text("Ville obligatoire.", color = MaterialTheme.colorScheme.error) } } else null,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = villeExpanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(),
        )
        ExposedDropdownMenu(expanded = villeExpanded, onDismissRequest = { villeExpanded = false }) {
            villeNames.forEach { name ->
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    villeOther = false
                    onVilleChange(name)
                    onCommuneChange("")
                    villeExpanded = false
                })
            }
            if (!zoneRestricted) {
                DropdownMenuItem(text = { Text("Autre (saisie libre)") }, onClick = {
                    villeOther = true
                    onVilleChange("")
                    onCommuneChange("")
                    villeExpanded = false
                })
            }
        }
    }
    if (villeOther) {
        OutlinedTextField(
            value = ville, onValueChange = { onVilleChange(it.uppercase()) },
            label = { Text("Ville/Territoire*") }, isError = showErrors && ville.isBlank(), supportingText = if (showErrors && ville.isBlank()) { { Text("Ville obligatoire.", color = MaterialTheme.colorScheme.error) } } else null, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
    }

    // Ville sans commune connue (ou ville saisie librement) : saisie directe de la commune, sans
    // passer par "Autre". Sinon, liste des communes de la ville + "Autre (saisie libre)".
    if (communeOptions.isEmpty()) {
        OutlinedTextField(
            value = commune, onValueChange = { onCommuneChange(it.uppercase()) },
            label = { Text("Commune/Secteur/Chefferie*") }, isError = showErrors && commune.isBlank(), supportingText = if (showErrors && commune.isBlank()) { { Text("Commune obligatoire.", color = MaterialTheme.colorScheme.error) } } else null, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
        return
    }

    ExposedDropdownMenuBox(
        expanded = communeExpanded, onExpandedChange = { communeExpanded = it },
        modifier = Modifier.padding(bottom = 8.dp),
    ) {
        OutlinedTextField(
            value = if (communeOther) "Autre (saisie libre)" else commune,
            onValueChange = {},
            readOnly = true,
            label = { Text("Commune/Secteur/Chefferie*") }, isError = showErrors && commune.isBlank(), supportingText = if (showErrors && commune.isBlank()) { { Text("Commune obligatoire.", color = MaterialTheme.colorScheme.error) } } else null,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = communeExpanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(),
        )
        ExposedDropdownMenu(expanded = communeExpanded, onDismissRequest = { communeExpanded = false }) {
            communeOptions.forEach { name ->
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    communeOther = false
                    onCommuneChange(name)
                    communeExpanded = false
                })
            }
            if (!zoneRestricted) {
                DropdownMenuItem(text = { Text("Autre (saisie libre)") }, onClick = {
                    communeOther = true
                    onCommuneChange("")
                    communeExpanded = false
                })
            }
        }
    }
    if (communeOther) {
        OutlinedTextField(
            value = commune, onValueChange = { onCommuneChange(it.uppercase()) },
            label = { Text("Commune/Secteur/Chefferie*") }, isError = showErrors && commune.isBlank(), supportingText = if (showErrors && commune.isBlank()) { { Text("Commune obligatoire.", color = MaterialTheme.colorScheme.error) } } else null, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
    }
}

private const val OTHER_RELATION = "Autre lien (à préciser)"

/**
 * Lien avec le chef : choix dans la liste, ou « Autre lien (à préciser) » en tête de liste, qui
 * ouvre juste en dessous une case à remplir librement (comme pour le quartier). Un lien saisi
 * ainsi est proposé dans la liste pour les foyers suivants (cf. RelationOptions).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RelationDropdown(value: String, onChange: (String) -> Unit) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    // Liste fixe + liens déjà saisis sur ce téléphone, relue à chaque ouverture du menu.
    val options = remember(expanded) { RELATION_OPTIONS + RelationOptions.custom(context) }
    var other by remember {
        mutableStateOf(value.isNotBlank() && options.none { it.equals(value, ignoreCase = true) })
    }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = if (other) OTHER_RELATION else value,
            onValueChange = {},
            readOnly = true,
            label = { Text("Lien avec le chef") },
            placeholder = { Text("Choisir dans la liste") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(OTHER_RELATION, color = MaterialTheme.colorScheme.primary) },
                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                onClick = {
                    if (!other) onChange("")
                    other = true
                    expanded = false
                },
            )
            options.forEach { option ->
                DropdownMenuItem(text = { Text(option) }, onClick = {
                    other = false
                    onChange(option)
                    expanded = false
                })
            }
        }
    }
    if (other) {
        OutlinedTextField(
            value = value,
            onValueChange = { if (it.length <= RelationOptions.MAX_LENGTH) onChange(it) },
            label = { Text("Préciser le lien") },
            placeholder = { Text("Ex. Cousin/Cousine, Oncle/Tante") },
            supportingText = { Text("Il sera proposé dans la liste pour les foyers suivants.") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
    }
}

@Composable
private fun MembersSection(
    members: List<MemberInput>,
    declaredMembers: Int?,
    limitMessage: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
    onNomChange: (String, String) -> Unit,
    onPostnomChange: (String, String) -> Unit,
    onPrenomChange: (String, String) -> Unit,
    onDateNaissanceChange: (String, String) -> Unit,
    onSexeChange: (String, String) -> Unit,
    onRelationChange: (String, String) -> Unit,
    showErrors: Boolean = false,
) {
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = if (expanded) 10.dp else 0.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Membres du foyer (facultatif)", style = MaterialTheme.typography.titleMedium)
                    // Fiches ajoutées / membres possibles d'après le nombre saisi (chef non compté).
                    Text(
                        "Membres ajoutés : ${members.size} / ${declaredMembers?.minus(1) ?: "?"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OnipBlue,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onToggle) {
                    Icon(
                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "Réduire" else "Afficher",
                    )
                }
            }

            if (expanded) {
                members.forEach { member ->
                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(bottom = 14.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = member.nom, onValueChange = { onNomChange(member.key, it) },
                                label = { Text("Nom") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            )
                            OutlinedTextField(
                                value = member.postnom, onValueChange = { onPostnomChange(member.key, it) },
                                label = { Text("Postnom") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            )
                            OutlinedTextField(
                                value = member.prenom, onValueChange = { onPrenomChange(member.key, it) },
                                label = { Text("Prénom") }, singleLine = true, keyboardOptions = fieldKeyboardOptions,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            )
                            OutlinedTextField(
                                value = TextFieldValue(member.dateNaissance, TextRange(member.dateNaissance.length)),
                                onValueChange = { onDateNaissanceChange(member.key, it.text) },
                                label = { Text("Date de naissance (JJ-MM-AAAA)*") }, singleLine = true, keyboardOptions = dateKeyboardOptions,
                                isError = member.filled && dateErrorShown(member.dateNaissance, showErrors) != null,
                                supportingText = (if (member.filled) dateErrorShown(member.dateNaissance, showErrors) else null)
                                    ?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            )
                            SexeSelector(value = member.sexe, onChange = { onSexeChange(member.key, it) })
                            if (showErrors && member.sexeManquant) FieldError("Sexe obligatoire : cochez Masculin ou Féminin.")
                            RelationDropdown(value = member.relation, onChange = { onRelationChange(member.key, it) })
                        }
                        IconButton(onClick = { onRemove(member.key) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Retirer ce membre")
                        }
                    }
                }
                limitMessage?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  Ajouter un membre", modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

/** "Vous êtes affecté dans la zone A" + lieu de la zone, ou un rappel si aucune zone. */
@Composable
fun ZoneBanner(zone: AgentZone?, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
        colors = CardDefaults.cardColors(containerColor = if (zone != null) OnipBlue.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            if (zone != null) {
                Text(
                    if (zone.isMultiZone) "Vous êtes affecté dans les zones ${zone.codesLabel}" else "Vous êtes affecté dans la zone ${zone.code}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = OnipBlue,
                )
                // Communes et quartiers confiés (par le superviseur ou le chef d'équipe) — ou ceux de
                // toute la zone si rien n'a été confié en particulier.
                if (zone.communes.isNotEmpty()) {
                    Text(
                        "Commune(s) : " + zone.communes.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (zone.quartiers.isNotEmpty()) {
                    Text(
                        "Quartier(s) : " + zone.quartiers.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (zone.place.isNotBlank()) {
                    Text(zone.place, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Text(
                    "Vous n'êtes affecté à aucune zone pour le moment.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TopBarAvatar(photoDataUrl: String?) {
    val bitmapState = produceState<Bitmap?>(initialValue = null, key1 = photoDataUrl) {
        value = photoDataUrl?.let { dataUrl ->
            runCatching {
                val bytes = Base64.decode(dataUrl.substringAfter(","), Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        }
    }
    val bitmap = bitmapState.value
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Profil",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(32.dp).clip(CircleShape),
        )
    } else {
        Icon(Icons.Filled.Person, contentDescription = "Profil")
    }
}

// Galerie des photos déjà prises (jusqu'à MAX_HOUSEHOLD_PHOTOS), 2 par ligne, chacune avec son
// propre bouton de suppression — la prise elle-même reste sur un unique bouton (cf. StepCard 5).
@Composable
private fun PhotoGallery(paths: List<String>, onRemove: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        paths.chunked(2).forEach { rowPaths ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                rowPaths.forEach { path ->
                    PhotoThumbnail(path = path, onRemove = { onRemove(path) }, modifier = Modifier.weight(1f))
                }
                if (rowPaths.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PhotoThumbnail(path: String, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val bitmapState = produceState<Bitmap?>(initialValue = null, key1 = path) {
        value = runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
    }
    Box(modifier = modifier) {
        bitmapState.value?.let { bitmap ->
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Photo de la fiche",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(8.dp)),
            )
        }
        IconButton(
            onClick = onRemove,
            modifier = Modifier.align(Alignment.TopEnd).size(28.dp)
                .background(MaterialTheme.colorScheme.surface, CircleShape),
        ) {
            Icon(Icons.Filled.Close, contentDescription = "Retirer cette photo", modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun StepCard(number: Int, title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
                Box(
                    modifier = Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$number", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
                }
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 10.dp))
            }
            content()
        }
    }
}

/** Texte rouge sous un champ obligatoire non renseigné. */
@Composable
private fun FieldError(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
    )
}

/** Erreur de date à afficher : dès que la date est entière (10 caractères), ou après « Enregistrer ». */
private fun dateErrorShown(text: String, showErrors: Boolean): String? =
    if (showErrors || text.length >= 10) birthDateError(text) else null
