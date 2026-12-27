package app.orchard.tv.ui.home

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import app.orchard.tv.apps.AppEntry
import app.orchard.tv.apps.TileArt
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import app.orchard.tv.settings.AerialSettings
import app.orchard.tv.settings.FocusStyle
import app.orchard.tv.system.Sounds
import app.orchard.tv.ui.components.isSelect
import app.orchard.tv.ui.components.baked
import app.orchard.tv.ui.components.boxFit
import app.orchard.tv.ui.components.frozen
import app.orchard.tv.ui.components.smoothMask
import app.orchard.tv.ui.components.smoothRectPath
import app.orchard.tv.system.DiagLog
import app.orchard.tv.ui.theme.LocalReducedMotion
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.ui.components.DiagLayers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt

// D-pad remotes give no tilt to follow, so the lift itself has to read from across the room.
internal const val FOCUSED_SCALE = 10f / 9f
private const val PRESSED_SCALE = 28f / 27f

/**
 * A tile's rest bounds grown about their middle to its size when focused: where the launch
 * animation starts, since the focused tile is what the viewer sees.
 */
fun Rect.asFocusedTile(): Rect {
    val dx = width * (FOCUSED_SCALE - 1f) / 2f
    val dy = height * (FOCUSED_SCALE - 1f) / 2f
    return Rect(left - dx, top - dy, right + dx, bottom + dy)
}

/** Half a sine wave, so a back-and-forth eases through each turn. */
private val SineEasing = Easing { t -> (1f - cos(PI * t).toFloat()) / 2f }
internal val TileCorner = 12.dp
private const val RIM_AT_REST = 0.07f

// Focus frame (High Contrast slot, now a borderless glass lens): clear padding around the tile.
private val ShadowBlur = 14.dp
private val ShadowDrop = 12.dp

/**
 * One app on the home screen, drawn the tvOS way: it lifts toward you when focused, a soft light
 * lies across its top edge, its name appears beneath it, and it leans and springs back when you
 * push against the edge of the grid. Adaptive icons keep their two layers, so the logo shifts
 * against its background when the tile leans.
 */
@Composable
fun AppTile(
    app: AppEntry,
    width: Dp,
    height: Dp,
    focusRequester: FocusRequester,
    enabled: Boolean,
    moving: Boolean,
    /** Extra opacity applied inside each drawing layer, without a layer around the whole tile. */
    opacity: () -> Float = { 1f },
    onFocused: () -> Unit,
    /** Focus left this tile (for another tile, the pill, the dots): the sliding lens must leave it. */
    onFocusLost: () -> Unit = {},
    onClick: (Rect?) -> Unit,
    onLongPress: (Rect?) -> Unit,
    modifier: Modifier = Modifier,
    /** Last tile of its row: Right stops here instead of finding the status pill above (#211). */
    rowEnd: Boolean = false,
    /** Down from the last row of the shelf goes to the film dots, not straight into the grid. */
    upFocusRequester: FocusRequester? = null,
    /** False on the glass plate: the top row shows no names there, as on tvOS 26. */
    showName: Boolean = true,
    /** The name sits on the glass plate, which ends just under it: it does not step down past the focus frame. */
    nameOnPlate: Boolean = false,
    /** First row: keep the shadow and frame layers attached, only their alpha changes while focus moves. */
    keepLayers: Boolean = false,
) {
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val localDensity = LocalDensity.current

    var focused by remember { mutableStateOf(false) }
    // Once per tile: a focused one drawn from its artwork before its face was made (issue #654).
    val rawLogged = remember { booleanArrayOf(false) }
    var pressed by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    var longPressJob by remember { mutableStateOf<Job?>(null) }
    var longFired by remember { mutableStateOf(false) }
    var menuPressed by remember { mutableStateOf(false) }
    val click by rememberUpdatedState(onClick)
    val longPress by rememberUpdatedState(onLongPress)

    // Lean (degrees) and push (px) used by the edge nudge.
    val leanY = remember { Animatable(0f) }
    val leanX = remember { Animatable(0f) }
    val push = remember { Animatable(Offset.Zero, Offset.VectorConverter) }

    val scale by animateFloatAsState(
        targetValue = when {
            reduced -> 1f
            pressed -> PRESSED_SCALE
            focused || moving -> FOCUSED_SCALE
            else -> 1f
        },
        // Press answers immediately; focus settles on a spring so rapid D-pad presses retarget
        // smoothly. Critically damped, as Android TV's focus zoom (Leanback, Compose for TV) is: an
        // overshoot reads as a wobble on a lit tile and makes the white frame shimmer.
        animationSpec = if (pressed) tween(110, easing = Motion.EaseOut) else spring(dampingRatio = 1f, stiffness = 720f),
        label = "tile-scale",
    )
    val liftState = animateFloatAsState(
        targetValue = if (focused || moving) 1f else 0f,
        animationSpec = spring(dampingRatio = 1f, stiffness = 760f),
        label = "tile-lift",
    )
    val lift by liftState
    // Borderless glass is now one sliding lens above the whole grid (SlideFocusLens); a tile keeps
    // its own frame only while it is being moved, when that lens is out of the picture.
    val localFrame = AerialSettings.focusStyle == FocusStyle.HighContrast && moving
    val ringState = animateFloatAsState(
        targetValue = if (localFrame) 1f else 0f,
        animationSpec = tween(200, easing = Motion.EaseOut),
        label = "tile-ring",
    )
    val ring by ringState
    // The frame comes on quickly with the zoom and goes off faster still, so moving along a row
    // never shows two frames at once. It grows out from the tile's edge to its place.
    val ringInState = animateFloatAsState(
        targetValue = if (focused || moving) 1f else 0f,
        animationSpec = if (focused || moving) spring(dampingRatio = 1f, stiffness = 1080f) else spring(dampingRatio = 1f, stiffness = 3050f),
        label = "tile-ring-in",
    )
    val ringIn by ringInState
    // Whether the shadow and the frame are there at all changes once per focus move; the values
    // themselves are read only in the layers and draws below. Read in composition, every frame of
    // the springs recomposed the whole tile and threw away its drawing cache.
    val showShadow by remember { derivedStateOf { liftState.value > 0.01f } }
    val showFrame by remember { derivedStateOf { ringState.value > 0.01f && ringInState.value > 0.01f } }
    // The top row's shadow and focus frame stay attached, so a move only changes alpha instead of
    // inserting or removing children on the spring's first frame (which showed as a hitch).
    val keepDockLayers = keepLayers && !reduced && !AerialSettings.lite
    val keepShadow = remember(keepDockLayers) { keepDockLayers && DiagLayers.shows("shadow") }

    // Make the focused-size face ahead of the zoom's midpoint, off the main thread.
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        val wPx = with(localDensity) { width.toPx() }
        val hPx = with(localDensity) { height.toPx() }
        val w = wPx.roundToInt()
        val h = hPx.roundToInt()
        val fw = focusedPx(wPx)
        val fh = focusedPx(hPx)
        val k = fw.toFloat() / w
        val radius = with(localDensity) { TileCorner.toPx() } * k
        val rimWidth = with(localDensity) { 0.5.dp.toPx() } * k
        TileFaces.request(app.art.back, fw, fh, radius, rimWidth)
    }

    // tvOS "jiggle" while the app is being moved.
    val wobble = if (moving && !reduced) {
        rememberInfiniteTransition(label = "jiggle").animateFloat(
            initialValue = -1.3f, targetValue = 1.3f,
            // A sine, not a triangle: linear turned back hard at each end and read as a buzz.
            animationSpec = infiniteRepeatable(tween(130, easing = SineEasing), RepeatMode.Reverse),
            label = "jiggle-angle",
        )
    } else null

    // One small bump back, as tvOS does: at 0.45 damping it swung past rest and rocked once more.
    fun nudge(dx: Float, dy: Float) {
        if (reduced) return
        scope.launch {
            push.animateTo(Offset(dx * 14f, dy * 14f), tween(90, easing = Motion.EaseOut))
            push.animateTo(Offset.Zero, spring(dampingRatio = 0.65f, stiffness = 520f))
        }
        scope.launch {
            leanY.animateTo(dx * 5f, tween(90, easing = Motion.EaseOut))
            leanY.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = 420f))
        }
        scope.launch {
            leanX.animateTo(-dy * 5f, tween(90, easing = Motion.EaseOut))
            leanX.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = 420f))
        }
    }

    Box(modifier.size(width, height)) {
        if ((keepShadow || showShadow) && !AerialSettings.lite && DiagLayers.shows("shadow")) {
            // A lifted tile casts a soft shadow below it, as cards do on tvOS. The system's
            // elevation shadow is too faint to read on a TV; this one is baked, so it costs one
            // image draw while a tile is lifted.
            Canvas(
                Modifier
                    .size(width, height)
                    .graphicsLayer {
                        zoom(scale)
                        rotationY = leanY.value
                        rotationX = leanX.value
                        rotationZ = wobble?.value ?: 0f
                        translationX = push.value.x
                        translationY = push.value.y + ShadowDrop.toPx() * lift
                        cameraDistance = 14f * density
                        alpha = if (showShadow) lift * opacity() else 0f
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            ) {
                val shadow = tileShadow(size.width.roundToInt(), size.height.roundToInt(), TileCorner.toPx(), ShadowBlur.toPx())
                translate(-shadow.ext, -shadow.ext) { drawImage(shadow.image) }
            }
        }
        Box(
            Modifier
                .size(width, height)
                .onGloballyPositioned { bounds = it.boundsInWindow() }
                .graphicsLayer {
                    alpha = opacity()
                    // Fading into the screensaver, without an offscreen buffer per tile: every tile
                    // of both rows fades at once (Xiaomi MiTV-MFTR0 over the aerial film, four
                    // screensaver entries: 49 janky frames with the buffers, 27 without). The logo
                    // over the plate lets a little of it through meanwhile, unseen in a fade that short.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    // Once the focus spring has settled and the face at the focused pixel size is
                    // baked, that face is drawn 1:1 in its own pixels (see drawWithCache) and must
                    // not be zoomed again here: shrinking it into the tile's coordinates and
                    // stretching it back was two GPU resamples, which put stairs on the artwork's
                    // curves and diagonals (2026-12-03). In flight, the rest face still zooms.
                    if (scale < FOCUSED_SCALE - 0.005f) zoom(scale)
                    rotationY = leanY.value
                    rotationX = leanX.value
                    rotationZ = wobble?.value ?: 0f
                    translationX = push.value.x
                    translationY = push.value.y
                    cameraDistance = 14f * density
                    // No hardware clip here: the face carries its own continuous corner, and a
                    // plain rounded-rect clip cuts across that outline at the arc's shoulder,
                    // putting a hard 1px step on the very corner we supersample (2026-12-03).
                }
                .focusRequester(focusRequester)
                .onFocusChanged {
                    if (it.isFocused && !focused) Sounds.focusMoved()
                    focused = it.isFocused
                    if (it.isFocused) onFocused() else {
                        onFocusLost()
                        pressed = false
                        longPressJob?.cancel()
                    }
                }
                .onKeyEvent { e ->
                    val code = e.nativeKeyEvent.keyCode
                    val down = e.type == KeyEventType.KeyDown
                    val dir = when (code) {
                        NativeKeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
                        NativeKeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
                        NativeKeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
                        NativeKeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
                        else -> null
                    }
                    if (dir != null) {
                        // A held key repeats: the wall is told once, on the first press, or the tile
                        // stayed pushed and leaning and the limit sound ran on while the key was held.
                        if (down && !focusManager.moveFocus(dir) && e.nativeKeyEvent.repeatCount == 0) {
                            Sounds.limit()
                            when (dir) {
                                FocusDirection.Left -> nudge(-1f, 0f)
                                FocusDirection.Right -> nudge(1f, 0f)
                                FocusDirection.Up -> nudge(0f, -1f)
                                else -> nudge(0f, 1f)
                            }
                        }
                        return@onKeyEvent true
                    }
                    // The Menu key opens the same menu: old remotes (Phicomm boxes) rarely report a
                    // held OK as held (issue #28). On key-up, and only for a press that began on
                    // this tile, so no release is left over to choose the menu's first row.
                    if (e.nativeKeyEvent.keyCode == NativeKeyEvent.KEYCODE_MENU) {
                        if (down && e.nativeKeyEvent.repeatCount == 0) menuPressed = true
                        else if (e.type == KeyEventType.KeyUp && menuPressed) {
                            menuPressed = false
                            Sounds.select()
                            onLongPress(bounds)
                        }
                        return@onKeyEvent true
                    }
                    if (!e.isSelect()) return@onKeyEvent false
                    if (down) {
                        if (e.nativeKeyEvent.repeatCount > 0 && pressed && !longFired) {
                            // Remotes that auto-repeat a held key report the long press themselves.
                            longPressJob?.cancel()
                            longFired = true
                            pressed = false
                            Sounds.select()
                            onLongPress(bounds)
                        } else if (e.nativeKeyEvent.repeatCount == 0) {
                            pressed = true
                            longFired = false
                            longPressJob?.cancel()
                            longPressJob = scope.launch {
                                delay(550)
                                if (pressed) {
                                    longFired = true
                                    pressed = false
                                    Sounds.select()
                                    onLongPress(bounds)
                                }
                            }
                        }
                    } else if (e.type == KeyEventType.KeyUp) {
                        longPressJob?.cancel()
                        if (pressed && !longFired) {
                            Sounds.select()
                            onClick(bounds)
                        }
                        pressed = false
                    }
                    true
                }
                // Touch (issue #60): a tap opens the app and a long press opens its menu, both
                // focusing the tile first. The lift that ends a long press belongs to this tile's
                // gesture, so it cannot choose the menu's first row. A drag that scrolls the grid
                // cancels both.
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            tryAwaitRelease()
                            pressed = false
                        },
                        onTap = {
                            runCatching { focusRequester.requestFocus() }
                            Sounds.select()
                            click(bounds)
                        },
                        onLongPress = {
                            pressed = false
                            runCatching { focusRequester.requestFocus() }
                            Sounds.select()
                            longPress(bounds)
                        },
                    )
                }
                .focusProperties {
                    if (rowEnd) right = FocusRequester.Cancel
                    if (upFocusRequester != null) up = upFocusRequester
                }
                .focusable(enabled),
        ) {
            Spacer(Modifier.fillMaxSize().drawWithCache {
                val art = app.art
                val w = size.width.roundToInt()
                val h = size.height.roundToInt()
                val full = IntSize(w, h)
                // The plate is a picture made once: the artwork cut to the continuous outline with
                // its rim, so a tile is one image draw, as before. Cut on the GPU (a path, or masks
                // sampled with the artwork) it took the Xiaomi MFTR0 from 11ms to 15-72ms a frame.
                // There are two, each shown pixel for pixel: one at rest size, and one at the focused
                // size, made the first time the tile is focused. With only the rest one, the focus
                // zoom stretched it and banners read soft (issue #307); with only the focused one,
                // tiles at rest were shrunk and lost a little.
                val fw = focusedPx(size.width)
                val fh = focusedPx(size.height)
                // Made in the background (TileFaces.prepare). Never rasterize from onDraw: waiting
                // for a face subscribes only this tile's artwork, so one finished face does not
                // invalidate the drawing cache of every other tile on Home.
                TileFaces.forDrawing(art.back, w, h)
                TileFaces.forDrawing(art.back, fw, fh)
                fun face(fw: Int, fh: Int): ImageBitmap? = TileFaces.ready(art.back, fw, fh)
                val shape = BitmapShader(smoothMask(w, h, TileCorner.toPx()), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    .apply { setLocalMatrix(Matrix().apply { setScale(size.width / w, size.height / h) }) }
                val rim = tileRim(w, h, TileCorner.toPx(), 0.5.dp.toPx())
                // The sheen's shaders are built once per tile size, not on every animation frame;
                // the lean only moves a reusable matrix (a fresh RadialGradient per frame was a
                // native allocation on the main thread throughout the zoom).
                val glint = RadialGradient(
                    size.width * 0.3f, -size.height * 0.25f, size.width * 0.75f,
                    Color.White.copy(alpha = 0.28f).toArgb(), Color.Transparent.toArgb(), Shader.TileMode.CLAMP,
                )
                val glintMatrix = Matrix()
                val glintBrush = ShaderBrush(ComposeShader(glint, shape, PorterDuff.Mode.DST_IN))

                /** Plate and logo in [pw]×[ph] face pixels, drawn once per frame. */
                fun DrawScope.paint(pw: Int, ph: Int, lite: Boolean) {
                    val made = face(pw, ph)
                    if (made != null) drawImage(made)
                    else {
                        // Cut to the outline here too, not only by the layer: Redmi X50 (MiTV-NSOP0,
                        // Novatek, Android 9) showed the focused tile square-cornered as Back
                        // started the screensaver (issue #654). Only until the face is made.
                        if (!rawLogged[0] && (focused || lift > 0.01f)) { rawLogged[0] = true; DiagLog.i("tile ${app.label} drawn before its face, ${pw}x$ph") }
                        clipPath(smoothRectPath(Rect(0f, 0f, pw.toFloat(), ph.toFloat()), TileCorner.toPx() * pw / size.width)) {
                            drawImage(art.back, dstSize = IntSize(pw, ph), filterQuality = FilterQuality.Medium)
                        }
                    }
                    art.fore?.let { fore ->
                        val at = art.foreAt
                        // Parallax: the logo travels further than the plate when the tile leans.
                        val px = if (lite) 0f else leanY.value / 7f * pw * 0.035f
                        val py = if (lite) 0f else -leanX.value / 7f * ph * 0.035f
                        drawImage(
                            fore,
                            dstOffset = IntOffset((at.left * pw + px).roundToInt(), (at.top * ph + py).roundToInt()),
                            dstSize = IntSize((at.width * pw).roundToInt(), (at.height * ph).roundToInt()),
                            filterQuality = FilterQuality.Medium,
                        )
                    }
                }

                onDrawBehind {
                    // Switch to the focused-size face at the midpoint of the zoom, as the spring
                    // passes it, instead of only once settled: the blurred rest face stretched by
                    // the full zoom for the whole trip read as a sudden pop when it changed at the
                    // very end. The layer still zooms continuously throughout, so the picture never
                    // jumps; once settled, the zoom stops and the face is drawn 1:1 on screen pixels
                    // (issue #307; 2026-12-03).
                    val settled = scale >= FOCUSED_SCALE - 0.005f
                    val lifted = scale > (1f + FOCUSED_SCALE) / 2f
                    if (lifted || settled) {
                        // If the focused face is not made yet, start it now in the background;
                        // this draw falls back to the rest face until it arrives.
                        if (face(fw, fh) == null) {
                            val k = fw.toFloat() / w
                            TileFaces.request(art.back, fw, fh, TileCorner.toPx() * k, 0.5.dp.toPx() * k)
                        }
                    }
                    val ready = if (lifted || settled) face(fw, fh) else null
                    val useFocused = settled || ready != null
                    val pw = if (useFocused) fw else w
                    val ph = if (useFocused) fh else h
                    // Lite: no sheen (a shader per frame) and no parallax on the focused tile.
                    val lite = AerialSettings.lite
                    if (settled) {
                        // Centre the bigger face on the tile it replaces, so switching from the
                        // zoomed rest face does not jump the picture by (fw - w)/2 pixels.
                        translate(((w - pw) / 2).toFloat(), ((h - ph) / 2).toFloat()) { paint(pw, ph, lite) }
                    } else {
                        scale(size.width / pw, size.height / ph, pivot = Offset.Zero) { paint(pw, ph, lite) }
                    }
                    if (lift > 0.01f) {
                        // These overlays are baked at the tile's rest size and follow the layer's
                        // zoom. Only once settled (zoom off) do they grow to the focused face's
                        // size and shift by the same centring offset as the face (2026-12-03).
                        val scaled = settled
                        val shiftX = if (scaled) ((w - pw) / 2).toFloat() else 0f
                        val shiftY = if (scaled) ((h - ph) / 2).toFloat() else 0f
                        val ow = if (scaled) pw else w
                        val oh = if (scaled) ph else h
                        translate(shiftX, shiftY) {
                            scale(ow.toFloat() / w, oh.toFloat() / h, pivot = Offset.Zero) {
                                if (!lite) {
                                    // Light from above: a soft sheen across the top, brighter where the tile leans toward it.
                                    glintMatrix.setTranslate(leanY.value / 7f * size.width * 0.25f, 0f)
                                    glint.setLocalMatrix(glintMatrix)
                                    drawRect(glintBrush, alpha = lift, blendMode = BlendMode.Screen)
                                }
                                // A focused tile's rim catches a little more light.
                                drawImage(rim, dstSize = full, alpha = 0.08f * lift)
                            }
                        }
                    }
                }
            })
        }

        if (showFrame) {
            // The frame sits outside the tile, so it is drawn on its own unclipped layer that moves
            // exactly as the tile does: same lift, lean, push and jiggle.
            Canvas(
                Modifier
                    .size(width, height)
                    .graphicsLayer {
                        // Same 1:1 settled rule as the tile's face (see the face's layer above): once
                        // the focus spring settles the frame is baked at focused pixel size, so a
                        // second GPU zoom here would resample its thin white arcs into stairs. In
                        // flight the rest-size frame still zooms with the tile (2026-12-10).
                        if (scale < FOCUSED_SCALE - 0.005f) zoom(scale)
                        rotationY = leanY.value
                        rotationX = leanX.value
                        rotationZ = wobble?.value ?: 0f
                        translationX = push.value.x
                        translationY = push.value.y
                        cameraDistance = 14f * density
                        alpha = if (showFrame) ring * ringIn * opacity() else 0f
                        // No offscreen buffer while fading: it would be only tile-sized and clip the
                        // frame down to the four corner arcs that reach inside the tile's bounds.
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
            ) {
                // Bake at the settled tile's native pixel size, as the face does, so each baked
                // sub-sample lands on one screen pixel. In flight use the rest size; the layer's
                // zoom covers the difference until the spring settles.
                val w = size.width.roundToInt()
                val h = size.height.roundToInt()
                val settled = scale >= FOCUSED_SCALE - 0.005f
                val pw = if (settled) focusedPx(size.width) else w
                val ph = if (settled) focusedPx(size.height) else h
                val k = pw.toFloat() / w
                val frame = glassFrame(pw, ph, TileCorner.toPx() * k, 1.dp.toPx() * k)
                val e = frame.ext
                // When the layer stops zooming, centre the bigger frame on the tile it replaces,
                // exactly as the face does, or every drawn pixel sits half a tile off.
                val cx = if (settled) (w - pw) / 2f else 0f
                val cy = if (settled) (h - ph) / 2f else 0f
                translate(cx - e, cy - e) { drawImage(frame.image) }
            }
        }

        if (showName && DiagLayers.shows("names")) BasicText(
            text = app.label,
            style = Type.Headline.copy(
                textAlign = TextAlign.Center,
                // Names sit on the wallpaper; a soft shadow keeps them readable over bright photos.
                shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 8f),
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = height + 10.dp)
                .requiredSize(width + 36.dp, 24.dp)
                .graphicsLayer {
                    // Only the focused app shows its name. With every name shown, the others stay a
                    // little dimmer than the focused one.
                    alpha = (if (AerialSettings.showAllNames) 0.7f + 0.3f * lift else lift) * opacity()
                    // Keep the shadow outside the text bounds when the name is dimmed or fading.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    // Sits just under the lifted tile, and rises into place as it appears.
                    translationY = height.toPx() * (scale - 1f) / 2f - (1f - lift) * 6.dp.toPx()
                },
        )
    }
}


/**
 * The tile at rest: [back] cut to the continuous outline, with a hairline rim as on tvOS icons so
 * dark artwork still reads against black.
 */
/**
 * A side of the focused tile in pixels: [FOCUSED_SCALE] times [px], rounded to a whole pixel so
 * the face lands exactly on the screen's pixels. With 144×81 dp (288×162 px) tiles and the 10/9
 * zoom, both ends are exact 16:9 integer pixels (288×162 → 320×180), so the settled face is
 * drawn 1:1 with uniform scale and no subpixel resampling; each side grows by a whole 16/9 px.
 */
private fun focusedPx(px: Float): Int = (px * FOCUSED_SCALE).roundToInt()

/** The tile's zoom for [scale], per axis, so that at [FOCUSED_SCALE] each side is exactly [focusedPx]. */
private fun GraphicsLayerScope.zoom(scale: Float) {
    val t = (scale - 1f) / (FOCUSED_SCALE - 1f)
    scaleX = 1f + t * (focusedPx(size.width) / size.width - 1f)
    scaleY = 1f + t * (focusedPx(size.height) / size.height - 1f)
}

/**
 * Tile faces by artwork and pixel size. A face is a path drawn with anti-aliasing on the CPU: made
 * on a tile's first draw, the whole grid's took the main thread about 120 ms in the frame the tiles
 * first appear on a cold start (Xiaomi MiTV-MFTR0, release build; more on slower TVs). Home makes
 * them on background threads before it shows the tiles ([prepare]); a tile only draws them.
 * Kept while the artwork is: AppCatalog keeps that as long as the app is installed and unchanged.
 */
object TileFaces {
    private data class FaceKey(val owner: Long, val size: Long)
    private val owners = java.util.WeakHashMap<ImageBitmap, Long>()
    private var serial = 0L
    private val made = LinkedHashMap<FaceKey, ImageBitmap>(32, 0.75f, true)
    private var bytes = 0L
    // Rest faces (the ones every tile shows) are kept; focused faces, about 250 KB each, share the
    // rest of the budget and go first, so walking the grid never pushes a tile's rest face out.
    private const val MAX_BYTES = 14L * 1024 * 1024
    private const val MAX_REST_BYTES = 9L * 1024 * 1024
    /** Only tiles missing a face subscribe; one finished face must not re-record every other tile. */
    private val waiting = java.util.WeakHashMap<ImageBitmap, MutableState<Boolean>>()
    /** Background jobs asked for by a tile at focus time, deduplicated per face. */
    private val requesting = HashSet<FaceKey>()
    private val workers = java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
        Thread(r, "tile-face").apply { isDaemon = true }
    }

    /** The size [prepare] last made the faces at rest, packed as in [FaceKey.size]. */
    @Volatile private var restKey = 0L

    /**
     * Drops the faces at any other size than at rest (the focused ones, about 250 KB each): a tile
     * makes its own again when it is next focused. For the system's low-memory signals.
     */
    fun trimMemory() = synchronized(made) {
        val keep = restKey
        made.keys.retainAll { it.size == keep }
        bytes = made.values.sumOf { it.width.toLong() * it.height * 4 }
        synchronized(waiting) { waiting.clear() }
        synchronized(made) { requesting.clear() }
    }

    private fun key(back: ImageBitmap, w: Int, h: Int): FaceKey? =
        owners[back]?.let { FaceKey(it, (w.toLong() shl 32) or h.toLong()) }

    fun ready(back: ImageBitmap, w: Int, h: Int): ImageBitmap? =
        synchronized(made) { key(back, w, h)?.let { made[it] } }

    /** Read while recording the tile's drawing cache: subscribe only this artwork's completion. */
    fun forDrawing(back: ImageBitmap, w: Int, h: Int): ImageBitmap? {
        val hit = ready(back, w, h)
        if (hit != null) return hit
        val state = synchronized(waiting) { waiting.getOrPut(back) { mutableStateOf(false) } }
        state.value
        return null
    }

    /** Makes a face off the main thread if it is missing; a no-op while one is already queued. */
    fun request(back: ImageBitmap, w: Int, h: Int, radius: Float, rimWidth: Float) {
        if (w <= 0 || h <= 0) return
        val fk = synchronized(made) {
            val owner = owners.getOrPut(back) { ++serial }
            val k = FaceKey(owner, (w.toLong() shl 32) or h.toLong())
            if (made.containsKey(k) || !requesting.add(k)) return
            k
        }
        runCatching {
            workers.execute {
                try { face(back, w, h, radius, rimWidth) } finally { synchronized(made) { requesting.remove(fk) } }
            }
        }.onFailure { synchronized(made) { requesting.remove(fk) } }
    }

    fun face(back: ImageBitmap, w: Int, h: Int, radius: Float, rimWidth: Float): ImageBitmap {
        val size = (w.toLong() shl 32) or h.toLong()
        val owner = synchronized(made) { owners.getOrPut(back) { ++serial } }
        val fk = FaceKey(owner, size)
        synchronized(made) { made[fk] }?.let { return it }
        // Serialize workers for this one image; readers never wait for drawing.
        return synchronized(back) {
            synchronized(made) { made[fk] }?.let { return@synchronized it }
            val face = tileFace(back, w, h, radius, rimWidth)
            val cost = face.width.toLong() * face.height * 4
            val pending = synchronized(made) {
                if (cost > MAX_BYTES) {
                    synchronized(waiting) { waiting.remove(back) }
                } else {
                    made[fk] = face
                    bytes += cost
                    val keep = restKey
                    // Evict in two passes: focused faces first (never letting rest faces go while a
                    // focused one still can), then rest faces oldest first if they alone overflow.
                    var itr = made.entries.iterator()
                    while (bytes > MAX_BYTES && itr.hasNext()) {
                        val e = itr.next()
                        if (e.key.size == keep) continue
                        bytes -= e.value.width.toLong() * e.value.height * 4
                        itr.remove()
                    }
                    var rest = 0L
                    for (e in made) if (e.key.size == keep) rest += e.value.width.toLong() * e.value.height * 4
                    itr = made.entries.iterator()
                    while (rest > MAX_REST_BYTES && itr.hasNext()) {
                        val e = itr.next()
                        if (e.key.size != keep) continue
                        val c = e.value.width.toLong() * e.value.height * 4
                        bytes -= c
                        rest -= c
                        itr.remove()
                    }
                    synchronized(waiting) { waiting.remove(back) }
                }
            }
            // Publish in a fresh snapshot so a waiter created in the same global snapshot sees it.
            if (pending != null) Snapshot.withMutableSnapshot { pending.value = true }
            face
        }
    }

    /**
     * Makes the faces of [arts] at rest on a screen [screenW] px wide at [density], as AppTile will
     * draw them, several at a time; with [focused], the focused faces instead. Off the main thread.
     * Sizes worked out exactly as AppTile's: a face of another size is simply made there.
     */
    suspend fun prepare(arts: List<TileArt>, screenW: Int, density: Float, focused: Boolean = false) = coroutineScope {
        val tileW = restTileWidth((screenW / density).dp, AerialSettings.homeColumns).value * density
        val tileH = tileW * 9f / 16f
        val w = tileW.roundToInt()
        val h = tileH.roundToInt()
        val fw = if (focused) focusedPx(tileW) else w
        val fh = if (focused) focusedPx(tileH) else h
        val radius = TileCorner.value * density * fw / w
        val rim = 0.5f * density * fw / w
        if (!focused) {
            val key = (w.toLong() shl 32) or h.toLong()
            // Another number of apps a row: the faces at the old size go, focused ones too.
            val resized = restKey != 0L && restKey != key
            restKey = key
            if (resized) trimMemory()
        }
        val todo = arts.distinctBy { System.identityHashCode(it.back) }.filter { ready(it.back, fw, fh) == null }
        if (todo.isEmpty()) return@coroutineScope
        // A few at a time, so the tiles appear in order (and Home's first frames keep a core).
        for (batch in todo.chunked(BATCH)) {
            batch.map { art -> async { runCatching { face(art.back, fw, fh, radius, rim) } } }.awaitAll()
        }
    }

    private const val BATCH = 5
}

/**
 * The face is baked once at [FACE_SS] times the screen size, then area-averaged down. The plate's
 * continuous corner is a Path with only one pixel of AA when drawn 1:1; at 2x, four sub-samples
 * per screen pixel turn that step into a smooth ramp, the same fix web80 applied to the artwork's
 * curves and diagonals (2026-12-03). Nothing extra is drawn per frame: the tile still uploads one
 * image.
 */
private const val FACE_SS = 2

private fun tileFace(back: ImageBitmap, w: Int, h: Int, radius: Float, rimWidth: Float): ImageBitmap {
    val src = back.asAndroidBitmap()
    val sw = w * FACE_SS
    val sh = h * FACE_SS
    // Area-average the artwork to the supersampled canvas first: a 2x BitmapShader scale would
    // again read only 2x2 source pixels and put the stairs back into the icon's curves.
    val fitted = boxFit(src, sw, sh)
    val rim = tileRim(sw, sh, radius * FACE_SS, rimWidth * FACE_SS, RIM_AT_REST)
    val big = createBitmap(sw, sh)
    android.graphics.Canvas(big).apply {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(fitted, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        drawPath(smoothRectPath(Rect(0f, 0f, sw.toFloat(), sh.toFloat()), radius * FACE_SS).asAndroidPath(), fill)
        drawBitmap(rim.asAndroidBitmap(), 0f, 0f, null)
    }
    fitted.recycle()
    // Fold the four sub-samples into each screen pixel. Premultiplied inside boxFit so the
    // semi-transparent edge of the corner keeps its colour instead of turning dark.
    val out = boxFit(big, w, h)
    big.recycle()
    return out.frozen().asImageBitmap()
}

/** The tile's rim: a hairline just inside its continuous outline, white at [alpha] on clear. */
private fun tileRim(w: Int, h: Int, radius: Float, width: Float, alpha: Float = 1f): ImageBitmap = baked(listOf("tile-rim", w, h, radius, width, alpha)) {
    val bitmap = createBitmap(w, h)
    android.graphics.Canvas(bitmap).apply {
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.White.copy(alpha = alpha).toArgb() }
        drawPath(smoothRectPath(Rect(0f, 0f, w.toFloat(), h.toFloat()), radius).asAndroidPath(), white)
        val inner = smoothRectPath(Rect(width, width, w - width, h - width), radius - width).asAndroidPath()
        drawPath(inner, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
    }
    bitmap.frozen().asImageBitmap()
}

/** A tile's shadow, soft black under its continuous outline; [ext] px of it lie outside the tile on each side. */
private class TileShadow(val image: ImageBitmap, val ext: Float)

private fun tileShadow(w: Int, h: Int, corner: Float, blur: Float): TileShadow = baked(listOf("shadow", w, h, corner, blur)) {
    val ext = ceil(blur * 1.5f)
    val bitmap = createBitmap(w + 2 * ext.toInt(), h + 2 * ext.toInt())
    android.graphics.Canvas(bitmap).apply {
        translate(ext, ext)
        drawPath(
            smoothRectPath(Rect(0f, 0f, w.toFloat(), h.toFloat()), corner).asAndroidPath(),
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                // Half of what it was (0.7): the owner asked for a lighter shadow under the
                // lifted tile (2026-11-06); the blur keeps it soft at the lower alpha.
                color = Color.Black.copy(alpha = 0.35f).toArgb()
                maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            },
        )
    }
    TileShadow(bitmap.frozen().asImageBitmap(), ext)
}

/** The borderless glass focus lens; [ext] px of clear padding lie outside the tile on each side. */
internal class GlassFrame(val image: ImageBitmap, val ext: Float)

/**
 * Clear glass over the tile itself, no frame around it: a faint diagonal sheen across the face,
 * two fine edge lights (a soft dark line under a white one) that pick out the continuous outline
 * on both dark and bright wallpapers. Baked at [FACE_SS] and averaged down so the arcs stay smooth.
 */
internal fun glassFrame(w: Int, h: Int, corner: Float, dp: Float): GlassFrame =
    baked(listOf("glass", w, h, corner, dp)) {
        val ext = ceil(8f * dp).toInt()
        val bw = w + 2 * ext
        val bh = h + 2 * ext
        val ss = FACE_SS
        val big = createBitmap(bw * ss, bh * ss)
        val canvas = android.graphics.Canvas(big).apply {
            scale(ss.toFloat(), ss.toFloat())
            translate(ext.toFloat(), ext.toFloat())
        }
        val edge = smoothRectPath(Rect(-0.25f * dp, -0.25f * dp, w + 0.25f * dp, h + 0.25f * dp), (corner + 0.25f * dp).coerceAtLeast(0f)).asAndroidPath()
        // Glass sheen: brighter where light enters at the top left, a touch again at the far corner.
        canvas.drawPath(edge, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w * 0.10f, h.toFloat(),
                intArrayOf(0x48ffffff, 0x00ffffff, 0x00ffffff, 0x1cffffff),
                floatArrayOf(0f, 0.32f, 0.76f, 1f),
                Shader.TileMode.CLAMP,
            )
        })
        fun stroke(widthDp: Float, color: Int = 0, shader: Shader? = null) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = widthDp * dp
                if (shader != null) this.shader = shader else this.color = color
            }
            canvas.drawPath(edge, p)
        }
        // A soft dark line under the highlight keeps the glass edge legible over bright sky.
        stroke(3.25f, 0x80000000.toInt())
        stroke(1.75f, shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(-1, 0xb0ffffff.toInt(), 0x60ffffff, 0xb0ffffff.toInt(), -1),
            null, Shader.TileMode.CLAMP,
        ))
        val small = boxFit(big, bw, bh)
        big.recycle()
        GlassFrame(small.frozen().asImageBitmap(), ext.toFloat())
    }

/**
 * Just the glass sheen, with no edge lines: Standard's sliding highlight, laid over the tile as it
 * grows. Same diagonal light as the glass lens, baked alone so no border shows on the tile.
 */
internal fun glassSheen(w: Int, h: Int, corner: Float): ImageBitmap =
    baked(listOf("glass-sheen", w, h, corner)) {
        val ss = FACE_SS
        val big = createBitmap(w * ss, h * ss)
        val canvas = android.graphics.Canvas(big).apply { scale(ss.toFloat(), ss.toFloat()) }
        val edge = smoothRectPath(Rect(0f, 0f, w.toFloat(), h.toFloat()), corner).asAndroidPath()
        canvas.drawPath(edge, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w * 0.10f, h.toFloat(),
                intArrayOf(0x48ffffff, 0x00ffffff, 0x00ffffff, 0x1cffffff),
                floatArrayOf(0f, 0.32f, 0.76f, 1f),
                Shader.TileMode.CLAMP,
            )
        })
        val small = boxFit(big, w, h)
        big.recycle()
        small.frozen().asImageBitmap()
    }

/**
 * The light fill under Standard's moving sheen: a faint wash inside the rounded outline, so the
 * highlight reads as one complete pane of glass sliding along, not just a streak of light.
 */
internal fun glassFill(w: Int, h: Int, corner: Float): ImageBitmap =
    baked(listOf("glass-fill", w, h, corner)) {
        val ss = FACE_SS
        val big = createBitmap(w * ss, h * ss)
        val canvas = android.graphics.Canvas(big).apply { scale(ss.toFloat(), ss.toFloat()) }
        val edge = smoothRectPath(Rect(0f, 0f, w.toFloat(), h.toFloat()), corner).asAndroidPath()
        canvas.drawPath(edge, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(0x2cffffff, 0x16ffffff), null, Shader.TileMode.CLAMP,
            )
        })
        val small = boxFit(big, w, h)
        big.recycle()
        small.frozen().asImageBitmap()
    }

/** One moving specular sweep, its mask and gradients built once per tile size. */
internal class GlassSweep(val w: Int, val h: Int, radius: Float) {
    private val shift = Matrix()
    private val sweep = android.graphics.LinearGradient(
        0f, 0f, w * 0.43f, h * 0.18f,
        intArrayOf(0x00ffffff, 0x50ffffff, 0x00ffffff), null, Shader.TileMode.CLAMP,
    )
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = ComposeShader(sweep, BitmapShader(smoothMask(w, h, radius), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP), PorterDuff.Mode.DST_IN)
    }
    fun move(progress: Float) {
        shift.setTranslate(w * (1.6f * (1f - progress) - 0.53f), 0f)
        sweep.setLocalMatrix(shift)
    }
}
