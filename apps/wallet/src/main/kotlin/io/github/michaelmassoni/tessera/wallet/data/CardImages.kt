package io.github.michaelmassoni.tessera.wallet.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import io.github.michaelmassoni.tessera.wallet.engine.Card
import io.github.michaelmassoni.tessera.wallet.engine.Pictures
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

/** What a picture is for: a logo stays small and keeps its transparency; a photo of the card is larger. */
enum class PictureKind(
    val maxSide: Int,
) {
    Logo(256),
    Photo(1600),
}

/**
 * The cards' pictures (docs/wallet.md, Pictures): files in the app's files, so the suite backup
 * carries them, named in [Card.logo], [Card.front] and [Card.back]. Each is decoded, turned the
 * right way up (camera photos), scaled down and saved again, so nothing larger than needed is kept.
 * Blocking: call off the main thread.
 */
class CardImages(
    context: Context,
) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "card-images")

    fun file(name: String): File = File(dir, name)

    fun read(name: String?): ByteArray? = name?.let { runCatching { file(it).readBytes() }.getOrNull() }

    /** [bytes] (any image Android decodes) saved as a [kind]; its file name, or null if it isn't a picture. */
    fun save(
        bytes: ByteArray,
        kind: PictureKind,
    ): String? {
        val bitmap =
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > kind.maxSide) {
                        val scale = kind.maxSide.toFloat() / longest
                        decoder.setTargetSize(
                            (info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1),
                        )
                    }
                }
            }.getOrNull() ?: return null
        val out = ByteArrayOutputStream()
        val png = kind == PictureKind.Logo
        bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (png) 100 else 88, out)
        dir.mkdirs()
        val name = UUID.randomUUID().toString() + if (png) ".png" else ".jpg"
        return runCatching { file(name).writeBytes(out.toByteArray()) }.map { name }.getOrNull()
    }

    fun save(
        uri: Uri,
        kind: PictureKind,
    ): String? = runCatching { app.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()?.let { save(it, kind) }

    /** [cards] with the [pictures] that came with them saved and named on them. */
    fun attach(
        cards: List<Card>,
        pictures: Map<String, Pictures>,
    ): List<Card> =
        cards.map { card ->
            val p = pictures[card.id] ?: return@map card
            card.copy(
                logo = p.logo?.let { save(it, PictureKind.Logo) },
                front = p.front?.let { save(it, PictureKind.Photo) },
                back = p.back?.let { save(it, PictureKind.Photo) },
            )
        }

    /** A card's saved pictures, for an export. */
    fun pictures(card: Card): Pictures = Pictures(read(card.logo), read(card.front), read(card.back))

    /** The picture to show: null if it's gone. */
    fun decode(name: String): Bitmap? = BitmapFactory.decodeFile(file(name).path)

    /**
     * Deletes pictures no card names: a card deleted, a picture replaced, an edit left unsaved.
     * Only ones older than an hour, so a picture chosen for a card still being edited stays.
     */
    fun cleanUp(cards: List<Card>) {
        val used = cards.flatMap { listOfNotNull(it.logo, it.front, it.back) }.toSet()
        val cutoff = System.currentTimeMillis() - HOUR
        dir.listFiles()?.filter { it.name !in used && it.lastModified() < cutoff }?.forEach { it.delete() }
    }

    private companion object {
        const val HOUR = 60 * 60 * 1000L
    }
}
