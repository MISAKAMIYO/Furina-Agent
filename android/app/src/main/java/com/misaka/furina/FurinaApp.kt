package com.misaka.furina

import android.app.Application
import com.misaka.furina.data.AppContainer

class FurinaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContainer.init(this)
    }
}
