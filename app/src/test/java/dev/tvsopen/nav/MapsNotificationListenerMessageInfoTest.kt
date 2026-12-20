package dev.tvsopen.nav

import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MapsNotificationListenerMessageInfoTest {

    @Test
    fun `extracts sender, count and newest body from MessagingStyle notification`() {
        val ctx = RuntimeEnvironment.getApplication()
        val me = Person.Builder().setName("Me").build()
        val alice = Person.Builder().setName("Alice").build()
        val style = NotificationCompat.MessagingStyle(me)
            .setConversationTitle("Ride Group")
            .addMessage("On my way", 1_000L, alice)
            .addMessage("At the junction", 2_000L, alice)
        val notification = NotificationCompat.Builder(ctx, "msg")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Fallback Title")
            .setContentText("Fallback Text")
            .setStyle(style)
            .build()

        val extracted = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        assertNotNull(extracted)
        val info = MapsNotificationListener.resolveMessageInfo(extracted, "Fallback Title", "Fallback Text")
        assertEquals("Ride Group", info.title)
        assertEquals(2, info.count)
        assertEquals("At the junction", info.body)
    }

    @Test
    fun `non-MessagingStyle fallback uses notification body rather than title`() {
        val info = MapsNotificationListener.resolveMessageInfo(null, "Alice", "Meet at 5 pm")
        assertEquals("Alice", info.title)
        assertEquals(1, info.count)
        assertEquals("Meet at 5 pm", info.body)
    }

    @Test
    fun `blank fallback body falls back to title`() {
        val info = MapsNotificationListener.resolveMessageInfo(null, "Alice", "")
        assertEquals("Alice", info.title)
        assertEquals(1, info.count)
        assertEquals("Alice", info.body)
    }
}
