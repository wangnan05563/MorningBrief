package com.morningbrief.feature.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeModuleOrderTest {
    @Test
    fun `saved order is kept and missing modules are appended in default order`() {
        assertEquals(
            listOf(
                HomeModuleIds.Briefs,
                HomeModuleIds.Continue,
                HomeModuleIds.MorningListen,
                HomeModuleIds.Featured,
            ),
            HomeModuleIds.normalized(listOf(HomeModuleIds.Briefs, HomeModuleIds.Continue)),
        )
    }

    @Test
    fun `unknown ids and duplicates are removed without losing modules`() {
        assertEquals(
            listOf(
                HomeModuleIds.Featured,
                HomeModuleIds.Continue,
                HomeModuleIds.Briefs,
                HomeModuleIds.MorningListen,
            ),
            HomeModuleIds.normalized(
                listOf("unknown", HomeModuleIds.Featured, HomeModuleIds.Featured),
            ),
        )
    }
}
