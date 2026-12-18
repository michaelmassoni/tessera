package io.github.michaelmassoni.tessera.sports.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import io.github.michaelmassoni.tessera.sports.engine.LiveSchedule
import io.github.michaelmassoni.tessera.sports.engine.RefreshGate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phone waking while a game is live: the screen coming on or the phone being unlocked checks
 * the score right away (at most every [LiveSchedule.WAKE_MIN_GAP_MS]), and the screen going off
 * ends a run's 15-second watch. Android delivers these broadcasts only to a receiver registered at
 * run time, so [start] registers one while a game is live and [stop] removes it when none is.
 */
internal object LiveWake {
    private val gate = RefreshGate(LiveSchedule.WAKE_MIN_GAP_MS)
    private val _screen = MutableStateFlow(true)

    /** Whether the screen is on, as the broadcasts last said. */
    val screen: StateFlow<Boolean> = _screen.asStateFlow()

    private var receiver: BroadcastReceiver? = null

    private val listener =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        _screen.value = false
                    }

                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                        _screen.value = true
                        if (gate.tryAcquire(System.currentTimeMillis())) LiveGames.wake(context.applicationContext)
                    }
                }
            }
        }

    /** Whether the screen is on now (asked of the system: broadcasts may have waited while the app was frozen). */
    fun screenOn(context: Context): Boolean {
        val on = context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        _screen.value = on
        return on
    }

    /** A check fetched scores at [at]: a wake straight after it would be pointless. */
    fun refreshed(at: Long) = gate.mark(at)

    @Synchronized
    fun start(context: Context) {
        screenOn(context)
        if (receiver != null) return
        val filter =
            IntentFilter(Intent.ACTION_SCREEN_ON).apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
        ContextCompat.registerReceiver(context.applicationContext, listener, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = listener
    }

    @Synchronized
    fun stop(context: Context) {
        receiver?.let { val _ = runCatching { context.applicationContext.unregisterReceiver(it) } }
        receiver = null
    }
}
