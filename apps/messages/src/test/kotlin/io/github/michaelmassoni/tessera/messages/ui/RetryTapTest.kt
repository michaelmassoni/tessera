package io.github.michaelmassoni.tessera.messages.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.createBitmap
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.messages.engine.Attachment
import io.github.michaelmassoni.tessera.messages.engine.Message
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Touching the picture in a message, which has its own action inside the bubble's. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class RetryTapTest {
    @get:Rule
    val compose = createComposeRule()

    private val done = mutableListOf<String>()
    private val actions =
        object : MessagesActions by NoActions {
            override fun retry(messageId: String) {
                done += "retry $messageId"
            }

            override fun openAttachment(attachment: Attachment) {
                done += "open"
            }
        }

    private fun show(failed: Boolean) {
        val file = File(RuntimeEnvironment.getApplication().cacheDir, "picture.png")
        file.outputStream().use { createBitmap(300, 200).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val picture = Attachment(Uri.fromFile(file).toString(), "image/png")
        val message = Message("m7", "Look", 1_000, outgoing = true, failed = failed, attachments = listOf(picture))
        val thread = OpenThread(1, listOf("5550101"), listOf(message), loaded = true)
        compose.setContent {
            TesseraTheme(dynamicColor = false) {
                ConversationScreen(thread, MessagesState(loaded = true), actions, showBack = true, onForward = {}, onDetails = {})
            }
        }
        // The picture loads off the main thread.
        compose.waitUntil(5_000) {
            compose
                .onNodeWithContentDescription("Picture")
                .fetchSemanticsNode()
                .size.height > 100
        }
    }

    private fun tapPicture() = compose.onNodeWithContentDescription("Picture").performTouchInput { down(center).also { up() } }

    @Test fun `tapping a failed message's picture sends it again`() {
        show(failed = true)
        tapPicture()
        compose.runOnIdle { assertEquals(listOf("retry m7"), done) }
    }

    @Test fun `tapping a sent picture opens it`() {
        show(failed = false)
        tapPicture()
        compose.runOnIdle { assertEquals(listOf("open"), done) }
    }

    @Test fun `long-pressing a failed picture selects the message`() {
        show(failed = true)
        compose.onNodeWithContentDescription("Picture").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(emptyList<String>(), done) }
        compose.onNodeWithContentDescription("Clear selection").assertExists()
    }
}
