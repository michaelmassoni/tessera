package io.github.michaelmassoni.tessera.core.design

import org.junit.Assert.assertEquals
import org.junit.Test

class PageMoveTest {
    @Test
    fun deeperSlidesForward() = assertEquals(PageMove.Forward, PageMove.of(0, 1))

    @Test
    fun shallowerSlidesBack() = assertEquals(PageMove.Back, PageMove.of(2, 0))

    @Test
    fun sameDepthFadesThrough() = assertEquals(PageMove.Across, PageMove.of(1, 1))
}
