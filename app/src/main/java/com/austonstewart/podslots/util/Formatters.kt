package com.austonstewart.podslots.util

import java.util.Locale

/** Duration/time formatting shared across screens. */
object Formatters {

    /** "5 h 00 m" style duration (PRD examples: "5 h 0 m", "1 h 40 m"). */
    fun duration(sec: Long): String {
        val hours = sec / 3600
        val minutes = (sec % 3600) / 60
        return String.format(Locale.US, "%d h %02d m", hours, minutes)
    }

    /** Compact episode duration: "58:12" or "3:04:33". */
    fun clock(sec: Long): String {
        val s = sec.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val secOnly = s % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, secOnly)
        } else {
            String.format(Locale.US, "%d:%02d", m, secOnly)
        }
    }

    /** ms → "58:12" / "3:04:33" for the scrubber (PL-3). */
    fun clockMs(ms: Long): String = clock(ms / 1000)

    /** Minutes since midnight → "06:30" (ST-3). */
    fun timeOfDay(minutes: Int): String =
        String.format(Locale.US, "%02d:%02d", minutes / 60, minutes % 60)

    /** MiB → "1024 MiB" (ST-1). */
    fun mib(mib: Long): String = "$mib MiB"
}
