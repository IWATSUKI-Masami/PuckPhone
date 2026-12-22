package jp.smdlab.puckphone.host

/** Which of the installed PuckPhone apps to show. */
object AppChoice {
    /**
     * The place in [apps] (their services' component names) of the one [wanted], or null when it is not installed;
     * with none wanted, the one whose turn it is, [current] counting on past the end.
     */
    fun index(apps: List<String>, wanted: String?, current: Int): Int? = when {
        apps.isEmpty() -> null
        wanted == null -> current.mod(apps.size)
        else -> apps.indexOf(wanted).takeIf { it >= 0 }
    }
}
