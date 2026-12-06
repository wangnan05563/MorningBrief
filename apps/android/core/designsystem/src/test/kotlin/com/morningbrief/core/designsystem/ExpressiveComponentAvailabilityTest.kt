package com.morningbrief.core.designsystem

import org.junit.Assert.assertTrue
import org.junit.Test

/** T07200：锁定 Material3 Expressive 组件在依赖树中真实可解析，防止 BOM 回退后静默失效。 */
class ExpressiveComponentAvailabilityTest {
    @Test
    fun expressiveComponentsAreOnClasspath() {
        val components = listOf(
            "androidx.compose.material3.LoadingIndicatorKt",
            "androidx.compose.material3.SplitButtonKt",
            "androidx.compose.material3.MaterialShapes",
            "androidx.compose.material3.FloatingToolbarKt",
            "androidx.compose.material3.ButtonGroupKt",
        )

        components.forEach { name ->
            val found = runCatching {
                Class.forName(name, false, javaClass.classLoader)
            }.isSuccess
            assertTrue("缺少 Material3 Expressive 组件：$name", found)
        }
    }
}
