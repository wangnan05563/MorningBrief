package com.morningbrief.app

import android.app.Application
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.player.MediaPlaybackController
import com.morningbrief.core.player.PlayerController
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

@HiltAndroidApp
class MorningBriefApplication : Application() {
    val container: AppDataContainer by lazy { AppDataContainer(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val player: PlayerController by lazy { MediaPlaybackController(this, appScope) }

    override fun onTerminate() {
        player.release()
        appScope.cancel()
        super.onTerminate()
    }
}
