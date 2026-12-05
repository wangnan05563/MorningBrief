package com.morningbrief.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.player.PlayerController
import kotlinx.coroutines.launch

@Composable
fun MorningBriefApp(container: AppDataContainer, player: PlayerController) {
    val settings by container.settingsRepository.settings.collectAsState(initial = null)
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        container.settingsRepository.ensureDeviceId()
    }

    when (val state = settings) {
        null -> LoadingScreen()
        else -> if (!state.introSeen) {
            OnboardingScreen(
                privacyAccepted = state.privacyAccepted,
                onPrivacyAccepted = {
                    scope.launch { container.settingsRepository.setPrivacyAccepted(true) }
                },
                onGuestContinue = {
                    scope.launch {
                        container.settingsRepository.setPrivacyAccepted(false)
                        container.settingsRepository.setBindingOnboarded(true)
                        container.settingsRepository.setIntroSeen(true)
                    }
                },
                onBindingOnboarded = {
                    scope.launch { container.settingsRepository.setBindingOnboarded(true) }
                },
                onFinish = { channels ->
                    scope.launch {
                        container.settingsRepository.setPreferredChannels(channels)
                        container.settingsRepository.setBindingOnboarded(true)
                        container.settingsRepository.setIntroSeen(true)
                    }
                },
                // T07176：首启漏斗可能因双击/重组重复回调，10 秒内同事件同属性只记一次。
                onEvent = { event, props -> container.analytics.track(event, props, dedupeWindowMs = 10_000L) },
            )
        } else {
            MainScaffold(
                container = container,
                player = player,
                guestMode = !state.privacyConsent,
                onAcceptPrivacy = {
                    scope.launch {
                        container.settingsRepository.setPrivacyAccepted(true)
                        runCatching { container.contentRepository.refreshFromRemote() }
                    }
                },
            )
        }
    }
}

@Composable
private fun LoadingScreen() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
        ) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            Text(text = "正在准备你的晨间简报…", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
