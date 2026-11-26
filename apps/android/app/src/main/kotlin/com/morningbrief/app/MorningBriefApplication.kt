package com.morningbrief.app

import android.app.Application
import com.morningbrief.core.data.AppDataContainer
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class MorningBriefApplication : Application() {
    val container: AppDataContainer by lazy { AppDataContainer(this) }
}
