package com.onip.cartoonip.data

/**
 * Quand arrêter une recherche de position (cf. LocationHelper.bestFix). Fonction pure, sans Android.
 * - Aucun relevé satellite : on attend jusqu'à firstFixWaitMs (premier relevé sans internet), mais
 *   moins longtemps si une position approximative (Wi-Fi ou antennes mobiles) est déjà là :
 *   [COARSE_WAIT_MS] si presque aucun satellite n'est capté (intérieur : ils ne viendront pas),
 *   [COARSE_SKY_WAIT_MS] si au moins [MIN_SATELLITES] le sont (dehors : le relevé est proche).
 * - Objectif atteint (3 m) : on s'arrête tout de suite.
 * - Sinon, on s'arrête dès que la précision ne s'améliore plus : [STALL_MS] si elle est acceptable
 *   (≤ [GOOD_ENOUGH_METERS]), [WEAK_STALL_MS] si elle est faible ; au plus refineWaitMs.
 */
object GpsStopRule {
    val GOOD_ENOUGH_METERS = GPS_MAX_PRECISION_METERS.toFloat()
    const val STALL_MS = 8_000L
    const val WEAK_STALL_MS = 15_000L
    const val COARSE_WAIT_MS = 40_000L
    const val COARSE_SKY_WAIT_MS = 120_000L
    /** Il faut au moins 4 satellites pour calculer une position. */
    const val MIN_SATELLITES = 4

    /** [gpsAccuracy], [firstGpsFixAtMs] et [lastImprovementAtMs] ne portent que sur les satellites. */
    fun done(
        nowMs: Long,
        startMs: Long,
        firstGpsFixAtMs: Long,
        lastImprovementAtMs: Long,
        gpsAccuracy: Float?,
        hasCoarse: Boolean,
        satellitesVisible: Int,
        targetAccuracy: Float,
        firstFixWaitMs: Long,
        refineWaitMs: Long,
    ): Boolean {
        if (gpsAccuracy == null) {
            val wait = when {
                !hasCoarse -> firstFixWaitMs
                satellitesVisible >= MIN_SATELLITES -> COARSE_SKY_WAIT_MS
                else -> COARSE_WAIT_MS
            }
            return nowMs - startMs >= wait
        }
        if (gpsAccuracy <= targetAccuracy) return true
        val stall = if (gpsAccuracy <= GOOD_ENOUGH_METERS) STALL_MS else WEAK_STALL_MS
        return nowMs - lastImprovementAtMs >= stall || nowMs - firstGpsFixAtMs >= refineWaitMs
    }
}
