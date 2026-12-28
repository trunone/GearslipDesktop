package com.github.trunone.gearslipdesktop.status

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification
import com.github.trunone.gearslipdesktop.GearslipLog
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The next turn's distance in metres plus the map app's own display value and unit. */
data class NavDistance(
    val meters: Int,
    val displayE3: Long,
    val unit: Int,
    val text: String = "",
)

/** One active turn parsed from a map app's navigation notification. */
data class NavTurn(
    val key: String,
    val packageName: String,
    val road: String,
    val event: Int,
    val side: Int,
    val exitNumber: Int? = null,
    val exitAngle: Int? = null,
    val distance: NavDistance? = null,
    val rerouting: Boolean = false,
) {
    companion object {
        const val SIDE_LEFT = 1
        const val SIDE_RIGHT = 2
        const val SIDE_UNSPECIFIED = 3
    }
}

/**
 * The next turn from a map app guiding on the phone itself. Google Maps and Waze keep a
 * navigation notification up with the turn's distance and instruction while guiding; the
 * notification listener reads it and feeds [turn] for the car's navigation status channel.
 */
object PhoneNavigation {
    private val log = GearslipLog.tagged("nav")
    private val turns = LinkedHashMap<String, NavTurn>()

    private val _turn = MutableStateFlow<NavTurn?>(null)
    val turn: StateFlow<NavTurn?> = _turn.asStateFlow()

    @Synchronized
    fun posted(context: Context, sbn: StatusBarNotification) {
        val turn = fromNotification(sbn)
        if (turn == null) {
            // A navigation notification that used to carry a turn and now doesn't clears it.
            if (turns.remove(sbn.key) != null) publish("notification no longer shows a turn")
            return
        }
        val was = turns.remove(turn.key)
        turns[turn.key] = turn
        if (was == null || was.road != turn.road || was.event != turn.event || was.side != turn.side ||
            was.rerouting != turn.rerouting || was.distance?.text != turn.distance?.text
        ) {
            log.i(
                "phone navigation (${turn.packageName}): ${turn.distance?.text.orEmpty().ifBlank { "?" }} | " +
                    "${turn.road.ifBlank { "?" }} | event=${turn.event} side=${turn.side}",
            )
        }
        publish()
    }

    @Synchronized
    fun removed(key: String) {
        if (turns.remove(key) != null) publish("notification removed")
    }

    @Synchronized
    fun clear() {
        turns.clear()
        _turn.value = null
    }

    /** Seeds from the notifications already showing when the listener connects. */
    @Synchronized
    fun seed(context: Context, notifications: List<StatusBarNotification>) {
        turns.clear()
        notifications.sortedBy { it.postTime }.forEach { sbn ->
            fromNotification(sbn)?.let { turns[it.key] = it }
        }
        publish()
        if (turns.isNotEmpty()) log.i("phone navigation: seeded ${turns.size} active notification(s)")
    }

    private fun publish(reason: String? = null) {
        val next = turns.values.lastOrNull()
        if (_turn.value == next) return
        _turn.value = next
        if (next == null) log.i("phone navigation ended${reason?.let { " ($it)" }.orEmpty()}")
    }

    private fun fromNotification(sbn: StatusBarNotification): NavTurn? {
        val n = sbn.notification
        if (sbn.packageName == "android" || sbn.packageName == "com.android.systemui") return null
        if (n.category != Notification.CATEGORY_NAVIGATION) return null
        val extras = n.extras ?: return null
        fun field(name: String) = extras.getCharSequence(name)?.toString()?.trim().orEmpty()
        return parse(
            key = sbn.key,
            packageName = sbn.packageName,
            title = field(Notification.EXTRA_TITLE),
            text = field(Notification.EXTRA_TEXT),
            bigText = field(Notification.EXTRA_BIG_TEXT),
        )
    }

    /**
     * Google Maps puts the distance in the title and the instruction in the text; Waze has been
     * seen the other way round. Whichever field starts with a distance is the distance, and the
     * other is the instruction. Kept free of Android notification types so it can be unit-tested.
     */
    internal fun parse(key: String, packageName: String, title: String, text: String, bigText: String): NavTurn? {
        val fields = listOf(title, text, bigText).map { it.trim() }.filter { it.isNotEmpty() }
        if (fields.isEmpty()) return null
        val withDistance = fields.firstOrNull { DISTANCE.find(it)?.range?.first == 0 }
        val match = withDistance?.let { DISTANCE.find(it) }
        val rest = if (match != null && withDistance != null) {
            withDistance.substring(match.range.last + 1).trimStart(' ', '·', '-', '•', ',').trim()
        } else {
            ""
        }
        val instruction = fields.firstOrNull { it != withDistance }?.takeIf { it.isNotEmpty() } ?: rest
        if (instruction.isEmpty() && match == null) return null

        val instructionLower = instruction.lowercase(Locale.ROOT)
        val allLower = fields.joinToString(" ").lowercase(Locale.ROOT)
        val rerouting = instructionLower.contains("rerout") || instructionLower.contains("recalculat") ||
            allLower.contains("rerouting") || allLower.contains("recalculating")
        val (event, side, exitNumber) = maneuver(instructionLower)

        val distance = match?.let { m ->
            val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let null
            val unitText = m.groupValues[2].lowercase(Locale.ROOT)
            val (unit, factor) = when (unitText) {
                "km" -> UNIT_KILOMETERS to 1_000.0
                "mi" -> UNIT_MILES to 1_609.344
                "ft" -> UNIT_FEET to 0.3048
                "yd" -> UNIT_YARDS to 0.9144
                else -> UNIT_METERS to 1.0
            }
            NavDistance(
                meters = (value * factor).roundToInt().coerceAtLeast(0),
                displayE3 = (value * 1_000.0).roundToLong().coerceAtLeast(0),
                unit = unit,
                text = m.value.trim(),
            )
        }
        return NavTurn(
            key = key,
            packageName = packageName,
            road = roadOf(instruction),
            event = event,
            side = side,
            exitNumber = exitNumber,
            distance = distance,
            rerouting = rerouting,
        )
    }

    /** "Turn left onto Main St" shows as "Main St"; anything else shows as it came. */
    internal fun roadOf(instruction: String): String {
        val lower = instruction.lowercase(Locale.ROOT)
        for (word in ROAD_WORDS) {
            val at = lower.indexOf(word)
            if (at >= 0) return instruction.substring(at + word.length).trim().trimStart(',', ' ', '-', '–', '—')
        }
        return instruction
    }

    private fun maneuver(lower: String): Triple<Int, Int, Int?> {
        val left = "left" in lower
        val right = "right" in lower
        fun side(l: Int, r: Int, other: Int = NavTurn.SIDE_UNSPECIFIED) = when {
            left -> l
            right -> r
            else -> other
        }
        return when {
            "u-turn" in lower || "u turn" in lower || "make a u" in lower ->
                Triple(6, side(NavTurn.SIDE_LEFT, NavTurn.SIDE_RIGHT), null)
            "roundabout" in lower || "rotary" in lower || "traffic circle" in lower -> {
                val exit = exitNumber(lower)
                val enterAndExit = "exit" in lower || "take" in lower || exit != null
                Triple(if (enterAndExit) 13 else 11, NavTurn.SIDE_UNSPECIFIED, exit)
            }
            "destination" in lower || "arrive" in lower ->
                Triple(19, side(NavTurn.SIDE_LEFT, NavTurn.SIDE_RIGHT), null)
            "ferry" in lower -> Triple(if ("train" in lower) 17 else 16, NavTurn.SIDE_UNSPECIFIED, null)
            "depart" in lower -> Triple(1, NavTurn.SIDE_UNSPECIFIED, null)
            "exit" in lower -> Triple(8, side(NavTurn.SIDE_LEFT, NavTurn.SIDE_RIGHT), null)
            "merge" in lower -> Triple(10, side(NavTurn.SIDE_LEFT, NavTurn.SIDE_RIGHT), null)
            "fork" in lower -> Triple(9, side(NavTurn.SIDE_LEFT, NavTurn.SIDE_RIGHT), null)
            "keep" in lower || "stay" in lower -> Triple(3, side(NavTurn.SIDE_LEFT, NavTurn.SIDE_RIGHT), null)
            "slight" in lower -> Triple(3, side(NavTurn.SIDE_LEFT, NavTurn.SIDE_RIGHT), null)
            "sharp" in lower -> Triple(5, side(NavTurn.SIDE_LEFT, NavTurn.SIDE_RIGHT), null)
            "turn" in lower -> Triple(4, side(NavTurn.SIDE_LEFT, NavTurn.SIDE_RIGHT), null)
            "continue" in lower || "straight" in lower || "head " in lower ->
                Triple(14, NavTurn.SIDE_UNSPECIFIED, null)
            else -> Triple(0, NavTurn.SIDE_UNSPECIFIED, null)
        }
    }

    private fun exitNumber(lower: String): Int? =
        (EXIT_ORDINAL.find(lower) ?: EXIT_WORD.find(lower))?.groupValues?.get(1)?.toIntOrNull()

    // Distance units in the Android Auto protocol (same values as the Car App Library's Distance).
    private const val UNIT_METERS = 1
    private const val UNIT_KILOMETERS = 2
    private const val UNIT_MILES = 3
    private const val UNIT_FEET = 4
    private const val UNIT_YARDS = 5

    private val DISTANCE = Regex("""^\s*(\d+(?:[.,]\d+)?)\s*(km|mi|ft|yd|m)\b""", RegexOption.IGNORE_CASE)
    private val EXIT_ORDINAL = Regex("""(\d+)(?:st|nd|rd|th)?\s+exit\b""")
    private val EXIT_WORD = Regex("""\bexit\s+(\d+)\b""")
    private val ROAD_WORDS = listOf(" onto ", " on to ", " toward ", " towards ", " on ")
}
