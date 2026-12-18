package com.onip.cartoonip.data.model

data class LoginRequest(val username: String, val password: String)

data class LoginResponse(
    val token: String,
    val expiresInMinutes: Long,
    val agent: AgentDto,
)

data class AgentDto(
    val id: String,
    val username: String,
    // Matricule ONIP (ONIP-00012) : identifiant stable, utilisable aussi pour se connecter.
    val matricule: String? = null,
    val fullName: String,
    val role: String,
    val active: Boolean,
    val photoDataUrl: String? = null,
    // Zone d'affectation : lettre ("A") et lieu ("KINSHASA / KINSHASA / GOMBE") ; null si aucune.
    val zoneCode: String? = null,
    val zonePlace: String? = null,
    // Repris séparément de zonePlace (qui les concatène pour l'affichage) : utilisés pour
    // restreindre les listes province/ville/commune de la saisie terrain (cf. CaptureScreen).
    val zoneProvince: String? = null,
    val zoneVille: String? = null,
    val zoneCommunes: List<String>? = null,
    // Communes / quartiers où travaille l'agent (confiés par son superviseur ou son chef
    // d'équipe, sinon toute la zone) : la saisie ne propose que ceux-là.
    val zoneQuartiers: List<String>? = null,
    // Ce qui a été explicitement confié (vide = toute la zone) — écran « Mon équipe ».
    val assignedCommunes: List<String>? = null,
    val assignedQuartiers: List<String>? = null,
    // Zones de travail : plusieurs pour un chef d'équipe, sinon la zone unique.
    val zones: List<ZoneInfo>? = null,
)

/** Une zone de travail : sa province, sa ville et toutes ses communes / quartiers. */
data class ZoneInfo(
    val id: String,
    val code: String? = null,
    val label: String? = null,
    val province: String? = null,
    val ville: String? = null,
    val communes: List<String> = emptyList(),
    val quartiers: List<String> = emptyList(),
)

/** Communes / quartiers confiés par le chef d'équipe à un de ses agents (vides = toute la zone). */
data class TerritoryRequest(val communes: List<String>, val quartiers: List<String>, val zoneId: String? = null)

data class ActiveRequest(val active: Boolean)

/**
 * Changement d'équipe fait par le chef d'équipe hors connexion, en attente d'envoi : quartiers
 * confiés (type "territory") ou blocage / déblocage (type "active"). Un seul par agent et par type :
 * le plus récent remplace le précédent.
 */
data class TeamOp(
    val type: String,
    val agentId: String,
    val agentName: String,
    val zoneId: String? = null,
    val communes: List<String> = emptyList(),
    val quartiers: List<String> = emptyList(),
    val active: Boolean = true,
)

/** Zone d'affectation de l'agent connecté : affichée sur l'écran de saisie et le profil, et sert
 *  aussi à restreindre les listes province/ville/commune à cette zone (cf. CaptureScreen). */
data class AgentZone(
    val code: String,
    val place: String,
    val province: String? = null,
    val ville: String? = null,
    // Communes / quartiers où il travaille (confiés, sinon ceux de toutes ses zones).
    val communes: List<String> = emptyList(),
    val quartiers: List<String> = emptyList(),
    // Toutes ses zones (chef d'équipe à plusieurs zones) ; vide = seulement la zone ci-dessus.
    val zones: List<ZoneInfo> = emptyList(),
) {
    /** "01-0001" ou "01-0001, 01-0002". */
    val codesLabel: String get() = zones.mapNotNull { it.code }.ifEmpty { listOf(code) }.joinToString(", ")

    val isMultiZone: Boolean get() = zones.size > 1

    /** Provinces de ses zones. */
    fun provinces(): List<String> = zones.mapNotNull { it.province }.distinct().ifEmpty { listOfNotNull(province) }

    /** Villes de ses zones dans cette province. */
    fun villesIn(province: String): List<String> =
        zones.filter { it.province.equals(province, ignoreCase = true) }.mapNotNull { it.ville }.distinct()
            .ifEmpty { listOfNotNull(ville) }

    /** Ses communes situées dans cette ville. */
    fun communesIn(ville: String): List<String> {
        val ofVille = zones.filter { it.ville.equals(ville, ignoreCase = true) }.flatMap { it.communes }
        if (ofVille.isEmpty()) return communes
        return communes.filter { c -> ofVille.any { it.equals(c, ignoreCase = true) } }
    }
}

/** Site importé (tableau de bord : Zones > Sites) appartenant à la zone de l'agent connecté —
 *  renvoyé par GET /api/me/zone-sites. Dans la fiche de repérage du chef d'équipe, choisir un
 *  nom de site remplit d'office province, ville/territoire, commune et adresse. */
data class ZoneSiteOption(
    val id: String,
    val nomSite: String,
    val adresse: String? = null,
    val province: String? = null,
    val villeTerritoire: String? = null,
    val commune: String? = null,
    val quartier: String? = null,
    val zoneCode: String? = null,
    // Une fiche de repérage portant ce nom de site existe déjà sur le serveur...
    val visite: Boolean = false,
    // ... et elle a tous ses champs obligatoires (« Visité complet »).
    val visiteComplete: Boolean = false,
)

data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

/** Dernière version publiée de l'app (GET api/app/latest). */
data class LatestAppDto(
    val versionCode: Int,
    val versionName: String,
    val downloadUrl: String,
)
