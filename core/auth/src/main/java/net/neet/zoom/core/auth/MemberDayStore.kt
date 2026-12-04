package net.neet.zoom.core.auth

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.core.model.MemberDayItem
import net.neet.zoom.core.model.MemberDayWatch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MemberDayStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("zoom_member_day", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state = _state.asStateFlow()

    fun wouldAlert(item: MemberDayItem): Boolean {
        val period = item.period ?: return false
        val notifiedOpen = prefs.getString(NOTIFIED_OPEN, "").orEmpty()
        if (item.canEnter && !item.entered && item.id != notifiedOpen) return true
        val known = _state.value.period
        return known > 0 && period > known && item.enrollPending
    }

    fun wouldOffer(item: MemberDayItem): Boolean {
        val period = item.period ?: return false
        if (offerToken(item) == prefs.getString(IN_APP_SEEN, "").orEmpty()) return false
        if (item.canEnter && !item.entered) return true
        val known = _state.value.period
        return known > 0 && period > known && item.enrollPending
    }

    fun record(item: MemberDayItem) {
        val period = item.period ?: return
        prefs.edit()
            .putInt(PERIOD, period)
            .putString(ID, item.id)
            .putString(TITLE, item.title)
            .putBoolean(CAN_ENTER, item.canEnter)
            .putBoolean(ENTERED, item.entered)
            .putBoolean(PENDING, item.enrollPending)
            .putBoolean(ENDED, item.enrollEnded)
            .apply()
        _state.value = MemberDayWatch(
            period = period,
            id = item.id,
            title = item.title,
            canEnter = item.canEnter,
            entered = item.entered,
            enrollPending = item.enrollPending,
            enrollEnded = item.enrollEnded,
        )
    }

    fun markAlerted(item: MemberDayItem) {
        if (item.canEnter && !item.entered) {
            prefs.edit().putString(NOTIFIED_OPEN, item.id).apply()
        }
    }

    fun markOffered(watch: MemberDayWatch) {
        if (watch.id.isBlank()) return
        prefs.edit().putString(IN_APP_SEEN, offerToken(watch)).apply()
    }

    private fun read(): MemberDayWatch {
        val period = prefs.getInt(PERIOD, 0)
        if (period <= 0) return MemberDayWatch()
        return MemberDayWatch(
            period = period,
            id = prefs.getString(ID, "").orEmpty(),
            title = prefs.getString(TITLE, "").orEmpty(),
            canEnter = prefs.getBoolean(CAN_ENTER, false),
            entered = prefs.getBoolean(ENTERED, false),
            enrollPending = prefs.getBoolean(PENDING, false),
            enrollEnded = prefs.getBoolean(ENDED, false),
        )
    }

    private companion object {
        const val PERIOD = "latest_period"
        const val ID = "latest_id"
        const val TITLE = "latest_title"
        const val CAN_ENTER = "can_enter"
        const val ENTERED = "entered"
        const val PENDING = "pending"
        const val ENDED = "ended"
        const val NOTIFIED_OPEN = "notified_open_id"
        const val IN_APP_SEEN = "in_app_seen"
    }
}

private fun offerToken(item: MemberDayItem): String = offerToken(
    id = item.id,
    canEnter = item.canEnter,
    entered = item.entered,
    enrollPending = item.enrollPending,
)

private fun offerToken(watch: MemberDayWatch): String = offerToken(
    id = watch.id,
    canEnter = watch.canEnter,
    entered = watch.entered,
    enrollPending = watch.enrollPending,
)

/** 未开始和开抢是两档，看过「已上架」之后开抢还要再弹一次。 */
private fun offerToken(id: String, canEnter: Boolean, entered: Boolean, enrollPending: Boolean): String {
    val stage = when {
        canEnter && !entered -> "open"
        enrollPending -> "pending"
        else -> "other"
    }
    return "$id:$stage"
}
