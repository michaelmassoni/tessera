package io.github.michaelmassoni.tessera.wallet.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/** A brand Wikidata knows, with a logo on Wikimedia Commons. */
data class Brand(
    val id: String,
    val label: String,
    val description: String,
    /** The Commons file name ("Woolworths logo.svg"). */
    val logoFile: String,
)

/**
 * Finding a shop's logo by name (docs/wallet.md, Logos): Wikidata's search for items, then their
 * logo claims, then the image from Wikimedia Commons, which renders SVGs to PNG at any width. Only
 * the name typed goes out, and only when the user asks. No key or account.
 */
object Wikidata {
    private val json = Json { ignoreUnknownKeys = true }
    private const val API = "https://www.wikidata.org/w/api.php"

    /** "small logo or icon" first (square, fits a card's corner), then "logo image". */
    private val logoProperties = listOf("P8972", "P154")

    fun searchUrl(
        name: String,
        language: String,
    ): String =
        "$API?action=wbsearchentities&format=json&type=item&limit=20&language=${enc(language)}&uselang=${enc(language)}&search=${enc(name)}"

    fun entitiesUrl(ids: List<String>): String = "$API?action=wbgetentities&format=json&props=claims&ids=${enc(ids.joinToString("|"))}"

    /** The PNG Commons renders of [file], [width] pixels wide. */
    fun imageUrl(
        file: String,
        width: Int,
    ): String = "https://commons.wikimedia.org/wiki/Special:FilePath/${enc(file.replace(' ', '_'))}?width=$width"

    /** Search results in order: id, label, description. */
    fun parseSearch(text: String): List<Triple<String, String, String>> {
        val root = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        return (root["search"] as? JsonArray).orEmpty().mapNotNull { hit ->
            val o = hit as? JsonObject ?: return@mapNotNull null
            val id = o["id"].str.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Triple(id, o["label"].str, o["description"].str)
        }
    }

    /** Each item's logo file, for those that have one. */
    fun parseLogos(text: String): Map<String, String> {
        val root = json.parseToJsonElement(text) as? JsonObject ?: return emptyMap()
        val entities = root["entities"] as? JsonObject ?: return emptyMap()
        return entities
            .mapNotNull { (id, entity) ->
                val claims = (entity as? JsonObject)?.get("claims") as? JsonObject ?: return@mapNotNull null
                val file =
                    logoProperties.firstNotNullOfOrNull { p ->
                        (claims[p] as? JsonArray)
                            ?.mapNotNull { it as? JsonObject }
                            // A deprecated claim is an old logo.
                            ?.filter { it["rank"].str != "deprecated" }
                            ?.sortedByDescending { it["rank"].str == "preferred" }
                            ?.firstNotNullOfOrNull { claim ->
                                (
                                    (claim["mainsnak"] as? JsonObject)?.get(
                                        "datavalue",
                                    ) as? JsonObject
                                )?.get("value").str.takeIf { it.isNotEmpty() }
                            }
                    } ?: return@mapNotNull null
                id to file
            }.toMap()
    }

    /** The search's results that have a logo, in the search's order. */
    fun brands(
        search: List<Triple<String, String, String>>,
        logos: Map<String, String>,
    ): List<Brand> = search.mapNotNull { (id, label, description) -> logos[id]?.let { Brand(id, label, description, it) } }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private val JsonElement?.str: String get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
}
