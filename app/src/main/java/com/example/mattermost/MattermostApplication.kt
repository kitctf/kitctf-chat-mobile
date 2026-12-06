package com.example.mattermost

import android.app.Application

class MattermostApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Push.start(this)
        Notifier.createChannel(this)
    }
}
