package com.morningbrief.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.morningbrief.core.designsystem.MBContentState
import com.morningbrief.core.designsystem.MBStateView
import com.morningbrief.core.designsystem.MorningBriefTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T07200：Material3 Expressive LoadingIndicator 接入证据。
 *
 * 用真实 Activity 渲染统一加载态并直接绘制 decorView 截图，
 * 避开无限动画对 Compose 测试时钟 idling 的影响。
 */
@RunWith(AndroidJUnit4::class)
class ExpressiveLoadingCaptureTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val args get() = InstrumentationRegistry.getArguments()
    private val profile get() = args.getString("matrixProfile") ?: "390x844"
    private val theme get() = args.getString("matrixTheme") ?: "light"

    @Test
    fun captureLoadingState() {
        rule.runOnUiThread {
            rule.activity.setContent {
                MorningBriefTheme(darkTheme = theme == "dark", dynamicColor = false) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center,
                    ) {
                        MBStateView(
                            state = MBContentState.Loading,
                            modifier = Modifier.width(390.dp),
                        )
                    }
                }
            }
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        Thread.sleep(1_500)
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val dir = File(
                InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),
                "t07200/$profile",
            ).apply { mkdirs() }
            val out = File(dir, "loading-$theme.png")
            FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            println("T07200_CAPTURE=${out.absolutePath} ${bitmap.width}x${bitmap.height}")
        }
    }
}
