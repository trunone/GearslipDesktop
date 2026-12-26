package com.github.trunone.gearslipdesktop.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentAppsTest {

    private val apps = mapOf(
        "com.example.map" to "com.example.map/.Main",
        "com.example.music" to "com.example.music/.Main",
        "com.example.chat" to "com.example.chat/.Main",
    )

    @Test
    fun localHistoryComesFirstThenSystemRecentsWithoutDuplicates() {
        val merged = RecentApps.merge(
            local = listOf("com.example.chat/.Main", "com.example.music/.Main"),
            recentPackages = listOf("com.example.map", "com.example.music", "com.example.chat"),
            knownComponents = apps.values.toSet(),
            componentForPackage = apps,
        )
        assertEquals(
            listOf("com.example.chat/.Main", "com.example.music/.Main", "com.example.map/.Main"),
            merged,
        )
    }

    @Test
    fun unknownOrUninstalledEntriesAreSkipped() {
        val merged = RecentApps.merge(
            local = listOf("com.example.gone/.Main", "com.example.music/.Old", "com.example.chat/.Main"),
            recentPackages = listOf("com.android.systemui", "com.example.map", "com.example.gone"),
            knownComponents = apps.values.toSet(),
            componentForPackage = apps,
        )
        assertEquals(listOf("com.example.chat/.Main", "com.example.map/.Main"), merged)
    }

    @Test
    fun limitTrimsToTheNewestEntries() {
        val merged = RecentApps.merge(
            local = emptyList(),
            recentPackages = listOf("com.example.chat", "com.example.map", "com.example.music"),
            knownComponents = apps.values.toSet(),
            componentForPackage = apps,
            limit = 2,
        )
        assertEquals(listOf("com.example.chat/.Main", "com.example.map/.Main"), merged)
    }

    @Test
    fun emptySourcesGiveNoRecents() {
        val merged = RecentApps.merge(
            local = emptyList(),
            recentPackages = emptyList(),
            knownComponents = apps.values.toSet(),
            componentForPackage = apps,
        )
        assertEquals(emptyList<String>(), merged)
    }
}
