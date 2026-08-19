package com.bunty.clipsync.notificationsync

import org.junit.Assert.*
import org.junit.Test

class NotificationSyncModelsTest {

    @Test
    fun actionToken_deterministic() {
        val t1 = generateActionToken("key1", 0, "Reply", 1)
        val t2 = generateActionToken("key1", 0, "Reply", 1)
        assertEquals(t1, t2)
    }

    @Test
    fun actionToken_differs_on_index() {
        val t1 = generateActionToken("key1", 0, "Reply", 1)
        val t2 = generateActionToken("key1", 1, "Reply", 1)
        assertNotEquals(t1, t2)
    }

    @Test
    fun actionToken_differs_on_title() {
        val t1 = generateActionToken("key1", 0, "Reply", 1)
        val t2 = generateActionToken("key1", 0, "Archive", 1)
        assertNotEquals(t1, t2)
    }

    @Test
    fun actionToken_differs_on_key() {
        val t1 = generateActionToken("key1", 0, "Reply", 1)
        val t2 = generateActionToken("key2", 0, "Reply", 1)
        assertNotEquals(t1, t2)
    }

    @Test
    fun actionToken_is_sha256_hex() {
        val token = generateActionToken("key1", 0, "Reply", 1)
        assertEquals(64, token.length)
        assertTrue(token.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun contentHash_stable_for_same_content() {
        val n = buildTestNotification(title = "Hello", text = "World")
        assertEquals(n.contentHash(), n.contentHash())
    }

    @Test
    fun contentHash_changes_on_title_change() {
        val n1 = buildTestNotification(title = "Hello", text = "World")
        val n2 = buildTestNotification(title = "Changed", text = "World")
        assertNotEquals(n1.contentHash(), n2.contentHash())
    }

    @Test
    fun contentHash_changes_on_text_change() {
        val n1 = buildTestNotification(title = "Hello", text = "World")
        val n2 = buildTestNotification(title = "Hello", text = "Changed")
        assertNotEquals(n1.contentHash(), n2.contentHash())
    }

    @Test
    fun contentHash_ignores_postTime() {
        val n1 = buildTestNotification(title = "Hello", text = "World")
        val n2 = n1.copy(postTime = 9999L)
        assertEquals(n1.contentHash(), n2.contentHash())
    }

    private fun buildTestNotification(
        title: String? = null,
        text: String? = null,
    ) = SyncedNotification(
        notificationKey = "0|com.test|123|null|10",
        packageName = "com.test",
        appName = "Test App",
        postTime = 1000L,
        updateTime = 2000L,
        title = title,
        text = text,
        bigText = null,
        subText = null,
        category = null,
        groupKey = null,
        isGroupSummary = false,
        isClearable = true,
        isOngoing = false,
        visibility = 0,
        actions = emptyList()
    )
}
