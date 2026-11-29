package io.github.michaelmassoni.tessera.gallery.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MotionPhotoTest {
    private fun packet(body: String) = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF><rdf:Description $body</rdf:RDF></x:xmpmeta>"

    @Test fun `the XMP packet is found among the image bytes`() {
        val head =
            byteArrayOf(-1, -40, -1, -31) + "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + packet("/>").toByteArray() + ByteArray(10)
        assertEquals(packet("/>"), MotionPhoto.xmp(head))
        assertNull(MotionPhoto.xmp(ByteArray(100)))
    }

    @Test fun `a container directory gives the video's length from the end`() {
        val xmp =
            packet(
                """Camera:MotionPhoto="1"><Container:Directory><rdf:Seq>
                <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/></rdf:li>
                <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="2000000" Item:Padding="0"/></rdf:li>
                </rdf:Seq></Container:Directory></rdf:Description>""",
            )
        assertEquals(1_000_000L, MotionPhoto.videoStart(xmp, 3_000_000))
    }

    @Test fun `items after the video are skipped over`() {
        val xmp =
            packet(
                """><Container:Directory><rdf:Seq>
                <rdf:li><Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg"/></rdf:li>
                <rdf:li><Container:Item Item:Semantic="MotionPhoto" Item:Mime="video/mp4" Item:Length="500"/></rdf:li>
                <rdf:li><Container:Item Item:Semantic="GainMap" Item:Mime="image/jpeg" Item:Length="100"/></rdf:li>
                </rdf:Seq></Container:Directory></rdf:Description>""",
            )
        assertEquals(400L, MotionPhoto.videoStart(xmp, 1_000))
    }

    @Test fun `the older Pixel format gives an offset from the end`() {
        assertEquals(700L, MotionPhoto.videoStart(packet("""GCamera:MicroVideo="1" GCamera:MicroVideoOffset="300"/>"""), 1_000))
        assertEquals(
            700L,
            MotionPhoto.videoStart(
                packet(
                    """><GCamera:MicroVideo>1</GCamera:MicroVideo><GCamera:MicroVideoOffset>300</GCamera:MicroVideoOffset></rdf:Description>""",
                ),
                1_000,
            ),
        )
    }

    @Test fun `ordinary photos and nonsense offsets aren't motion photos`() {
        assertNull(MotionPhoto.videoStart(packet("""tiff:Make="Google"/>"""), 1_000))
        assertNull(MotionPhoto.videoStart(packet("""GCamera:MicroVideo="1" GCamera:MicroVideoOffset="5000"/>"""), 1_000))
        assertNull(MotionPhoto.videoStart(packet("""GCamera:MicroVideo="0" GCamera:MicroVideoOffset="300"/>"""), 1_000))
    }

    @Test fun `a Samsung marker puts the video right after it`() {
        val bytes = ByteArray(50) + MotionPhoto.SAMSUNG_MARKER + ByteArray(20)
        assertEquals(10_000L + 50 + 16, MotionPhoto.samsungVideoStart(bytes, 10_000))
        assertNull(MotionPhoto.samsungVideoStart(ByteArray(100), 0))
    }
}
