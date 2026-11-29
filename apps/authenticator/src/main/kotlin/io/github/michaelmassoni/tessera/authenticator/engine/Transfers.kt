package io.github.michaelmassoni.tessera.authenticator.engine

/**
 * Collects the QR codes of a Google Authenticator transfer that spans several, as the camera finds
 * them in any order. Codes of a different transfer start over.
 */
class TransferCollector {
    private var batchId: Int? = null
    private val parts = sortedMapOf<Int, List<Account>>()
    var size: Int = 0
        private set

    val scanned: Int get() = parts.size

    /** @return all the accounts once every part has been seen, else null. */
    fun offer(part: Scanned.TransferPart): List<Account>? {
        if (part.batchId != batchId || part.size != size) {
            batchId = part.batchId
            size = part.size
            parts.clear()
        }
        parts[part.index] = part.accounts
        return if (parts.size >= size) parts.values.flatten() else null
    }
}

/** What a screenshot's QR codes came to (docs/authenticator.md, Choose screenshot). */
data class Resolved(
    val accounts: List<Account>,
    val microsoft: Boolean = false,
    /** `otpauth://` links that couldn't be used. */
    val unusable: Int = 0,
    /** Parts of a transfer still to scan (another screenshot). */
    val missingParts: Int = 0,
)

object Scans {
    /** All the QR codes found in one picture, together. */
    fun resolve(scanned: List<Scanned>): Resolved {
        val accounts = mutableListOf<Account>()
        var microsoft = false
        var unusable = 0
        val transfers = mutableMapOf<Int, Pair<Int, MutableSet<Int>>>()
        for (s in scanned) {
            when (s) {
                is Scanned.Accounts -> {
                    accounts += s.accounts
                }

                is Scanned.TransferPart -> {
                    accounts += s.accounts
                    transfers.getOrPut(s.batchId) { s.size to mutableSetOf() }.second += s.index
                }

                Scanned.MicrosoftPush -> {
                    microsoft = true
                }

                is Scanned.Unusable -> {
                    unusable++
                }

                Scanned.NotOtp -> {}
            }
        }
        val missing = transfers.values.sumOf { (size, seen) -> size - seen.size }
        return Resolved(accounts, microsoft, unusable, missing)
    }
}
