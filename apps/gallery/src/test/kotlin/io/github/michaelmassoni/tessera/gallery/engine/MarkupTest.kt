package io.github.michaelmassoni.tessera.gallery.engine

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkupTest {
    private val red = Ink.Red
    private val m = InkSize.Medium

    private fun stroke(vararg p: Pair<Float, Float>) = Mark.Stroke(p.map { Pt(it.first, it.second) }, red, m)

    private fun box(
        l: Float,
        t: Float,
        r: Float,
        b: Float,
    ) = Mark.Box(NormRect(l, t, r, b), red, m)

    private fun assertPt(
        expected: Pt,
        actual: Pt,
    ) {
        assertEquals(expected.x, actual.x, 1e-5f)
        assertEquals(expected.y, actual.y, 1e-5f)
    }

    private fun assertRect(
        expected: NormRect,
        actual: NormRect,
    ) {
        assertPt(Pt(expected.left, expected.top), Pt(actual.left, actual.top))
        assertPt(Pt(expected.right, expected.bottom), Pt(actual.right, actual.bottom))
    }

    @Test
    fun simplifyDropsPointsTooCloseButKeepsBothEnds() {
        val points = listOf(Pt(0f, 0f), Pt(0.0005f, 0f), Pt(0.001f, 0f), Pt(0.1f, 0f), Pt(0.1001f, 0f))
        assertEquals(listOf(Pt(0f, 0f), Pt(0.1f, 0f), Pt(0.1001f, 0f)), Markup.simplify(points, 1f))
        assertEquals(listOf(Pt(0.5f, 0.5f)), Markup.simplify(listOf(Pt(0.5f, 0.5f)), 1f))
    }

    @Test
    fun aBoxIsPickedByItsOutlineAndARedactionAnywhereInside() {
        val marks = listOf(box(0.2f, 0.2f, 0.8f, 0.8f), Mark.Redact(NormRect(0.4f, 0.4f, 0.6f, 0.6f)))
        assertEquals(0, Markup.hit(marks, Pt(0.21f, 0.5f), 1f))
        // Inside the box, but on the redaction drawn over it.
        assertEquals(1, Markup.hit(marks, Pt(0.5f, 0.5f), 1f))
        // Inside the box, away from its edges and the redaction: nothing.
        assertNull(Markup.hit(marks, Pt(0.3f, 0.5f), 1f))
    }

    @Test
    fun theTopmostMarkWinsAndStrokesAreNeverSelected() {
        val marks = listOf(Mark.Arrow(Pt(0f, 0.5f), Pt(1f, 0.5f), red, m), stroke(0f to 0.5f, 1f to 0.5f))
        assertEquals(0, Markup.hit(marks, Pt(0.5f, 0.5f), 1f))
        assertNull(Markup.hit(listOf(stroke(0f to 0.5f, 1f to 0.5f)), Pt(0.5f, 0.5f), 1f))
    }

    @Test
    fun textIsPickedWithinItsEstimatedBounds() {
        val text = Mark.Text(Pt(0.1f, 0.1f), "Hello", red, m)
        // Five characters at 0.06 tall: about 0.18 wide.
        assertEquals(0, Markup.hit(listOf(text), Pt(0.25f, 0.13f), 1f))
        assertNull(Markup.hit(listOf(text), Pt(0.4f, 0.13f), 1f))
    }

    @Test
    fun theEraserRemovesOnlyStrokesItCrosses() {
        val crossed = stroke(0.5f to 0f, 0.5f to 1f)
        val far = stroke(0.9f to 0f, 0.9f to 1f)
        val dot = stroke(0.2f to 0.5f)
        val shape = box(0.4f, 0.4f, 0.6f, 0.6f)
        val left = Markup.erase(listOf(crossed, far, dot, shape), Pt(0.1f, 0.5f), Pt(0.6f, 0.5f), 1f)
        assertEquals(listOf(far, shape), left)
    }

    @Test
    fun distancesAreMeasuredInTheShorterSide() {
        // On a frame twice as wide as it's tall, 0.1 across is 0.2 shorter sides.
        assertEquals(0.2f, Markup.distance(Pt(0f, 0f), Pt(0.1f, 0f), 2f), 1e-5f)
        assertEquals(0.1f, Markup.distance(Pt(0f, 0f), Pt(0f, 0.1f), 2f), 1e-5f)
        // On a tall frame, the same holds for y.
        assertEquals(0.2f, Markup.distance(Pt(0f, 0f), Pt(0f, 0.1f), 0.5f), 1e-5f)
    }

    @Test
    fun draggingABoxCornerKeepsTheOppositeOne() {
        val b = box(0.2f, 0.2f, 0.6f, 0.6f)
        assertEquals(3, Markup.handleAt(b, Pt(0.21f, 0.59f), 1f))
        // Bottom-left dragged past the right edge: the box flips rather than turning inside out.
        val dragged = Markup.dragHandle(b, 3, Pt(0.8f, 0.9f)) as Mark.Box
        assertEquals(NormRect(0.6f, 0.2f, 0.8f, 0.9f), dragged.rect)
        val arrow = Mark.Arrow(Pt(0f, 0f), Pt(1f, 1f), red, m)
        assertEquals(Pt(0.5f, 0f), (Markup.dragHandle(arrow, 1, Pt(0.5f, 0f)) as Mark.Arrow).to)
        assertTrue(Markup.handles(stroke(0f to 0f, 1f to 1f)).isEmpty())
    }

    @Test
    fun movingShiftsEveryPoint() {
        val moved = Markup.move(Mark.Arrow(Pt(0.1f, 0.1f), Pt(0.2f, 0.3f), red, m), 0.1f, -0.1f) as Mark.Arrow
        assertPt(Pt(0.2f, 0f), moved.from)
        assertPt(Pt(0.3f, 0.2f), moved.to)
    }

    @Test
    fun aQuarterTurnMovesTheTopLeftToTheTopRight() {
        val turned = Markup.turn(listOf(Mark.Text(Pt(0f, 0f), "a", red, m)))[0] as Mark.Text
        assertEquals(Pt(1f, 0f), turned.at)
        // Flipped, Rotate turns the other way: the top left goes to the bottom left.
        val flipped = Markup.turn(listOf(Mark.Text(Pt(0f, 0f), "a", red, m)), flipped = true)[0] as Mark.Text
        assertEquals(Pt(0f, 1f), flipped.at)
        val b = box(0.1f, 0.2f, 0.3f, 0.6f)
        // A box stays a box, with its sides swapped.
        assertRect(NormRect(0.4f, 0.1f, 0.8f, 0.3f), (Markup.turn(listOf(b))[0] as Mark.Box).rect)
        var marks: List<Mark> = listOf(b)
        repeat(4) { marks = Markup.turn(marks) }
        assertRect(b.rect, (marks[0] as Mark.Box).rect)
    }

    @Test
    fun turnsMatchTheGeometryOfTheFrame() {
        // A mark on the source photo's pixel stays on that pixel after Rotate, flipped or not.
        for (flipped in listOf(false, true)) {
            val before = EditState(flipped = flipped)
            val after = before.copy(quarterTurns = 1)
            val px = 30f to 10f
            val (w, h) = 100 to 50
            val a = EditGeometry.toFrame(w, h, before).map(px.first, px.second)
            val b = EditGeometry.toFrame(w, h, after).map(px.first, px.second)
            val (fw1, fh1) = EditGeometry.frame(w, h, 0)
            val (fw2, fh2) = EditGeometry.frame(w, h, 1)
            val mark = Mark.Text(Pt(a.first / fw1, a.second / fh1), "a", red, m)
            val turned = Markup.turn(listOf(mark), flipped)[0] as Mark.Text
            assertPt(Pt(b.first / fw2, b.second / fh2), turned.at)
        }
    }

    @Test
    fun flippingTwiceChangesNothing() {
        val marks = listOf(Mark.Arrow(Pt(0.1f, 0.2f), Pt(0.7f, 0.9f), red, m), box(0.1f, 0.1f, 0.3f, 0.4f))
        val twice = Markup.flip(Markup.flip(marks))
        assertPt(Pt(0.1f, 0.2f), (twice[0] as Mark.Arrow).from)
        assertRect(NormRect(0.1f, 0.1f, 0.3f, 0.4f), (twice[1] as Mark.Box).rect)
        assertRect(NormRect(0.7f, 0.1f, 0.9f, 0.4f), (Markup.flip(marks)[1] as Mark.Box).rect)
    }

    @Test
    fun restylingLeavesRedactionsAlone() {
        val r = Mark.Redact(NormRect(0f, 0f, 1f, 1f))
        assertEquals(r, Markup.restyle(r, Ink.Blue, InkSize.Large))
        assertNull(Markup.style(r))
        val restyled = Markup.restyle(box(0f, 0f, 1f, 1f), ink = Ink.Blue)
        assertEquals(Ink.Blue to m, Markup.style(restyled))
    }

    @Test
    fun marksMakeAnEditAndSurviveSaving() {
        val state = EditState(quarterTurns = 1, marks = listOf(stroke(0f to 0f, 1f to 1f), Mark.Redact(NormRect.Full, pixelate = true)))
        assertFalse(state.isIdentity)
        val history = EditHistory().push(state)
        val json = Json.encodeToString(history)
        assertEquals(history, Json.decodeFromString<EditHistory>(json))
    }

    @Test
    fun aMarkDrawnZoomedInIsThinnerAndSmaller() {
        // Drawn at 4×: a quarter of the size on the photo.
        val text = Mark.Text(Pt(0.1f, 0.1f), "Hello", red, m, scale = 0.25f)
        val full = Markup.textBounds(text.copy(scale = 1f), 1f)
        val small = Markup.textBounds(text, 1f)
        assertEquals(full.width / 4, small.width, 1e-5f)
        assertEquals(full.height / 4, small.height, 1e-5f)
        // Restyling keeps the zoom it was drawn at.
        assertEquals(0.25f, (Markup.restyle(text, size = InkSize.Large) as Mark.Text).scale)
    }

    @Test
    fun zoomedInTapsMustBeCloser() {
        val marks = listOf(Mark.Arrow(Pt(0f, 0.5f), Pt(1f, 0.5f), red, m))
        // 0.03 away: within the usual reach, outside it at 4×.
        assertEquals(0, Markup.hit(marks, Pt(0.5f, 0.53f), 1f))
        assertNull(Markup.hit(marks, Pt(0.5f, 0.53f), 1f, Markup.TOUCH / 4))
        val dot = stroke(0.5f to 0.53f)
        assertEquals(listOf(dot), Markup.erase(listOf(dot), Pt(0f, 0.5f), Pt(1f, 0.5f), 1f, Markup.TOUCH / 4))
    }

    @Test
    fun marksSavedBeforeZoomStillOpen() {
        // A 1.1 history has no scale: it reads as drawn unzoomed.
        val box1 = """{"type":"box","rect":{"left":0.1,"top":0.1,"right":0.5,"bottom":0.5},"ink":"Red","size":"Medium"}"""
        val old = """{"states":[{},{"marks":[$box1]}],"index":1}"""
        val box = Json.decodeFromString<EditHistory>(old).current.marks[0] as Mark.Box
        assertEquals(1f, box.scale)
    }
}
