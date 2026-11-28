package com.morningbrief.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T06561：我的页快捷入口必须落到频道更新对应的视图/分类；
 * 收藏入口即使偏爱为空，也不能被“首次进入回退全部”的默认逻辑覆盖。
 */
@RunWith(AndroidJUnit4::class)
class ProfileRoutingTest {
    @Test
    fun profileRoutesSelectExpectedUpdateViewAndCategory() {
        val state = UpdatesScreenState()

        state.showHistory()
        assertEquals(UpdateView.History, state.viewState.value)
        assertEquals("all", state.categoryKeyState.value)
        assertTrue(state.didAdjustDefaultCategoryState.value)
        assertTrue(state.scrollToTopRequest.value)

        state.showPreferredFeed()
        assertEquals(UpdateView.Feed, state.viewState.value)
        assertEquals("preferred", state.categoryKeyState.value)
        assertTrue(state.didAdjustDefaultCategoryState.value)
        assertTrue(state.scrollToTopRequest.value)

        state.showAllFeed()
        assertEquals(UpdateView.Feed, state.viewState.value)
        assertEquals("all", state.categoryKeyState.value)
        assertTrue(state.didAdjustDefaultCategoryState.value)
        assertTrue(state.scrollToTopRequest.value)
    }
}
