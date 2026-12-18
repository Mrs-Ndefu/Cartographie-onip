package com.onip.cartoonip.data

/**
 * Quand arrêter une recherche GPS (cf. LocationHelper.bestFix). Fonction pure, sans Android.
 * - Pas encore de relevé : on attend jusqu'à firstFixWaitMs.
 * - Objectif atteint (3 m) : on s'arrête tout de suite.
 * - Précision acceptable (≤ [GOOD_ENOUGH_METERS], le maximum enregistrable) qui ne s'améliore
 *   plus depuis [STALL_MS] : on s'arrête, au lieu d'attendre toute la durée d'affinage pour un
 *   gain qui ne viendra pas ; sinon au plus refineWaitMs d'affinage.
 * - Précision insuffisante (> [GOOD_ENOUGH_METERS], non enregistrable) : on prolonge jusqu'à
 *   2 × refineWaitMs, le temps que la puce capte plus de satellites.
 */
object GpsStopRule {
    val GOOD_ENOUGH_METERS = GPS_MAX_PRECISION_METERS.toFloat()
    const val STALL_MS = 10_000L

    fun done(
        nowMs: Long,
        startMs: Long,
        firstFixAtMs: Long,
        lastImprovementAtMs: Long,
        bestAccuracy: Float?,
        targetAccuracy: Float,
        firstFixWaitMs: Long,
        refineWaitMs: Long,
    ): Boolean {
        if (bestAccuracy == null) return nowMs - startMs >= firstFixWaitMs
        if (bestAccuracy <= targetAccuracy) return true
        val refining = nowMs - firstFixAtMs
        return if (bestAccuracy <= GOOD_ENOUGH_METERS) {
            nowMs - lastImprovementAtMs >= STALL_MS || refining >= refineWaitMs
        } else {
            refining >= 2 * refineWaitMs
        }
    }
}
