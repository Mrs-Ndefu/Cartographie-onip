package com.onip.cartoonip.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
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

/**
 * Précision faible au-delà de cette valeur (mètres) : sur une petite parcelle, le point peut
 * tomber chez le voisin. L'agent est averti plus fermement, mais peut toujours enregistrer.
 */
const val GPS_MAX_PRECISION_METERS = 5.0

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
    /** Position par le réseau (Wi-Fi, antennes mobiles) seulement : les satellites n'ont encore rien donné. */
    val coarse: Boolean = false,
) {
    /** Texte affiché sous le bouton pendant la recherche. */
    val message: String
        get() = if (bestAccuracyMeters == null) {
            "Recherche des satellites… ${elapsedSeconds} s — $satellitesVisible satellite(s) capté(s)" +
                (if (satellitesUsed > 0) ", $satellitesUsed utilisé(s)" else "") +
                ". Sans internet, le premier relevé peut prendre 1 à 3 minutes : restez à l'extérieur, à découvert."
        } else if (coarse) {
            "Position approximative par le réseau, Wi-Fi ou mobile (±${displayMeters(bestAccuracyMeters.toDouble())} m). Recherche des satellites… ${elapsedSeconds} s — " +
                "$satellitesVisible capté(s). Le GPS ne passe pas à l'intérieur : sortez, à ciel ouvert. Vous pouvez remplir la fiche pendant la recherche."
        } else {
            "Position trouvée, affinage… précision ${displayMeters(bestAccuracyMeters.toDouble())} m, objectif ${GPS_TARGET_PRECISION_METERS.toInt()} m ($satellitesUsed satellite(s))." +
                (if (bestAccuracyMeters > GPS_MAX_PRECISION_METERS) " Restez immobile, à découvert, loin des murs et des arbres." else "")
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

    private val handler = Handler(Looper.getMainLooper())
    private var users = 0
    private var running = false
    private var manager: LocationManager? = null

    // Les relevés du préchauffage ne sont pas gardés (cf. LocationHelper.bestFix) : seule la
    // puce allumée compte.
    private val listener = LocationListener { }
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

    private fun start(context: Context) {
        if (running) return
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!granted || !lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return
        GpsAssist.refreshIfOnline(context)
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
    }
}

/**
 * GPS via l'API Android native (LocationManager) plutôt que Play Services Location — évite une
 * dépendance supplémentaire pour un besoin ponctuel (un relevé à la demande, pas un suivi continu).
 */
class LocationHelper(private val context: Context) {

    private companion object {
        const val COARSE_MAX_AGE_MS = 5_000L
    }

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
     * Écoute le GPS, et en complément les positions approximatives du réseau (Wi-Fi ou antennes
     * mobiles), qui ne servent que si les satellites ne donnent rien. Sans internet (pas d'aide
     * A-GPS), la puce doit trouver seule les satellites : le premier relevé peut prendre plusieurs
     * minutes, d'où une attente jusqu'à [firstFixWaitMs]. Ensuite on affine au plus [refineWaitMs]
     * ou jusqu'à [targetAccuracyMeters] (cf. GpsStopRule). [onProgress] est appelé chaque seconde.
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
        // « fused » (Android 12 et plus) : souvent bien plus précis que « network » en intérieur.
        val providers = listOfNotNull(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LocationManager.FUSED_PROVIDER else null,
        ).filter { manager.isProviderEnabled(it) }
        if (providers.isEmpty()) return null

        // Seuls les relevés reçus après l'appui comptent : une position du préchauffage, même de
        // quelques secondes, est celle d'où l'agent venait s'il marchait (parcelle voisine ou
        // éloignée). Le préchauffage sert à avoir une puce déjà « chaude » : elle donne alors un
        // nouveau relevé chaque seconde.
        val start = SystemClock.elapsedRealtime()
        var gps: Location? = null
        var coarse: Location? = null
        var firstGpsFixAt = 0L
        var lastImprovementAt = start
        var visible = 0
        var used = 0
        val listener = LocationListener { location ->
            val now = SystemClock.elapsedRealtime()
            if (location.provider == LocationManager.GPS_PROVIDER) {
                val current = gps
                if (current == null) firstGpsFixAt = now
                // « Amélioration » = au moins 0,5 m gagné (cf. GpsStopRule).
                if (current == null || current.accuracy - location.accuracy >= 0.5f) lastImprovementAt = now
                if (current == null || location.accuracy < current.accuracy) gps = location
            } else {
                // Position reprise du cache, d'avant l'appui : l'agent a pu marcher depuis.
                val fresh = location.elapsedRealtimeNanos / 1_000_000 >= start - COARSE_MAX_AGE_MS
                if (fresh && location.accuracy < (coarse?.accuracy ?: Float.MAX_VALUE)) coarse = location
            }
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
                if (GpsStopRule.done(
                        nowMs = now, startMs = start, firstGpsFixAtMs = firstGpsFixAt,
                        lastImprovementAtMs = lastImprovementAt, gpsAccuracy = gps?.accuracy,
                        hasCoarse = coarse != null, satellitesVisible = visible,
                        targetAccuracy = targetAccuracyMeters, firstFixWaitMs = firstFixWaitMs,
                        refineWaitMs = refineWaitMs,
                    )
                ) break
                val elapsed = ((now - start) / 1000).toInt()
                if (elapsed != lastReport) {
                    lastReport = elapsed
                    onProgress(GpsProgress(elapsed, visible, used, (gps ?: coarse)?.accuracy, coarse = gps == null))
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
        return (gps ?: coarse)?.let { loc -> GpsResult(loc.latitude, loc.longitude, loc.accuracy, if (loc.hasAltitude()) loc.altitude else null) }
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
