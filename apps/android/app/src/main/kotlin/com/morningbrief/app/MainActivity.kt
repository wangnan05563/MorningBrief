package com.morningbrief.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import com.morningbrief.core.designsystem.MorningBriefTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MorningBriefApplication
        setContent {
            MorningBriefTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    MorningBriefApp(app.container, app.player)
                }
            }
        }
    }
}
