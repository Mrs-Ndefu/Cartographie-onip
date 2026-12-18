package com.onip.cartoonip

import android.app.Application
import com.onip.cartoonip.data.AppContainer
import com.onip.cartoonip.data.GpsAssist

class CartoOnipApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContainer.init(this)
        // Données d'aide aux satellites téléchargées tant qu'il y a internet (cf. GpsAssist).
        GpsAssist.refreshIfOnline(this)
    }
}
