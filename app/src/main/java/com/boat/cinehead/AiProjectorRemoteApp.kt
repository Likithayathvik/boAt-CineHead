package com.boat.cinehead

import android.app.Application
import com.boat.cinehead.net.AppSettingsStore
import com.boat.cinehead.net.ClientIdentity
import com.boat.cinehead.net.LastConnectedStore
import com.boat.cinehead.net.ProjectorConnectionManager
import com.boat.cinehead.net.auth.AccountStore
import com.boat.cinehead.net.ble.BleProjectorScanner

class AiProjectorRemoteApp : Application() {
    lateinit var connectionManager: ProjectorConnectionManager
        private set
    lateinit var appSettingsStore: AppSettingsStore
        private set
    lateinit var lastConnectedStore: LastConnectedStore
        private set
    /** The boAt account login (full edition: BuildConfig.LOGIN_REQUIRED). */
    lateinit var accountStore: AccountStore
        private set

    override fun onCreate() {
        super.onCreate()
        appSettingsStore = AppSettingsStore(this)
        lastConnectedStore = LastConnectedStore(this)
        accountStore = AccountStore(this)
        connectionManager = ProjectorConnectionManager(
            this, lastConnectedStore, ClientIdentity(this).clientId, BleProjectorScanner(this)
        )
        // 16 Dec 2026: CineAgent minVersion from Firebase (phone-side force update check).
        com.boat.cinehead.net.AgentVersionPolicy.refresh(this)
        // 2 Dec 2026: voice title correction list (TitleMatcher + voice_catalog.tsv) removed;
        // copy kept in backup\2026-12-02_title-correction-removed.
    }
}
