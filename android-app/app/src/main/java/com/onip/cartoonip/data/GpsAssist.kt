package com.onip.cartoonip.data

import android.content.Context
import android.location.LocationManager
import android.net.ConnectivityManager

/**
 * Données d'aide aux satellites (orbites prévues, heure) téléchargées par le téléphone quand il a
 * internet. Sans elles, la puce GPS doit tout recevoir des satellites eux-mêmes, d'où les 1 à 3
 * minutes du premier relevé hors connexion. Ces données restent valables plusieurs jours : on
 * demande leur mise à jour au démarrage de l'app et à l'ouverture d'une fiche, s'il y a internet,
 * au plus une fois toutes les [REFRESH_MS]. Sans effet sur les téléphones qui ne gèrent pas ces
 * commandes (elles sont alors simplement ignorées).
 */
object GpsAssist {
    private const val REFRESH_MS = 6 * 3_600_000L
    private const val PREFS = "carto_onip_gps"
    private const val KEY_LAST = "assist_last_ms"

    fun refreshIfOnline(context: Context) {
        val app = context.applicationContext
        if (!isOnline(app)) return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST, 0L) < REFRESH_MS) return
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            lm.sendExtraCommand(LocationManager.GPS_PROVIDER, "force_time_injection", null)
            // Nom de la commande avant Android 11, puis depuis Android 11.
            lm.sendExtraCommand(LocationManager.GPS_PROVIDER, "force_xtra_injection", null)
            lm.sendExtraCommand(LocationManager.GPS_PROVIDER, "force_psds_injection", null)
            prefs.edit().putLong(KEY_LAST, now).apply()
        } catch (e: Exception) {
            // Commande refusée par le téléphone : le GPS fonctionne quand même, plus lentement.
        }
    }

    @Suppress("DEPRECATION")
    private fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return cm.activeNetworkInfo?.isConnected == true
    }
}
