package io.github.aiexile.flykit

import android.content.SharedPreferences
import androidx.core.content.edit

/** Keep the on-disk format and app order understood by the SystemUI process. */
internal data class EdgeSettings(
    val enabled: Boolean = false,
    val side: Int = Swipe.BOTH,
    val portraitOnly: Boolean = false,
    val closeOnRelease: Boolean = false,
    val wheelStyle: WheelStyle = WheelStyle.DEFAULT,
    val apps: List<String> = emptyList(),
    val excluded: List<String> = emptyList(),
) {
    fun withShortcuts(ordered: List<String>, enableWhenSelected: Boolean): EdgeSettings =
        copy(apps = ordered, enabled = enableWhenSelected && ordered.isNotEmpty())

    fun writeTo(store: SharedPreferences) {
        require(!enabled || apps.isNotEmpty())
        require(apps.size <= Swipe.MAX)
        store.edit {
            putBoolean("enabled", enabled)
            putInt("side", side)
            putBoolean("portraitOnly", portraitOnly)
            putBoolean("closeOnRelease", closeOnRelease)
            putString(WheelStyle.KEY, wheelStyle.name)
            putString("apps", apps.joinToString(","))
            putString("excluded", excluded.joinToString(","))
            remove("delay")
        }
    }

    companion object {
        const val MAX_APPS = Swipe.MAX
        const val BOTH = Swipe.BOTH
        const val LEFT = Swipe.LEFT
        val DISTANCE_DP = Swipe.DRAW_DISTANCE.toInt()

        fun read(store: SharedPreferences, self: String): EdgeSettings {
            fun packages(key: String) = store.getString(key, "").orEmpty()
                .split(',').filter(String::isNotBlank).distinct()
            val apps = packages("apps").filterNot { it == self || it == "com.android.systemui" }.take(Swipe.MAX)
            return EdgeSettings(
                enabled = store.getBoolean("enabled", false) && apps.isNotEmpty(),
                side = store.getInt("side", Swipe.BOTH).takeIf { it in Swipe.BOTH..Swipe.RIGHT } ?: Swipe.BOTH,
                portraitOnly = store.getBoolean("portraitOnly", false),
                closeOnRelease = store.getBoolean("closeOnRelease", false),
                wheelStyle = WheelStyle.read(store.getString(WheelStyle.KEY, null)),
                apps = apps,
                excluded = packages("excluded"),
            )
        }
    }
}
