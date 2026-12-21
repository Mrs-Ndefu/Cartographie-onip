package com.onip.cartoonip.ui.reperage

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onip.cartoonip.data.AppContainer
import com.onip.cartoonip.data.GPS_MAX_PRECISION_METERS
import com.onip.cartoonip.data.GpsWarmup
import com.onip.cartoonip.data.LocationHelper
import com.onip.cartoonip.data.QSection
import com.onip.cartoonip.data.SiteQuestionnaire
import com.onip.cartoonip.data.model.CapturedSite
import com.onip.cartoonip.data.model.ZoneSiteOption
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * État du formulaire de fiche de repérage de site : les champs d'identification (Q7 a à f, j,
 * série GPS) et le GPS restent des champs dédiés ; toutes les autres questions du questionnaire
 * terrain (Module 0 à 5 + rubriques de l'ancienne fiche) sont dans [answers], indexées par leur
 * clé (cf. SiteQuestionnaire). Rien n'est obligatoire : [save] accepte la fiche à tout stade de
 * remplissage, comme le reste de l'app terrain tolère un brouillon synchronisé puis complété.
 */
data class SiteFormState(
    val siteId: String = UUID.randomUUID().toString(),
    val isEditing: Boolean = false,

    val locating: Boolean = false,
    val locationError: String? = null,
    val locationProgress: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val gpsPrecision: Double? = null,

    // Q7. Identité du site / bureau
    val province: String = "",
    val ville: String = "",
    val commune: String = "",
    val quartierGroupement: String = "",
    val villageAvenueRue: String = "",
    val nomSite: String = "",
    val numeroTelephone: String = "",
    val serieTelephoneGps: String = "",

    // Questionnaire terrain : clé -> réponse ("A|B" pour un choix multiple, "OUI"/"NON").
    val answers: Map<String, String> = emptyMap(),

    val saving: Boolean = false,
    val saveError: String? = null,
)

class ReperageFormViewModel : ViewModel() {

    private val locationHelper = LocationHelper(AppContainer.appContext)

    // Nouvelle fiche : date d'évaluation pré-remplie avec la date du jour (modifiable), pour
    // qu'aucune fiche ne parte sans date et éviter les dates mal tapées (cf. normalizeIsoDate).
    private val _uiState = MutableStateFlow(SiteFormState(answers = mapOf(DATE_EVALUATION to LocalDate.now().format(DISPLAY_DATE))))
    val uiState: StateFlow<SiteFormState> = _uiState.asStateFlow()

    val sections: List<QSection> = SiteQuestionnaire.sections(AppContainer.appContext)
    private val jsonKeys: Set<String> = SiteQuestionnaire.jsonKeys(AppContainer.appContext)

    // Chef d'équipe : le nom du site se choisit uniquement parmi les sites de sa zone (importés
    // depuis le tableau de bord), et ce choix remplit province, ville/territoire, commune et
    // adresse. Les autres rôles gardent la saisie libre.
    val restrictToZoneSites: Boolean = AppContainer.agentRole.value == "CHEF_EQUIPE"
    val zoneSites: StateFlow<List<ZoneSiteOption>> = AppContainer.zoneSites

    // Chef d'équipe : site ajouté (absent de la liste de sa zone) — identification saisie
    // librement, puis le même questionnaire qu'un site de la liste.
    private val _freeSite = MutableStateFlow(false)
    val freeSite: StateFlow<Boolean> = _freeSite.asStateFlow()

    fun setFreeSite(free: Boolean) {
        _freeSite.value = free
        // Province et ville de la zone préremplies, comme pour un site de la liste.
        val zone = AppContainer.agentZone.value
        if (free && zone != null) update {
            copy(
                province = province.ifBlank { zone.province?.uppercase().orEmpty() },
                ville = ville.ifBlank { zone.ville?.uppercase().orEmpty() },
            )
        }
    }

    // Communes de la zone : seul choix proposé pour la commune quand la fiche est restreinte.
    val zoneCommunes: List<String> = AppContainer.agentZone.value?.communes.orEmpty()

    init {
        // GPS préchauffé dès l'ouverture de la fiche (cf. GpsWarmup).
        GpsWarmup.acquire(AppContainer.appContext)
        if (restrictToZoneSites) {
            viewModelScope.launch { AppContainer.refreshZoneSites() }
        }
    }

    fun preselectZoneSite(zoneSiteId: String) {
        AppContainer.zoneSites.value.firstOrNull { it.id == zoneSiteId }?.let(::onZoneSiteSelected)
    }

    fun onZoneSiteSelected(option: ZoneSiteOption) = update {
        copy(
            nomSite = option.nomSite.uppercase(),
            province = option.province?.uppercase() ?: province,
            ville = option.villeTerritoire?.uppercase() ?: ville,
            commune = option.commune?.uppercase().orEmpty(),
            quartierGroupement = option.quartier?.uppercase() ?: quartierGroupement,
            villageAvenueRue = option.adresse?.uppercase() ?: villageAvenueRue,
        )
    }

    // Fiche déjà chargée : ne pas écraser les corrections en cours quand l'écran réapparaît
    // (cf. CaptureViewModel.loadForEdit).
    private var loadedEditId: String? = null

    fun loadForEdit(id: String) {
        if (loadedEditId == id) return
        val site = AppContainer.siteStore.get(id) ?: return
        loadedEditId = id
        _uiState.value = SiteFormState(
            siteId = site.id,
            isEditing = true,
            latitude = site.latitude,
            longitude = site.longitude,
            altitude = site.altitude,
            gpsPrecision = site.gpsPrecision,
            province = site.province,
            ville = site.ville,
            commune = site.commune,
            quartierGroupement = site.quartierGroupement,
            villageAvenueRue = site.villageAvenueRue,
            nomSite = site.nomSite,
            numeroTelephone = site.numeroTelephone,
            serieTelephoneGps = site.serieTelephoneGps,
            answers = (site.questionnaire.orEmpty() + SiteQuestionnaire.boundAnswers(site)).let { a ->
                // Stockée AAAA-MM-JJ (format du serveur), affichée JJ-MM-AAAA dans le formulaire.
                a[DATE_EVALUATION]?.let { iso -> a + (DATE_EVALUATION to isoToDisplay(iso)) } ?: a
            },
        )
        // Fiche d'un site absent de la liste de la zone : on la rouvre en saisie libre.
        if (restrictToZoneSites && site.nomSite.isNotBlank()
            && AppContainer.zoneSites.value.none { it.nomSite.equals(site.nomSite, ignoreCase = true) }) {
            _freeSite.value = true
        }
    }

    // Changer de province/ville vide les champs qui en dépendent (listes en cascade).
    fun onProvinceChange(v: String) = update { copy(province = v.uppercase(), ville = "", commune = "", quartierGroupement = "") }
    fun onVilleChange(v: String) = update { copy(ville = v.uppercase(), commune = "", quartierGroupement = "") }
    fun onCommuneChange(v: String) = update {
        copy(commune = v.uppercase(), quartierGroupement = if (v.equals(commune, ignoreCase = true)) quartierGroupement else "")
    }
    fun onQuartierGroupementChange(v: String) = update { copy(quartierGroupement = v.uppercase()) }
    fun onVillageAvenueRueChange(v: String) = update { copy(villageAvenueRue = v.uppercase()) }
    fun onNomSiteChange(v: String) = update { copy(nomSite = v.uppercase()) }
    fun onNumeroTelephoneChange(v: String) = update { copy(numeroTelephone = v) }
    fun onSerieTelephoneGpsChange(v: String) = update { copy(serieTelephoneGps = v) }

    /** Réponse à une question du questionnaire ("" efface la réponse). */
    fun onAnswer(key: String, value: String) = update {
        copy(answers = if (value.isBlank()) answers - key else answers + (key to value))
    }

    fun captureLocation() {
        update { copy(locating = true, locationError = null, locationProgress = null) }
        viewModelScope.launch {
            if (!locationHelper.hasPermission()) {
                update { copy(locating = false, locationError = "Autorisation de localisation refusée.") }
                return@launch
            }
            if (!locationHelper.isGpsEnabled()) {
                update { copy(locating = false, locationError = "Le GPS du téléphone est désactivé (ou en mode « économie de batterie ») : activez la localisation en mode « haute précision », puis réessayez.") }
                return@launch
            }
            GpsWarmup.retry(AppContainer.appContext)
            val fix = locationHelper.bestFix(onProgress = { p -> update { copy(locationProgress = p.message) } })
                ?: locationHelper.recentLastKnown()
            if (fix == null) {
                update { copy(locating = false, locationProgress = null, locationError = "Aucun satellite trouvé — sans internet, placez-vous à l'extérieur, loin des bâtiments, et réessayez (le premier relevé peut prendre quelques minutes).") }
            } else {
                update {
                    copy(
                        locating = false,
                        locationProgress = null,
                        locationError = null,
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        altitude = fix.altitude,
                        gpsPrecision = fix.accuracyMeters.toDouble(),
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

    fun save(onDone: () -> Unit) {
        val state = _uiState.value
        // Précision exigée : 5 m au plus (position facultative pour un site, mais vérifiée si relevée).
        if ((state.gpsPrecision ?: 0.0) > GPS_MAX_PRECISION_METERS) {
            update {
                copy(saveError = "Site non enregistré : précision GPS supérieure à ${GPS_MAX_PRECISION_METERS.toInt()} m. " +
                    "Relevez à nouveau la position (entre 2 et ${GPS_MAX_PRECISION_METERS.toInt()} m).")
            }
            return
        }
        update { copy(saving = true, saveError = null) }
        viewModelScope.launch {
            val now = Instant.now().toString()
            val existing = AppContainer.siteStore.get(state.siteId)

            val base = CapturedSite(
                id = state.siteId,
                province = state.province.trim(),
                ville = state.ville.trim(),
                commune = state.commune.trim(),
                quartierGroupement = state.quartierGroupement.trim(),
                villageAvenueRue = state.villageAvenueRue.trim(),
                nomSite = state.nomSite.trim(),
                numeroTelephone = state.numeroTelephone.trim(),
                serieTelephoneGps = state.serieTelephoneGps.trim(),
                latitude = state.latitude,
                longitude = state.longitude,
                altitude = state.altitude,
                gpsPrecision = state.gpsPrecision,
                questionnaire = state.answers
                    .filterKeys { it in jsonKeys }
                    .mapValues { it.value.trim() }
                    .filterValues { it.isNotEmpty() },
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                syncedAt = null,
            )
            // Enregistrée sur l'appareil, en attente : l'envoi au serveur se fait depuis l'accueil
            // ou la liste, après saisie du mot de passe (cf. SecureSync).
            // Date d'évaluation remise au format AAAA-MM-JJ (tapée jour en premier, elle est
            // retournée) ; vide ou impossible : jour de création de la fiche.
            val createdDay = runCatching { Instant.parse(base.createdAt).atZone(ZoneId.systemDefault()).toLocalDate() }
                .getOrDefault(LocalDate.now())
            val answers = state.answers + (DATE_EVALUATION to normalizeIsoDate(state.answers[DATE_EVALUATION], createdDay))
            AppContainer.siteStore.upsert(SiteQuestionnaire.applyBound(base, answers))

            update { copy(saving = false) }
            onDone()
        }
    }

    private inline fun update(block: SiteFormState.() -> SiteFormState) {
        _uiState.value = _uiState.value.block()
    }
}

private const val DATE_EVALUATION = "dateEvaluation"
private val DISPLAY_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy")

/** AAAA-MM-JJ (valeur enregistrée) → JJ-MM-AAAA (saisie) ; une valeur illisible est laissée telle quelle. */
fun isoToDisplay(iso: String): String = runCatching { LocalDate.parse(iso).format(DISPLAY_DATE) }.getOrDefault(iso)

/**
 * Date saisie → AAAA-MM-JJ valide. Même lecture que le serveur (DateSaisie) : AAAA-MM-JJ gardée,
 * sinon les 8 chiffres relus jour-mois-année (09122026 tapé dans le champ donne "0912-20-26" →
 * 2026-12-09), puis année-mois-jour ; années 2000 à 2100 seulement. Rien d'exploitable : [fallback].
 */
fun normalizeIsoDate(raw: String?, fallback: LocalDate): String {
    fun plausible(d: LocalDate?) = d?.takeIf { it.year in 2000..2100 }
    fun tryParse(v: String, pattern: String?): LocalDate? = runCatching {
        if (pattern == null) LocalDate.parse(v)
        else LocalDate.parse(v, DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT))
    }.getOrNull()
    val v = raw?.trim().orEmpty()
    val digits = v.filter { it.isDigit() }
    val date = plausible(tryParse(v, null))
        ?: digits.takeIf { it.length == 8 }?.let { plausible(tryParse(it, "ddMMuuuu")) ?: plausible(tryParse(it, "uuuuMMdd")) }
    return (date ?: fallback).toString()
}


internal fun String.filterDigits(): String = filter { it.isDigit() }.take(9)
internal fun String.filterDecimal(): String {
    val cleaned = replace(',', '.').filter { it.isDigit() || it == '.' }
    val firstDot = cleaned.indexOf('.')
    if (firstDot == -1) return cleaned.take(9)
    return (cleaned.substring(0, firstDot + 1) + cleaned.substring(firstDot + 1).replace(".", "")).take(12)
}
