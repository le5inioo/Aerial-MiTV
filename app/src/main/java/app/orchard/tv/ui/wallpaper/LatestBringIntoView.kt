package app.orchard.tv.ui.wallpaper

import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

/** Keep only the latest descendant's request active in this scrolling sheet.
 * Must be placed after verticalScroll so it intercepts requests before the scroll responder.
 * Scrolling to a fixed safe area (instead of the platform's variable pivot) makes every Up/Down
 * step move a predictable distance and leaves room for the focused card's zoom, so neither the
 * top chip nor the card's rounded corners are clipped (owner, 2026-12-23).
 */
@Composable
internal fun Modifier.latestBringIntoView(scroll: ScrollState): Modifier {
    val density = LocalDensity.current
    return this then LatestBringIntoViewElement(
        scroll,
        topMargin = with(density) { 12.dp.toPx() },
        bottomMargin = with(density) { 48.dp.toPx() },
    )
}

private data class LatestBringIntoViewElement(
    val scroll: ScrollState,
    val topMargin: Float,
    val bottomMargin: Float,
) : ModifierNodeElement<LatestBringIntoViewNode>() {
    override fun create() = LatestBringIntoViewNode(scroll, topMargin, bottomMargin)
    override fun update(node: LatestBringIntoViewNode) {
        node.scroll = scroll
        node.topMargin = topMargin
        node.bottomMargin = bottomMargin
    }
    override fun InspectorInfo.inspectableProperties() { name = "latestBringIntoView" }
}

private class LatestBringIntoViewNode(
    var scroll: ScrollState,
    var topMargin: Float,
    var bottomMargin: Float,
) : Modifier.Node(), BringIntoViewModifierNode, LayoutAwareModifierNode {
    private val requests = MutatorMutex()
    private var pendingRequests = 0
    private var hasBeenPlaced = false

    override fun onPlaced(coordinates: LayoutCoordinates) { hasBeenPlaced = true }
    override fun onDetach() { hasBeenPlaced = false }

    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        // Focus gain starts a request, but focus loss does not cancel it. Stop the previous
        // animation before evaluating the latest target so consecutive presses cannot stack.
        val replacing = pendingRequests > 0
        pendingRequests++
        try {
            requests.mutate {
                if (replacing) scroll.stopScroll()
                if (!isAttached || !hasBeenPlaced || !childCoordinates.isAttached) {
                    throw CancellationException("Bring-into-view target is no longer placed")
                }
                val coordinates = requireLayoutCoordinates()
                val childRect = boundsProvider()
                    ?: throw CancellationException("Bring-into-view target no longer has bounds")
                val rect = childRect.translate(
                    coordinates.localBoundingBoxOf(childCoordinates, clipBounds = false).topLeft,
                )
                val viewport = scroll.viewportSize
                if (viewport <= 0f) return@mutate
                // Scroll only when the focused row leaves the safe area, and then just enough to
                // bring it back in. Every row uses the same margins, so the distance depends only
                // on how far the row is out of view — never on its position inside a Group.
                val target = when {
                    rect.top < scroll.value + topMargin -> rect.top - topMargin
                    rect.bottom > scroll.value + viewport - bottomMargin ->
                        rect.bottom - (viewport - bottomMargin)
                    else -> return@mutate
                }.coerceIn(0f, scroll.maxValue.toFloat()).roundToInt()
                if (target != scroll.value) scroll.animateScrollTo(target)
            }
        } finally {
            pendingRequests--
        }
    }
}
