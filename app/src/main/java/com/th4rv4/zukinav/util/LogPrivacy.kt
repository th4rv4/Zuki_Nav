package com.th4rv4.zukinav.util

/**
 * Keeps people and places out of the log while leaving what debugging needs.
 *
 * The log can be shared (Settings › Troubleshooting › Share Log), so it never
 * holds who called or messaged, what they wrote, or where the rider went.
 * Google Maps text keeps its shape: numbers, units and the direction words
 * stay, road and place names become ▪.
 */
object LogPrivacy {

    const val HIDDEN = "▪"

    /** Words Google Maps uses for directions, distances and times. Everything else is a name. */
    private val KEEP = setOf(
        "turn", "left", "right", "slight", "sharp", "onto", "on", "to", "toward", "towards", "continue",
        "straight", "head", "keep", "merge", "exit", "take", "the", "at", "roundabout", "u-turn", "uturn",
        "make", "a", "an", "and", "then", "via", "arriving", "arrive", "arrived", "destination", "will", "be",
        "is", "of", "in", "for", "your", "rerouting", "re-routing", "north", "south", "east", "west",
        "northeast", "northwest", "southeast", "southwest", "min", "mins", "hr", "hrs", "h", "m", "km",
        "ft", "mi", "am", "pm", "eta", "remaining", "left:", "1st", "2nd", "3rd", "4th", "5th", "6th",
        "true", "false", "first", "second", "third", "fourth", "fifth", "sixth", "null", "-", "·", "•", "–", "—", "/",
        // Call and message notices, so a WhatsApp missed-call line still says what it was.
        "missed", "call", "calls", "voice", "video", "incoming", "ongoing", "ringing", "group", "new", "message",
        "messages", "unread", "from",
    )

    /** Maps text with road and place names hidden, e.g. "Turn right onto ▪ ▪ · 350 m". */
    fun maskWords(s: String?): String? {
        if (s == null) return null
        return s.split(' ').joinToString(" ") { w ->
            val bare = w.trim(',', '.', ';', ':', '(', ')', '"', '\'').lowercase()
            when {
                w.isEmpty() -> w
                bare.isEmpty() -> w
                bare.any { it.isDigit() } -> w
                bare in KEEP -> w
                else -> HIDDEN
            }
        }
    }

    private val PERSON = Regex("""\b(caller|sender)=[^,)]*""")
    private val QUOTED = Regex("\"[^\"]*\"")
    private val EXTRA_VALUE = Regex("""(android\.[A-Za-z]+)=([^;]*)""")
    private val ALERT_HEX = Regex("""-> [0-9A-Fa-f ]+ \((alert|call ended)\)""")
    private val HELLO_HEX = Regex("""-> [0-9A-Fa-f ]+ \(hello, ([^)]*)\)""")
    private val PARKED_NEAR = Regex("""(Parked spot saved) near .*""")

    /**
     * Cleans a line written by an older version, which could hold names. Lines
     * from this version are already clean, so running them through changes nothing
     * that matters.
     */
    fun scrubOld(line: String): String = when {
        "[Alert]" in line -> line.replace(PERSON) { "${it.groupValues[1]}=$HIDDEN" }
        "[Calls] WhatsApp" in line -> line.replace(QUOTED) { "\"${maskWords(it.value.trim('"'))}\"" }
        "[Maps] extras:" in line -> line.replace(EXTRA_VALUE) { "${it.groupValues[1]}=${maskWords(it.groupValues[2])}" }
        "[Maps] title=" in line -> line.replace(QUOTED) { "\"${maskWords(it.value.trim('"'))}\"" }
        "[Dash] ->" in line -> line.replace(ALERT_HEX) { "-> $HIDDEN (${it.groupValues[1]})" }
            .replace(HELLO_HEX) { "-> hello (${it.groupValues[1]})" }
        "[Parking]" in line -> line.replace(PARKED_NEAR) { it.groupValues[1] }
        else -> line
    }
}
