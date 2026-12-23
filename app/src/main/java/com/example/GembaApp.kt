package com.example

import android.app.Application
import com.example.core.network.NetworkMonitor
import com.example.data.local.GembaDatabase
import com.example.data.local.SessionPreferences
import com.example.data.repository.GembaRepository

class GembaApp : Application() {
    lateinit var database: GembaDatabase
        private set
    lateinit var repository: GembaRepository
        private set
    lateinit var sessionPreferences: SessionPreferences
        private set
    lateinit var networkMonitor: NetworkMonitor
        private set

    override fun onCreate() {
        super.onCreate()
        database = GembaDatabase.getInstance(this)
        repository = GembaRepository(this, database.dao())
        sessionPreferences = SessionPreferences(this)
        networkMonitor = NetworkMonitor(this)
    }
}
