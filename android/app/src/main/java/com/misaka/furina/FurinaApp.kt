package com.misaka.furina

import android.app.Application
import com.misaka.furina.data.AppContainer
import com.misaka.furina.notify.NotifyCenter

class FurinaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContainer.init(this)
        NotifyCenter.ensureChannels(this)
    }
}
