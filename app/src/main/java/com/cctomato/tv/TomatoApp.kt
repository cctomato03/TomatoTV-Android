package com.cctomato.tv

import android.app.Application
import com.cctomato.tv.app.AppContainer
import com.cctomato.tv.util.AppContextHolder

class TomatoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContextHolder.install(this)
        AppContainer.get().attach(this)
    }
}
