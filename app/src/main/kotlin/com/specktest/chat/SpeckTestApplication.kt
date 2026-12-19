package com.specktest.chat

import android.app.Application
import com.specktest.chat.di.AppContainer

class SpeckTestApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.initialize()
    }
}
