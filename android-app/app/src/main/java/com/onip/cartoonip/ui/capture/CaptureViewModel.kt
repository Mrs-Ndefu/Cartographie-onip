package com.onip.cartoonip.ui.capture

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onip.cartoonip.data.AppContainer
import com.onip.cartoonip.data.GPS_MAX_PRECISION_METERS
import com.onip.cartoonip.data.GpsWarmup
import com.onip.cartoonip.data.LocationHelper
import com.onip.cartoonip.data.RelationOptions
import com.onip.cartoonip.data.PhotoFiles
import com.onip.cartoonip.data.generateCodeMenage
import com.onip.cartoonip.data.provinceForVille
import com.onip.cartoonip.data.model.CapturedHousehold
import com.onip.cartoonip.data.model.CapturedMember
import com.onip.cartoonip.data.model.MAX_HOUSEHOLD_PHOTOS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.UUID

// Liste fixe des liens avec le chef de foyer (mêmes options que l'app React,
// types/household.ts) ; l'agent peut en ajouter d'autres (cf. RelationOptions).
val RELATION_OPTIONS = RelationOptions.STANDARD

data class MemberInput(
    val key: String = UUID.randomUUID().toString(),
    val nom: String = "",
    val postnom: String = "",
    val prenom: String = "",
    val dateNaissance: String = "",
    val sexe: String? = null,
    val relation: String = "",
) {
    // Seules les fiches où un nom est saisi sont enregistrées : ce sont elles qui doivent être complètes.
    val filled get() = nom.isNotBlank() || postnom.isNotBlank() || prenom.isNotBlank()
    val sexeManquant get() = filled && sexe == null
    val dateInvalide get() = filled && !isValidBirthDate(dateNaissance)
}

/**
 * Parcelle dont le foyer en cours reprend le GPS et l'adresse (un seul relevé par parcelle). Ces
 * champs ne se modifient plus ; seuls ceux que la parcelle n'a pas renseignés restent à saisir.
 */
data class ParcelleInfo(
    val id: String,
    val adresse: String,
    val autresFoyers: Int,
    val quartierManquant: Boolean,
    val rueManquante: Boolean,
    val numeroManquant: Boolean,
)

data class CaptureUiState(
    val householdId: String = UUID.randomUUID().toString(),
    // Nombre de membres du foyer, chef compris, saisi au-dessus du chef de foyer. Obligatoire :
    // 1 = le chef vit seul ; sinon l'agent peut ajouter jusqu'à (nombre - 1) fiches membres.
    val declaredMembersText: String = "",
    // Message affiché quand l'agent tente d'ajouter une fiche au-delà du nombre déclaré.
    val memberLimitMessage: String? = null,
    val chefNom: String = "",
    val chefPostnom: String = "",
    val chefPrenom: String = "",
    val chefDateNaissance: String = "",
    val chefSexe: String? = null,
    val province: String = "",
    val ville: String = "",
    val commune: String = "",
    val quartier: String = "",
    val rue: String = "",
    val numero: String = "",
    val immeuble: String = "",
    val appartement: String = "",
    val etage: String = "",
    val members: List<MemberInput> = emptyList(),
    val membersExpanded: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationPrecision: Double? = null,
    // Position reprise du cache du téléphone faute de relevé frais — signalée à l'agent.
    val locationStale: Boolean = false,
    val gpsLoading: Boolean = false,
    val gpsError: String? = null,
    // Avancement de la recherche (temps écoulé, satellites captés), affiché pendant l'attente.
    val gpsProgress: String? = null,
    val generatedCode: String? = null,
    val photoPaths: List<String> = emptyList(),
    val photoError: String? = null,
    val isSaving: Boolean = false,
    val saveError: String? = null,
    val savedCode: String? = null,
    val isEditing: Boolean = false,
    // Parcelle déjà enregistrée : GPS et adresse repris et verrouillés. Null = parcelle nouvelle.
    val parcelle: ParcelleInfo? = null,
    // Premier foyer de la parcelle, conservé dans la fiche (null pour un premier foyer).
    val parcelleId: String? = null,
    // Même chef au même emplacement de la même parcelle : ce foyer est déjà sur l'appareil.
    val dejaEnregistre: Boolean = false,
    // Passe à true quand l'agent appuie sur « Enregistrer » avec des champs manquants : les
    // messages rouges s'affichent alors sous chacun de ces champs.
    val showErrors: Boolean = false,
) {
    // À partir du deuxième foyer, il faut pouvoir distinguer les logements de la parcelle.
    val emplacementManquant get() = parcelleId != null && appartement.isBlank() && etage.isBlank()
    val hasLocation get() = latitude != null && longitude != null
    val chefFilled get() = chefNom.isNotBlank()
    // Adresse : province, ville, commune, quartier, rue et numéro obligatoires ; immeuble,
    // appartement (sauf foyer suivant d'une parcelle) et étage facultatifs.
    val addressFilled get() = province.isNotBlank() && ville.isNotBlank() && commune.isNotBlank()
    // Le code étant dérivé du GPS + chef + adresse (cf. CodeGenerator), le GPS est désormais une
    // condition de génération, pas seulement de soumission.
    val canGenerateCode get() = hasLocation && chefFilled && addressFilled

    // Précision GPS exigée : 5 m au plus. Au-delà, on n'enregistre pas (sauf foyer suivant d'une
    // parcelle : la position, reprise du premier foyer, ne peut plus être relevée ici).
    val gpsTropImprecis get() = parcelle == null && hasLocation && (locationPrecision ?: 0.0) > GPS_MAX_PRECISION_METERS
    // Quartier obligatoire, sauf s'il est repris d'une parcelle qui l'a déjà.
    val quartierManquant get() = quartier.isBlank() && (parcelle == null || parcelle.quartierManquant)
    // Rue et numéro obligatoires, sauf s'ils sont repris d'une parcelle qui les a déjà.
    val rueManquante get() = rue.isBlank() && (parcelle == null || parcelle.rueManquante)
    val numeroManquant get() = numero.isBlank() && (parcelle == null || parcelle.numeroManquant)
    val chefSexeManquant get() = chefSexe == null
    val chefDateInvalide get() = !isValidBirthDate(chefDateNaissance)
    val membresIncomplets get() = members.any { it.sexeManquant || it.dateInvalide }
    val hasPhoto get() = photoPaths.isNotEmpty()
    val canAddPhoto get() = photoPaths.size < MAX_HOUSEHOLD_PHOTOS

    // Chef + membres additionnels — recalculé automatiquement à chaque ajout/retrait de fiche
    // membre, jamais saisi à la main (cf. demande "synchronisé avec l'ajout de fiches").
    val totalMembers get() = 1 + members.size

    // null = pas encore saisi, ou hors limites.
    // Aucun plafond : un foyer peut compter autant de membres que nécessaire, pas seulement
    // jusqu'à la taille de la fiche papier.
    val declaredMembers: Int? get() = declaredMembersText.toIntOrNull()?.takeIf { it >= 1 }

    // Remplir les fiches membres n'est pas obligatoire ; il ne faut simplement pas plus de fiches
    // que le nombre déclaré (cas où l'agent a baissé le nombre après avoir ajouté des fiches).
    val membersConsistent: Boolean
        get() = declaredMembers != null && totalMembers <= declaredMembers!!

    // Le GPS est obligatoire ; la photo de la fiche est recommandée mais pas bloquante (utile si
    // l'appareil photo est indisponible ou pour compléter plus tard).
    // Une précision GPS faible ne bloque pas l'enregistrement : l'agent est averti et confirme
    // (cf. gpsWarning), et le foyer est signalé à contrôler sur le tableau de bord.
    val canSubmit get() = canGenerateCode && generatedCode != null && hasLocation && membersConsistent &&
        !emplacementManquant && !dejaEnregistre && !gpsTropImprecis && !quartierManquant &&
        !rueManquante && !numeroManquant &&
        !chefSexeManquant && !chefDateInvalide && !membresIncomplets

    // Ce qui bloque encore l'enregistrement, pour l'indiquer à l'agent sous le bouton grisé.
    val missingForSubmit: List<String>
        get() = buildList {
            if (!hasLocation) add("le GPS")
            if (gpsTropImprecis) add("un relevé GPS de ${GPS_MAX_PRECISION_METERS.toInt()} m ou moins")
            if (province.isBlank()) add("la province")
            if (ville.isBlank()) add("la ville")
            if (commune.isBlank()) add("la commune")
            if (quartierManquant) add("le quartier")
            if (rueManquante) add("la rue / avenue / village")
            if (numeroManquant) add("le numéro")
            if (emplacementManquant) add("l'appartement ou l'étage (ou une précision : annexe, fond de cour…)")
            if (chefNom.isBlank()) add("le nom du chef de foyer")
            if (chefDateInvalide) add("la date de naissance du chef de foyer")
            if (chefSexeManquant) add("le sexe du chef de foyer")
            if (membresIncomplets) add("la date de naissance et le sexe de chaque membre saisi")
            val declared = declaredMembers
            when {
                declared == null -> add("le nombre de membres (chef compris, au moins 1)")
                totalMembers > declared -> add("un nombre de membres d'au moins $totalMembers, ou retirez des fiches")
            }
        }
}

class CaptureViewModel : ViewModel() {

    private val locationHelper = LocationHelper(AppContainer.appContext)

    private val _uiState = MutableStateFlow(CaptureUiState())
    val uiState: StateFlow<CaptureUiState> = _uiState.asStateFlow()

    init {
        // GPS préchauffé dès l'ouverture de la fiche (cf. GpsWarmup) : la puce cherche les
        // satellites pendant la saisie, la position est souvent prête au moment du relevé.
        GpsWarmup.acquire(AppContainer.appContext)
        // Recharge la fiche de l'agent : photo de profil (barre du haut, pas persistée) et zone
        // d'affectation (peut avoir changé depuis la dernière ouverture). Hors connexion, on
        // garde la dernière zone connue.
        viewModelScope.launch {
            runCatching { AppContainer.api().agent.me() }.getOrNull()?.let { AppContainer.applyAgent(it) }
        }
    }

    // Toute saisie est forcée en majuscules — convention de la fiche papier FACM01.
    private fun String.toFieldCase() = uppercase()

    // Pendant la saisie d'un nouveau foyer, le code suit le GPS, le nom du chef et l'adresse ; il devient
    // définitif à l'enregistrement (cf. update).
    fun onChefNomChange(v: String) = update { copy(chefNom = v.toFieldCase()) }
    fun onChefPostnomChange(v: String) = update { copy(chefPostnom = v.toFieldCase()) }
    fun onChefPrenomChange(v: String) = update { copy(chefPrenom = v.toFieldCase()) }
    fun onChefDateNaissanceChange(v: String) = update { copy(chefDateNaissance = formatDateDigits(v)) }
    fun onChefSexeChange(v: String) = update { copy(chefSexe = v) }
    // Changer de province vide la ville et la commune (elles appartenaient à l'ancienne province).
    fun onProvinceChange(v: String) = update { copy(province = v.toFieldCase(), ville = "", commune = "", quartier = "") }

    // Une ville de la liste impose sa province ; une ville saisie librement garde la province
    // choisie à la main.
    fun onVilleChange(v: String) = update {
        copy(
            ville = v.toFieldCase(),
            commune = "",
            quartier = "",
            province = provinceForVille(v)?.toFieldCase() ?: province,
        )
    }
    fun onCommuneChange(v: String) = update { copy(commune = v.toFieldCase(), quartier = "") }
    fun onQuartierChange(v: String) = update { copy(quartier = v.toFieldCase()) }
    fun onRueChange(v: String) = update { copy(rue = v.toFieldCase()) }
    fun onNumeroChange(v: String) = update { copy(numero = v.toFieldCase()) }
    fun onImmeubleChange(v: String) = update { copy(immeuble = v.toFieldCase()) }
    fun onAppartementChange(v: String) = update { copy(appartement = v.toFieldCase()) }
    fun onEtageChange(v: String) = update { copy(etage = v.toFieldCase()) }

    fun toggleMembersExpanded() = update { copy(membersExpanded = !membersExpanded) }

    fun onDeclaredMembersChange(v: String) = update {
        // Pas de plafond sur le nombre de membres : seule limite, la saisie reste à 4 chiffres
        // (9999), largement suffisant, pour éviter un champ qui défile indéfiniment.
        val text = v.filter { it.isDigit() }.take(4)
        copy(
            declaredMembersText = text,
            memberLimitMessage = null,
            // Rubrique Membres dépliée dès qu'il y a des membres à ajouter.
            membersExpanded = membersExpanded || (text.toIntOrNull() ?: 0) > 1,
        )
    }

    // L'agent ajoute lui-même les fiches membres, jusqu'au nombre déclaré (chef compris) ;
    // au-delà, il doit d'abord augmenter ce nombre.
    fun addMember() = update {
        val declared = declaredMembers
        if (declared == null || totalMembers >= declared) {
            copy(
                memberLimitMessage = if (declared == null) {
                    "Saisissez d'abord le nombre de membres du foyer (chef compris) en haut du formulaire."
                } else {
                    "Le foyer compte $declared membre(s), chef compris. Pour ajouter un autre membre, " +
                        "modifiez d'abord le nombre de membres en haut du formulaire."
                },
            )
        } else {
            copy(members = members + MemberInput(), membersExpanded = true, memberLimitMessage = null)
        }
    }

    fun removeMember(key: String) = update {
        copy(members = members.filterNot { it.key == key }, memberLimitMessage = null)
    }


    fun onMemberNomChange(key: String, v: String) = updateMember(key) { copy(nom = v.toFieldCase()) }
    fun onMemberPostnomChange(key: String, v: String) = updateMember(key) { copy(postnom = v.toFieldCase()) }
    fun onMemberPrenomChange(key: String, v: String) = updateMember(key) { copy(prenom = v.toFieldCase()) }
    fun onMemberDateNaissanceChange(key: String, v: String) = updateMember(key) { copy(dateNaissance = formatDateDigits(v)) }
    fun onMemberSexeChange(key: String, v: String) = updateMember(key) { copy(sexe = v) }
    fun onMemberRelationChange(key: String, v: String) = updateMember(key) { copy(relation = v) }

    private inline fun updateMember(key: String, block: MemberInput.() -> MemberInput) {
        update { copy(members = members.map { if (it.key == key) it.block() else it }) }
    }

    // Le code est calculé dès que le GPS, le chef et l'adresse sont renseignés, et suit la saisie
    // tant que le foyer n'est pas enregistré : figé dès la première lettre du nom, il serait le
    // même pour deux chefs d'une même parcelle (même GPS). Un foyer déjà enregistré garde son code.
    private inline fun update(block: CaptureUiState.() -> CaptureUiState) {
        _uiState.value = _uiState.value.block().withCode()
    }

    private fun CaptureUiState.withCode(): CaptureUiState {
        if (isEditing) return this
        if (!canGenerateCode) return copy(generatedCode = null, dejaEnregistre = false)
        val code = generateCodeMenage(
            latitude = latitude!!,
            longitude = longitude!!,
            chefNom = chefNom,
            chefPostnom = chefPostnom,
            chefPrenom = chefPrenom,
            province = province,
            ville = ville,
            commune = commune,
            quartier = quartier,
            rue = rue,
            numero = numero,
            immeuble = immeuble,
            etage = etage,
            appartement = appartement,
        )
        // Même chef au même emplacement de la parcelle : c'est le même foyer, saisi deux fois.
        val doublon = parcelleId != null && !emplacementManquant &&
            AppContainer.captureStore.households.value.any { it.id != householdId && it.codeMenage == code }
        return copy(generatedCode = code, dejaEnregistre = doublon)
    }

    private fun parcelleInfo(source: CapturedHousehold, exceptId: String? = null) = ParcelleInfo(
        id = source.parcelleKey,
        adresse = listOf(
            listOf(source.rue, source.numero).filter { it.isNotBlank() }.joinToString(" "),
            source.quartier, source.commune, source.ville, source.province,
        ).filter { it.isNotBlank() }.distinct().joinToString(", "),
        autresFoyers = AppContainer.captureStore.onParcelle(source.parcelleKey).count { it.id != exceptId },
        quartierManquant = source.quartier.isBlank(),
        rueManquante = source.rue.isBlank(),
        numeroManquant = source.numero.isBlank(),
    )

    private var loadedParcelleFrom: String? = null

    /** Ouverture depuis le Journal (une seule fois : l'écran réapparaît après une photo). */
    fun loadParcelle(householdId: String) {
        if (loadedParcelleFrom == householdId) return
        loadedParcelleFrom = householdId
        startOnParcelle(householdId)
    }

    /**
     * Nouveau foyer sur la parcelle d'un foyer déjà enregistré : même GPS, même adresse. L'agent
     * ne saisit que l'emplacement (immeuble, étage, appartement) et les personnes.
     */
    fun startOnParcelle(householdId: String) {
        val source = AppContainer.captureStore.get(householdId) ?: return
        if (source.latitude == null || source.longitude == null) return
        _uiState.value = CaptureUiState(
            province = source.province,
            ville = source.ville,
            commune = source.commune,
            quartier = source.quartier,
            rue = source.rue,
            numero = source.numero,
            immeuble = source.immeuble,
            latitude = source.latitude,
            longitude = source.longitude,
            locationPrecision = source.locationPrecision,
            parcelle = parcelleInfo(source),
            parcelleId = source.parcelleKey,
        )
    }

    // Foyer déjà chargé dans ce formulaire : l'écran relance loadForEdit chaque fois qu'il
    // réapparaît (retour de l'appareil photo, d'un autre écran) ; recharger la version
    // enregistrée effacerait alors les corrections en cours.
    private var loadedEditId: String? = null

    /** Recharge un foyer déjà enregistré localement pour le corriger (une seule fois). */
    fun loadForEdit(householdId: String) {
        if (loadedEditId == householdId) return
        val h = AppContainer.captureStore.get(householdId) ?: return
        loadedEditId = householdId
        // GPS et adresse verrouillés pour un foyer ajouté sur une parcelle, et pour le premier
        // foyer dès qu'un autre de la parcelle est parti au serveur (il ne suivrait plus).
        val autres = AppContainer.captureStore.onParcelle(h.parcelleKey).filter { it.id != h.id }
        val verrou = h.parcelleId != null || autres.any { it.syncedAt != null }
        _uiState.value = CaptureUiState(
            householdId = h.id,
            chefNom = h.chefNom,
            chefPostnom = h.chefPostnom,
            chefPrenom = h.chefPrenom,
            chefDateNaissance = h.chefDateNaissance,
            chefSexe = h.chefSexe,
            province = h.province,
            ville = h.ville,
            commune = h.commune,
            quartier = h.quartier,
            rue = h.rue,
            numero = h.numero,
            immeuble = h.immeuble,
            appartement = h.appartement,
            etage = h.etage,
            declaredMembersText = (h.nombreMembres ?: (1 + h.membres.size)).toString(),
            members = h.membres.map {
                MemberInput(
                    nom = it.nom, postnom = it.postnom, prenom = it.prenom,
                    dateNaissance = it.dateNaissance,
                    sexe = it.sexe, relation = it.relation,
                )
            },
            membersExpanded = h.membres.isNotEmpty(),
            latitude = h.latitude,
            longitude = h.longitude,
            locationPrecision = h.locationPrecision,
            generatedCode = h.codeMenage,
            photoPaths = h.photoPaths,
            isEditing = true,
            parcelle = if (verrou) parcelleInfo(h, exceptId = h.id) else null,
            parcelleId = h.parcelleId,
        )
    }

    fun captureLocation() {
        update { copy(gpsLoading = true, gpsError = null, gpsProgress = null) }
        viewModelScope.launch {
            if (!locationHelper.hasPermission()) {
                update { copy(gpsLoading = false, gpsError = "Autorisation de localisation refusée.") }
                return@launch
            }
            if (!locationHelper.isGpsEnabled()) {
                update { copy(gpsLoading = false, gpsError = "Le GPS du téléphone est désactivé (ou en mode « économie de batterie ») : activez la localisation en mode « haute précision », puis réessayez.") }
                return@launch
            }
            GpsWarmup.retry(AppContainer.appContext)
            val fix = locationHelper.bestFix(onProgress = { p -> update { copy(gpsProgress = p.message) } })
                ?: locationHelper.recentLastKnown()
            if (fix == null) {
                update { copy(gpsLoading = false, gpsProgress = null, gpsError = "Aucun satellite trouvé — sans internet, placez-vous à l'extérieur, loin des bâtiments, et réessayez (le premier relevé peut prendre quelques minutes).") }
            } else {
                update {
                    copy(
                        gpsLoading = false,
                        gpsProgress = null,
                        gpsError = null,
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        locationPrecision = fix.accuracyMeters.toDouble(),
                        locationStale = fix.stale,
                    )
                }
            }
        }
    }

    /** « Arrêter » : garde la meilleure position déjà reçue (ou signale qu'il n'y en a pas). */
    fun stopLocation() = locationHelper.stop()

    override fun onCleared() {
        GpsWarmup.release()
    }

    // Emplacement de la photo en cours de prise — un seul bouton "Prendre une photo" réutilisé
    // pour toute la galerie (jusqu'à MAX_HOUSEHOLD_PHOTOS) plutôt qu'un bouton par emplacement ;
    // un jeton unique par prise (pas un simple index 0..3) pour que retirer une photo du milieu
    // de la galerie ne fasse jamais correspondre le mauvais fichier à la mauvaise position.
    private var pendingPhotoFile: File? = null

    fun photoFileUri(): Uri {
        val token = UUID.randomUUID().toString()
        val file = PhotoFiles.fileFor(AppContainer.appContext, _uiState.value.householdId, token)
        pendingPhotoFile = file
        return PhotoFiles.uriFor(AppContainer.appContext, file)
    }

    fun onPhotoCaptured(success: Boolean) {
        val file = pendingPhotoFile
        pendingPhotoFile = null
        // Le fichier existe-t-il vraiment et fait-il un poids plausible ? Certains appareils
        // renvoient "success" alors que le fichier est resté vide (annulation silencieuse).
        if (success && file != null && file.exists() && file.length() > 0) {
            // Compression (et sens de la photo) avant de l'ajouter à la galerie, hors du fil
            // d'affichage : une à deux secondes au plus.
            viewModelScope.launch {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { PhotoFiles.compress(file) }
                update { copy(photoPaths = (photoPaths + file.absolutePath).take(MAX_HOUSEHOLD_PHOTOS), photoError = null) }
            }
        } else if (success) {
            update { copy(photoError = "La photo n'a pas été enregistrée — réessayez.") }
        } else {
            update { copy(photoError = "Prise de photo annulée.") }
        }
    }

    fun removePhoto(path: String) = update { copy(photoPaths = photoPaths.filterNot { it == path }) }

    /** Appui sur « Enregistrer » alors que des champs manquent : affiche les messages en rouge. */
    fun revealErrors() = update { copy(showErrors = true) }

    fun submit(onDone: (CapturedHousehold) -> Unit) {
        val state = _uiState.value
        if (!state.canSubmit) return

        update { copy(isSaving = true, saveError = null) }
        viewModelScope.launch {
            val now = Instant.now().toString()
            // En modification, on garde la date de création d'origine et on force une
            // re-synchronisation (champs + photo) puisque le contenu a pu changer.
            val existing = AppContainer.captureStore.get(state.householdId)

            val household = CapturedHousehold(
                id = state.householdId,
                codeMenage = state.generatedCode!!,
                chefNom = state.chefNom.trim(),
                chefPostnom = state.chefPostnom.trim(),
                chefPrenom = state.chefPrenom.trim(),
                chefDateNaissance = state.chefDateNaissance.trim(),
                chefSexe = state.chefSexe,
                province = state.province.trim(),
                ville = state.ville.trim(),
                commune = state.commune.trim(),
                quartier = state.quartier.trim(),
                rue = state.rue.trim(),
                numero = state.numero.trim(),
                immeuble = state.immeuble.trim(),
                appartement = state.appartement.trim(),
                etage = state.etage.trim(),
                nombreMembres = state.declaredMembers,
                membres = state.members
                    .filter { it.nom.isNotBlank() || it.postnom.isNotBlank() || it.prenom.isNotBlank() }
                    .map {
                        CapturedMember(
                            nom = it.nom.trim(),
                            postnom = it.postnom.trim(),
                            prenom = it.prenom.trim(),
                            dateNaissance = it.dateNaissance.trim(),
                            sexe = it.sexe,
                            // Lien saisi librement : nettoyé, et écrit comme dans la liste s'il y est.
                            relation = RelationOptions.clean(it.relation)
                                ?.let { r -> RelationOptions.find(AppContainer.appContext, r) ?: r }
                                .orEmpty(),
                        )
                    },
                latitude = state.latitude,
                longitude = state.longitude,
                locationPrecision = state.locationPrecision,
                photoPaths = state.photoPaths,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                syncedAt = null,
                photoSyncedAt = null,
                parcelleId = state.parcelleId,
            )
            // Enregistré sur l'appareil, en attente : l'envoi au serveur se fait depuis l'accueil
            // ou le Journal, après saisie du mot de passe (cf. SecureSync).
            AppContainer.captureStore.upsert(household)
            if (state.isEditing && state.parcelleId == null) updateParcelle(household, now)
            // Liens saisis à la main : proposés dans la liste pour les foyers suivants.
            household.membres.forEach { m ->
                if (m.relation.isNotBlank()) RelationOptions.add(AppContainer.appContext, m.relation)
            }

            update { copy(isSaving = false, savedCode = household.codeMenage) }
            onDone(household)
        }
    }

    // Premier foyer corrigé (GPS ou adresse) : les autres foyers de la parcelle, pas encore
    // envoyés, suivent. Leur code ne change pas.
    private fun updateParcelle(premier: CapturedHousehold, now: String) {
        AppContainer.captureStore.onParcelle(premier.id)
            .filter { it.id != premier.id && it.syncedAt == null }
            .forEach {
                val suivi = it.copy(
                    province = premier.province,
                    ville = premier.ville,
                    commune = premier.commune,
                    quartier = premier.quartier.ifBlank { it.quartier },
                    rue = premier.rue.ifBlank { it.rue },
                    numero = premier.numero.ifBlank { it.numero },
                    latitude = premier.latitude,
                    longitude = premier.longitude,
                    locationPrecision = premier.locationPrecision,
                )
                if (suivi != it) AppContainer.captureStore.upsert(suivi.copy(updatedAt = now))
            }
    }

    fun resetForm() {
        _uiState.value = CaptureUiState()
    }
}

private val BIRTH_DATE = DateTimeFormatter.ofPattern("dd-MM-uuuu").withResolverStyle(ResolverStyle.STRICT)

/** Date de naissance JJ-MM-AAAA complète, réelle, pas dans le futur ni avant 1900. */
fun isValidBirthDate(text: String): Boolean {
    val date = runCatching { LocalDate.parse(text.trim(), BIRTH_DATE) }.getOrNull() ?: return false
    return !date.isAfter(LocalDate.now()) && date.year >= 1900
}

/** Message rouge sous le champ date (null = rien à signaler). */
fun birthDateError(text: String): String? = when {
    text.isBlank() -> "Date de naissance obligatoire."
    isValidBirthDate(text) -> null
    text.length < 10 -> "Date incomplète : JJ-MM-AAAA."
    else -> "Date impossible ou dans le futur."
}

/** Formate une saisie de chiffres en JJ-MM-AAAA au fil de la frappe (ajoute les "-" tout seul).
 * Format de date unique de l'application (foyers et fiches de repérage). */
fun formatDateDigits(raw: String): String {
    val digits = raw.filter { it.isDigit() }.take(8)
    return buildString {
        digits.forEachIndexed { index, c ->
            if (index == 2 || index == 4) append('-')
            append(c)
        }
    }
}
