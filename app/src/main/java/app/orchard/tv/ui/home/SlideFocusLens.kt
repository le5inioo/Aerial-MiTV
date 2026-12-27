package app.orchard.tv.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.orchard.tv.settings.FocusStyle
import app.orchard.tv.ui.theme.Motion
import kotlin.math.roundToInt

/** How strongly Standard's moving glass is laid over / behind the tile: a light touch, no edge, no sweep. */
private const val SHEEN_ALPHA = 0.75f

/**
 * Standard's lower layer: the light glass fill at the focused tile's size, drawn *behind* the
 * tiles (before them in the grid's Box). It glides from slot to slot at full strength; the tiles
 * cover it as it passes, so it is seen through the gaps between them and around their edges, and
 * once at rest sits wholly under the focused tile and disappears on its own — no fade needed.
 */
@Composable
internal fun SlideFocusFill(
    index: Int,
    slotX: Dp,
    slotY: Dp,
    tileW: Dp,
    tileH: Dp,
    row: Int,
    shelfRows: Int,
    lift: () -> Float,
    fade: () -> Float,
    reduced: Boolean,
) {
    val density = LocalDensity.current
    val scale = if (reduced) 1f else FOCUSED_SCALE
    val frameW = tileW * scale
    val frameH = tileH * scale
    val target = with(density) {
        val tw = tileW.toPx()
        val th = tileH.toPx()
        IntOffset(
            (slotX.toPx() - tw * (scale - 1f) / 2f).roundToInt(),
            (slotY.toPx() - th * (scale - 1f) / 2f).roundToInt(),
        )
    }
    val position = animateIntOffsetAsState(
        targetValue = target,
        animationSpec = if (reduced) snap() else spring(
            dampingRatio = 1f,
            stiffness = if (row < shelfRows) 720f else 460f,
        ),
        label = "slide-fill",
    )
    val wPx = with(density) { frameW.roundToPx() }.coerceAtLeast(1)
    val hPx = with(density) { frameH.roundToPx() }.coerceAtLeast(1)
    val radiusPx = with(density) { TileCorner.toPx() } * scale

    Canvas(
        Modifier
            .size(frameW, frameH)
            .graphicsLayer {
                translationX = position.value.x.toFloat()
                translationY = position.value.y.toFloat() - lift()
                alpha = (1f - fade()).coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) {
        // Inset a hair so a sub-pixel difference between the tile's zoom and this pane can never
        // leave a bright fillet along the settled tile's edge.
        val inset = if (wPx > 4 && hPx > 4) 1 else 0
        drawImage(
            glassFill(wPx, hPx, radiusPx),
            dstOffset = IntOffset(inset, inset),
            dstSize = IntSize(wPx - 2 * inset, hPx - 2 * inset),
            alpha = SHEEN_ALPHA,
        )
    }
}

/**
 * The sliding focus lens, one for the whole grid: a single glass pane, already at the focused
 * tile's size, that glides from slot to slot as focus moves instead of each tile fading its own
 * frame in and out. Drawn above the tiles (same content offset as they use), so the glide bridges
 * the gap between the shrinking tile and the growing one.
 *
 * For Standard only the sheen is drawn here: it stays on the focused tile and fades in where
 * focus landed, while its fill glides underneath the tiles (see [SlideFocusFill]).
 */
@Composable
internal fun SlideFocusLens(
    style: FocusStyle,
    index: Int,
    slotX: Dp,
    slotY: Dp,
    tileW: Dp,
    tileH: Dp,
    row: Int,
    shelfRows: Int,
    lift: () -> Float,
    fade: () -> Float,
    reduced: Boolean,
) {
    val density = LocalDensity.current
    val high = style == FocusStyle.HighContrast
    val scale = if (reduced) 1f else FOCUSED_SCALE
    val frameW = tileW * scale
    val frameH = tileH * scale
    // The tile is centred on its slot; so is the bigger lens over it.
    val target = with(density) {
        val tw = tileW.toPx()
        val th = tileH.toPx()
        IntOffset(
            (slotX.toPx() - tw * (scale - 1f) / 2f).roundToInt(),
            (slotY.toPx() - th * (scale - 1f) / 2f).roundToInt(),
        )
    }
    val wPx = with(density) { frameW.roundToPx() }.coerceAtLeast(1)
    val hPx = with(density) { frameH.roundToPx() }.coerceAtLeast(1)
    val radiusPx = with(density) { TileCorner.toPx() } * scale
    val dpPx = with(density) { 1.dp.toPx() } * scale

    if (high) {
        val position = animateIntOffsetAsState(
            targetValue = target,
            animationSpec = if (reduced) snap() else spring(
                dampingRatio = 1f,
                stiffness = if (row < shelfRows) 720f else 460f,
            ),
            label = "slide-lens",
        )
        // One specular sweep on the gliding lens per focus move (borderless glass only).
        val gleam = remember { Animatable(0f) }
        LaunchedEffect(index, reduced) {
            if (!reduced) {
                gleam.snapTo(1f)
                gleam.animateTo(0f, tween(300, easing = Motion.EaseOut))
            } else gleam.snapTo(0f)
        }
        val sweep = remember(wPx, hPx, radiusPx) { GlassSweep(wPx, hPx, radiusPx) }
        Canvas(
            Modifier
                .size(frameW, frameH)
                .graphicsLayer {
                    translationX = position.value.x.toFloat()
                    translationY = position.value.y.toFloat() - lift()
                    alpha = (1f - fade()).coerceIn(0f, 1f)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
        ) {
            val frame = glassFrame(wPx, hPx, radiusPx, dpPx)
            val e = frame.ext
            translate(-e, -e) { drawImage(frame.image) }
            val g = gleam.value
            if (g > 0.001f) {
                sweep.move(g)
                drawIntoCanvas { c ->
                    c.nativeCanvas.drawRect(0f, 0f, wPx.toFloat(), hPx.toFloat(), sweep.paint)
                }
            }
        }
    } else {
        // Standard, upper layer: the sheen stays on the focused tile and does not travel; it
        // fades in where focus landed, so the highlight belongs to the app rather than the slide.
        val sheenIn = remember { Animatable(1f) }
        LaunchedEffect(index, reduced) {
            if (reduced) sheenIn.snapTo(1f)
            else {
                sheenIn.snapTo(0f)
                sheenIn.animateTo(1f, tween(140, easing = Motion.EaseOut))
            }
        }
        Canvas(
            Modifier
                .size(frameW, frameH)
                .graphicsLayer {
                    translationX = target.x.toFloat()
                    translationY = target.y.toFloat() - lift()
                    alpha = ((1f - fade()) * sheenIn.value).coerceIn(0f, 1f)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
        ) {
            drawImage(glassSheen(wPx, hPx, radiusPx), alpha = SHEEN_ALPHA)
        }
    }
}
