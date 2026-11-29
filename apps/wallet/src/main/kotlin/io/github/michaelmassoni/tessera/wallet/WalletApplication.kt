package io.github.michaelmassoni.tessera.wallet

import android.app.Application
import android.content.Context
import io.github.michaelmassoni.tessera.wallet.data.CardStore

/** Holds the one [CardStore]. */
class WalletApplication : Application() {
    val store by lazy { CardStore(this) }
}

val Context.cards: CardStore get() = (applicationContext as WalletApplication).store
