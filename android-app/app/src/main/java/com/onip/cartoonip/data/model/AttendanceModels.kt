package com.onip.cartoonip.data.model

/** Présence d'un agent pour un jour : PRESENT, RETARD, ABSENT, EXCUSE (null = pas encore notée). */
data class AttendanceEntry(
    val agentId: String,
    val status: String? = null,
    val note: String? = null,
    // Heure (HH:mm) à laquelle le chef l'a notée, renvoyée par le serveur.
    val heure: String? = null,
)

/** Présences d'un jour (date AAAA-MM-JJ) pour les agents du chef d'équipe. */
data class AttendanceDay(
    val date: String,
    val entries: List<AttendanceEntry> = emptyList(),
)

/** Pointage du chef d'équipe lui-même : heure de l'appui (ISO-8601) et position, si connue. */
data class PointageRequest(
    val at: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val precision: Double? = null,
)

/** Pointage du jour du chef d'équipe (status null = pas encore pointé ; heures HH:mm, Kinshasa). */
data class Pointage(
    val date: String,
    val status: String? = null,
    val heure: String? = null,
    val heureLimite: String? = null,
)
