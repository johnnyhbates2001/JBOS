package dev.jbos.tv.ui.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The sleep timer: after the chosen time, playback stops (freeing the account's connection).
 * For its last [WARNING_MS] it asks "Still watching?", counting down; any key then keeps
 * watching, which turns it off. When nobody answered, [timeUp] fires once (and [onTimeUp] runs).
 * One for the app (AppContainer), so it carries on from one player screen to the next: back to
 * the guide and on to another channel keeps the time set.
 */
class SleepTimer(
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val onTimeUp: () -> Unit = {},
) {
    private val _timeUp = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Fires when the time ran out with nobody answering: whatever plays should stop. */
    val timeUp: SharedFlow<Unit> = _timeUp.asSharedFlow()

    /**
     * Set for [minutes], ending at [endsAtMs]; [warningSecs] counts down the last minute.
     * [reason]: not a timer the user set, but [warnNow], saying why ("3 episodes have played in a
     * row."; minutes is then 0).
     */
    data class State(val minutes: Int, val endsAtMs: Long, val warningSecs: Int? = null, val reason: String? = null) {
        /** Whole minutes left, rounded up: "Sleep: 23 min". */
        fun minutesLeft(now: Long): Int = (((endsAtMs - now).coerceAtLeast(0) + 59_999) / 60_000).toInt()
    }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()
    private var job: Job? = null

    /** Off, 30, 60, 90, 120 minutes, then off again. Returns the new choice, null for off. */
    fun cycle(): Int? {
        val next = STEPS_MIN.firstOrNull { it > (_state.value?.minutes ?: 0) }
        set(next)
        return next
    }

    /** Starts afresh for [minutes], or turns the timer off (null). */
    fun set(minutes: Int?) {
        job?.cancel()
        if (minutes == null) {
            _state.value = null
            return
        }
        val total = minutes * 60_000L
        _state.value = State(minutes, now() + total)
        job = scope.launch {
            delay(total - WARNING_MS)
            countDown()
        }
    }

    /**
     * Asks "Still watching?" straight away (any timer set is replaced), giving [reason]: episodes
     * playing one after another, or hours of live TV, with no key pressed.
     */
    fun warnNow(reason: String) {
        job?.cancel()
        _state.value = State(0, now() + WARNING_MS, reason = reason)
        job = scope.launch { countDown() }
    }

    private suspend fun countDown() {
        for (left in (WARNING_MS / 1000).toInt() downTo 1) {
            _state.update { it?.copy(warningSecs = left) }
            delay(1_000)
        }
        _state.value = null
        _timeUp.tryEmit(Unit)
        onTimeUp()
    }

    fun cancel() = set(null)

    companion object {
        val STEPS_MIN = listOf(30, 60, 90, 120)
        const val WARNING_MS = 60_000L
    }
}
