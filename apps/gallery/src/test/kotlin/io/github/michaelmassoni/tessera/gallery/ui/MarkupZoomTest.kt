package io.github.michaelmassoni.tessera.gallery.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.core.graphics.createBitmap
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.gallery.engine.EditState
import io.github.michaelmassoni.tessera.gallery.engine.Mark
import io.github.michaelmassoni.tessera.gallery.engine.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pinch zoom in Markup, through real touches (docs/gallery.md, Markup, Zoom). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class MarkupZoomTest {
    @get:Rule
    val compose = createComposeRule()

    private var saved: EditState? = null

    private val actions =
        object : EditorActions {
            override fun preview(item: MediaItem): Bitmap = createBitmap(400, 800)

            override fun histogram(bitmap: Bitmap) = IntArray(256)

            override fun saveCopy(
                item: MediaItem,
                state: EditState,
                onDone: (Boolean) -> Unit,
            ) {
                saved = state
            }

            override fun overwrite(
                item: MediaItem,
                state: EditState,
                onDone: (Boolean) -> Unit,
            ) = Unit

            override fun canEditElsewhere(item: MediaItem) = false

            override fun editElsewhere(item: MediaItem) = Unit
        }

    private val item = MediaItem(1, "content://test/1", false, "image/png", "a.png", 0, 0, "")

    @Test
    fun zoomedInLinesAreThinnerAndPinchingDrawsNothing() {
        compose.setContent { TesseraTheme(dynamicColor = false) { Editor(item, actions, onClose = {}, startInMarkup = true) } }
        // The photo loads off the main thread.
        Thread.sleep(300)
        compose.waitForIdle()
        val root = compose.onRoot()
        // Fingers 100 px apart, moved to 300 apart: 3× (allowing for touch slop).
        root.performTouchInput {
            pinch(
                start0 = center - Offset(50f, 0f),
                end0 = center - Offset(150f, 0f),
                start1 = center + Offset(50f, 0f),
                end1 = center + Offset(150f, 0f),
            )
        }
        compose.waitForIdle()
        root.performTouchInput { swipe(center - Offset(100f, 0f), center + Offset(100f, 50f), durationMillis = 300) }
        compose.waitForIdle()
        compose.onNodeWithText("Save copy").performClick()
        compose.waitForIdle()
        val marks = saved?.marks.orEmpty()
        // Only the one-finger line: the pinch didn't draw.
        assertEquals(1, marks.size)
        val stroke = marks[0] as Mark.Stroke
        assertTrue("scale ${stroke.scale}", stroke.scale in 0.25f..0.5f)
        // At about 3×, a 200 px swipe covers about a third as much of the photo.
        val width = stroke.points.last().x - stroke.points.first().x
        assertTrue("width $width", width in 0.05f..0.3f)
    }
}
