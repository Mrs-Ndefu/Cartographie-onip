package com.onip.cartoonip.data.model

/** Présence d'un agent pour un jour : PRESENT, RETARD, ABSENT, EXCUSE (null = pas encore notée). */
data class AttendanceEntry(
    val agentId: String,
    val status: String? = null,
    val note: String? = null,
)

/** Présences d'un jour (date AAAA-MM-JJ) pour les agents du chef d'équipe. */
data class AttendanceDay(
    val date: String,
    val entries: List<AttendanceEntry> = emptyList(),
)
