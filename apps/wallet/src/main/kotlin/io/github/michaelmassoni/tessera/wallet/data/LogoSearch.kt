package io.github.michaelmassoni.tessera.wallet.data

import io.github.michaelmassoni.tessera.wallet.engine.Brand
import io.github.michaelmassoni.tessera.wallet.engine.Wikidata
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Wallet's only network use (docs/wallet.md, Logos): looking up a shop's logo on Wikidata and
 * Wikimedia Commons when the user taps Find logo. Blocking: call off the main thread.
 */
object LogoSearch {
    // Wikimedia asks clients to say who they are; the project's page, nothing about the user.
    private const val USER_AGENT = "TesseraWallet (https://github.com/michaelmassoni/tessera)"

    /** Brands matching [name] that have a logo. */
    fun search(
        name: String,
        language: String,
    ): List<Brand> {
        val hits = Wikidata.parseSearch(String(get(Wikidata.searchUrl(name, language))))
        if (hits.isEmpty()) return emptyList()
        val logos = Wikidata.parseLogos(String(get(Wikidata.entitiesUrl(hits.map { it.first }))))
        return Wikidata.brands(hits, logos)
    }

    /** [brand]'s logo as a PNG [width] pixels wide (SVG logos rendered by Commons). */
    fun logo(
        brand: Brand,
        width: Int,
    ): ByteArray = get(Wikidata.imageUrl(brand.logoFile, width))

    private fun get(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            if (connection.responseCode !in 200..299) throw IOException("HTTP ${connection.responseCode}")
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private const val TIMEOUT_MS = 15_000
}
