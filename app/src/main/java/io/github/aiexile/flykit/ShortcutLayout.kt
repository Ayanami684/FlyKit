package io.github.aiexile.flykit

/** Scale the bottom portion of the actual display uniformly, keeping the trigger corner anchored. */
internal class ShortcutLayout(
    screenWidth: Float, screenHeight: Float, left: Boolean, appCount: Int,
    previewWidth: Float, previewHeight: Float, triggerRadius: Float,
) {
    // Zoom adds one fixed "More" entry after the selected applications.
    private val arc = Swipe.Arc(screenWidth, screenHeight, left, appCount + 1)
    private val scale = minOf(previewWidth / screenWidth, previewHeight / (arc.radius + arc.iconRadius + 12f))
    val radius = arc.iconRadius * scale
    val corner = triggerRadius * scale
    private val xOffset = if (left) 0f else previewWidth - screenWidth * scale
    private val yOffset = previewHeight - screenHeight * scale
    fun x(index: Int) = xOffset + arc.x(index) * scale
    fun y(index: Int) = yOffset + arc.y(index) * scale
}
