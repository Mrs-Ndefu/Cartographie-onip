package com.onip.cartoonip.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

/** [stale] = position reprise du cache du téléphone, et non relevée à l'instant. [altitude] est
 * null quand le relevé n'en contient pas (fréquent sur le provider réseau). */
data class GpsResult(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val altitude: Double? = null,
    val stale: Boolean = false,
)

/** Avancement d'une recherche GPS, pour l'afficher à l'agent pendant l'attente. */
data class GpsProgress(
    val elapsedSeconds: Int,
    val satellitesVisible: Int,
    val satellitesUsed: Int,
    val bestAccuracyMeters: Float?,
) {
    /** Texte affiché sous le bouton pendant la recherche. */
    val message: String
        get() = if (bestAccuracyMeters == null) {
            "Recherche des satellites… ${elapsedSeconds} s — $satellitesVisible satellite(s) capté(s)" +
                (if (satellitesUsed > 0) ", $satellitesUsed utilisé(s)" else "") +
                ". Sans internet, le premier relevé peut prendre 1 à 3 minutes : restez à l'extérieur, à découvert."
        } else {
            "Position trouvée, affinage… précision ${bestAccuracyMeters.toInt()} m ($satellitesUsed satellite(s))."
        }
}

/**
 * GPS via l'API Android native (LocationManager) plutôt que Play Services Location — évite une
 * dépendance supplémentaire pour un besoin ponctuel (un relevé à la demande, pas un suivi continu).
 */
class LocationHelper(private val context: Context) {

    @Volatile
    private var stopRequested = false

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** La puce GPS est-elle activée ? (En mode « économie de batterie », seul le réseau l'est —
     * inutile sans internet.) */
    fun isGpsEnabled(): Boolean {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
    }

    /** Arrête la recherche en cours : [bestFix] renvoie alors le meilleur relevé déjà reçu. */
    fun stop() {
        stopRequested = true
    }

    /**
     * Écoute le GPS (et le réseau en complément, utile seulement avec internet) et garde le relevé
     * le plus précis. Sans internet (pas d'aide A-GPS), la puce doit trouver seule les satellites :
     * le premier relevé peut prendre plusieurs minutes, d'où une attente jusqu'à [firstFixWaitMs].
     * Une fois un premier relevé reçu, on affine au plus [refineWaitMs] ou jusqu'à
     * [targetAccuracyMeters]. [onProgress] est appelé chaque seconde (temps écoulé, satellites).
     * Renvoie null si aucun relevé n'est arrivé (ou si l'agent a arrêté avant).
     */
    suspend fun bestFix(
        targetAccuracyMeters: Float = 20f,
        firstFixWaitMs: Long = 180_000,
        refineWaitMs: Long = 20_000,
        onProgress: (GpsProgress) -> Unit = {},
    ): GpsResult? {
        if (!hasPermission()) return null
        stopRequested = false
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { manager.isProviderEnabled(it) }
        if (providers.isEmpty()) return null

        var best: Location? = null
        var firstFixAt = 0L
        var visible = 0
        var used = 0
        val listener = LocationListener { location ->
            val current = best
            if (current == null || location.accuracy < current.accuracy) best = location
            if (firstFixAt == 0L) firstFixAt = SystemClock.elapsedRealtime()
        }
        val gnssCallback = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                var v = 0
                var u = 0
                for (i in 0 until status.satelliteCount) {
                    if (status.getCn0DbHz(i) > 0f) v++
                    if (status.usedInFix(i)) u++
                }
                visible = v
                used = u
            }
        }
        val start = SystemClock.elapsedRealtime()
        try {
            providers.forEach { manager.requestLocationUpdates(it, 0L, 0f, listener, Looper.getMainLooper()) }
            try {
                manager.registerGnssStatusCallback(gnssCallback, Handler(Looper.getMainLooper()))
            } catch (e: Exception) {
                // Compteur de satellites seulement indicatif : la recherche continue sans.
            }
            var lastReport = -1
            while (!stopRequested) {
                val now = SystemClock.elapsedRealtime()
                val current = best
                if (current != null && current.accuracy <= targetAccuracyMeters) break
                if (current == null && now - start >= firstFixWaitMs) break
                if (current != null && firstFixAt != 0L && now - firstFixAt >= refineWaitMs) break
                val elapsed = ((now - start) / 1000).toInt()
                if (elapsed != lastReport) {
                    lastReport = elapsed
                    onProgress(GpsProgress(elapsed, visible, used, current?.accuracy))
                }
                delay(250)
            }
        } catch (e: SecurityException) {
            return null
        } finally {
            manager.removeUpdates(listener)
            try {
                manager.unregisterGnssStatusCallback(gnssCallback)
            } catch (e: Exception) {
                // déjà désinscrit
            }
        }
        return best?.let { loc -> GpsResult(loc.latitude, loc.longitude, loc.accuracy, if (loc.hasAltitude()) loc.altitude else null) }
    }

    /**
     * Dernière position connue, seulement si elle date de moins de [maxAgeMs] — au-delà, l'agent a
     * pu se déplacer et la position ne correspond plus au foyer. Repli si [bestFix] n'aboutit pas.
     */
    fun recentLastKnown(maxAgeMs: Long = 2 * 60_000): GpsResult? {
        if (!hasPermission()) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val location = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .mapNotNull { provider ->
                try {
                    manager.getLastKnownLocation(provider)
                } catch (e: SecurityException) {
                    null
                }
            }
            .filter { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos <= maxAgeMs * 1_000_000 }
            .minByOrNull { it.accuracy }
        return location?.let { loc ->
            GpsResult(loc.latitude, loc.longitude, loc.accuracy, if (loc.hasAltitude()) loc.altitude else null, stale = true)
        }
    }
}
