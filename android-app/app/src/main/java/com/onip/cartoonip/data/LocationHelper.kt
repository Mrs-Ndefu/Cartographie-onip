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
/**
 * Précision GPS visée (mètres) pour un foyer ou un site : au-delà, le point risque de tomber sur
 * une parcelle voisine. La recherche affine jusqu'à l'atteindre (ou jusqu'au délai d'affinage) ;
 * au-delà, l'agent doit confirmer l'enregistrement. Même valeur côté serveur
 * (HouseholdFilter.GPS_PRECISION_CIBLE), qui signale ces foyers au tableau de bord.
 */
const val GPS_TARGET_PRECISION_METERS = 3.0

/** Arrondi au mètre supérieur pour l'affichage : « ±3 m » n'est montré que si on est vraiment à 3 m ou mieux. */
fun displayMeters(precision: Double): Int = kotlin.math.ceil(precision).toInt()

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
            "Position trouvée, affinage… précision ${displayMeters(bestAccuracyMeters.toDouble())} m, objectif ${GPS_TARGET_PRECISION_METERS.toInt()} m ($satellitesUsed satellite(s))."
        }
}

/**
 * Préchauffage du GPS : la puce écoute les satellites dès qu'une fiche (foyer ou site) est
 * ouverte, pendant que l'agent remplit les champs. Sans internet (pas d'A-GPS), c'est ce temps de
 * recherche qui coûte 1 à 3 minutes : quand l'agent appuie sur « Relever la position », le GPS
 * est souvent déjà prêt. Partagé par toutes les fiches (compteur d'utilisateurs) :
 * - il reste allumé [RELEASE_GRACE_MS] après la fermeture de la dernière fiche, pour que la fiche
 *   suivante (foyer voisin) reparte d'un GPS chaud ;
 * - il s'éteint de lui-même après [MAX_WARM_MS], pour ne pas vider la batterie si une fiche reste
 *   ouverte sans relevé.
 * Sans autorisation de localisation ou avec le GPS coupé, il ne fait rien (nouvel essai au
 * prochain [acquire], par exemple juste après que l'agent a accordé l'autorisation).
 */
object GpsWarmup {
    private const val RELEASE_GRACE_MS = 2 * 60_000L
    private const val MAX_WARM_MS = 10 * 60_000L
    private const val FRESH_MS = 10_000L

    private val handler = Handler(Looper.getMainLooper())
    private var users = 0
    private var running = false
    private var manager: LocationManager? = null

    @Volatile
    private var latest: Location? = null

    private val listener = LocationListener { location -> latest = location }
    private val stopNow = Runnable { stop() }

    /** Une fiche s'ouvre (ou l'agent vient d'accorder l'autorisation) : démarre l'écoute. */
    fun acquire(context: Context) = handler.post {
        users++
        handler.removeCallbacks(stopNow)
        start(context.applicationContext)
        handler.postDelayed(stopNow, MAX_WARM_MS)
    }

    /** Une fiche se ferme : arrêt différé, au cas où une autre s'ouvre juste après. */
    fun release() = handler.post {
        users = (users - 1).coerceAtLeast(0)
        if (users == 0) {
            handler.removeCallbacks(stopNow)
            handler.postDelayed(stopNow, RELEASE_GRACE_MS)
        }
    }

    /** Nouvel essai de démarrage pour une fiche déjà ouverte (autorisation tout juste accordée,
     * GPS tout juste activé, ou préchauffage arrêté au bout de [MAX_WARM_MS]). */
    fun retry(context: Context) = handler.post {
        if (users > 0 && !running) {
            start(context.applicationContext)
            handler.removeCallbacks(stopNow)
            handler.postDelayed(stopNow, MAX_WARM_MS)
        }
    }

    /** Relevé reçu pendant le préchauffage, s'il date de moins de [FRESH_MS]. */
    fun freshFix(): Location? = latest?.takeIf {
        SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos <= FRESH_MS * 1_000_000
    }

    private fun start(context: Context) {
        if (running) return
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!granted || !lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
            manager = lm
            running = true
        } catch (e: SecurityException) {
            // autorisation retirée entre-temps : pas de préchauffage
        }
    }

    private fun stop() {
        manager?.removeUpdates(listener)
        manager = null
        running = false
        latest = null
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
        targetAccuracyMeters: Float = GPS_TARGET_PRECISION_METERS.toFloat(),
        firstFixWaitMs: Long = 180_000,
        // Atteindre 3 m demande souvent plus de temps une fois le premier relevé obtenu.
        refineWaitMs: Long = 60_000,
        onProgress: (GpsProgress) -> Unit = {},
    ): GpsResult? {
        if (!hasPermission()) return null
        stopRequested = false
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { manager.isProviderEnabled(it) }
        if (providers.isEmpty()) return null

        // GPS préchauffé (cf. GpsWarmup) : on part de son dernier relevé ; s'il est assez précis,
        // la position est rendue tout de suite, sinon on affine à partir de lui.
        var best: Location? = GpsWarmup.freshFix()
        var firstFixAt = if (best != null) SystemClock.elapsedRealtime() else 0L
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
