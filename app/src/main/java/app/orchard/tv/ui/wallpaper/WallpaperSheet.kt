package app.orchard.tv.ui.wallpaper

import android.os.Build
import android.view.KeyEvent as NativeKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.orchard.tv.R
import app.orchard.tv.guard.GuardSetup
import app.orchard.tv.settings.AerialSettings
import app.orchard.tv.settings.ClockHours
import app.orchard.tv.settings.Restricted
import app.orchard.tv.settings.RestrictedKind
import app.orchard.tv.settings.FocusStyle
import app.orchard.tv.settings.UiSounds
import app.orchard.tv.settings.Effects
import app.orchard.tv.system.Sounds
import app.orchard.tv.system.SystemProbe
import app.orchard.tv.ui.home.SwapHint
import app.orchard.tv.ui.components.Pressable
import app.orchard.tv.ui.components.consumeTaps
import app.orchard.tv.ui.components.dismissOnTap
import app.orchard.tv.ui.components.liquidGlass
import app.orchard.tv.ui.components.smoothBackground
import app.orchard.tv.ui.components.smoothBorder
import app.orchard.tv.ui.components.smoothCut
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Palette
import app.orchard.tv.ui.theme.panelText
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.wallpaper.PhoneServer
import app.orchard.tv.wallpaper.Emby
import app.orchard.tv.wallpaper.AerialFormats
import app.orchard.tv.wallpaper.AerialQuality
import app.orchard.tv.wallpaper.AerialStream
import app.orchard.tv.wallpaper.ScreensaverMode
import app.orchard.tv.system.SystemScreensaver
import app.orchard.tv.wallpaper.Wallpaper
import app.orchard.tv.wallpaper.WallpaperKind
import app.orchard.tv.wallpaper.Wallpapers
import app.orchard.tv.wallpaper.WebHost
import app.orchard.tv.weather.Weather
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.util.Locale
import androidx.compose.ui.geometry.Size

/**
 * Wallpaper and screensaver, chosen on the TV. A sheet rises from the bottom and leaves the top of
 * the screen showing Home, so a new wallpaper can be seen the moment it is chosen. A QR code on the
 * right opens the same settings on a phone, where sending photos is easy.
 */
@Composable
fun WallpaperSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    hiddenCount: Int,
    /**
     * The tiles of Home's first row (package name, label), in the order Home shows them: "Each App"
     * gives each a picture, by its place there — at most [Wallpapers.PER_APP_SLOTS] of them.
     */
    tiles: List<Pair<String, String>> = emptyList(),
    onHiddenApps: () -> Unit,
    onHomeLock: (on: Boolean) -> Unit,
    onStartScreensaver: () -> Unit,
    onPin: (on: Boolean) -> Unit,
    /** Kids and Elders mode's setup (behind the PIN). */
    onKids: () -> Unit,
    /** The sheet is all the way in (true) or not: Home need not draw under it then ([SheetCovers]). */
    onSettled: (Boolean) -> Unit = {},
    /** Draw the closed sheet once, nearly clear, so that its first opening is not its first draw (HomeScreen). */
    warm: Boolean = false,
    /** Bumped when a screensaver preview ends, to put focus back on the chip that started it. */
    returnFocusTick: Int = 0,
) {
    val context = LocalContext.current
    var phoneUrl by remember { mutableStateOf<String?>(null) }
    var qr by remember { mutableStateOf<ImageBitmap?>(null) }
    // The tile whose picture is being chosen ("Each App"): its place and app, or null when closed.
    var picking by remember { mutableStateOf<Pair<Int, String>?>(null) }
    // The tile row whose picker was last opened. A picker takes the focus for itself; when it
    // disappears Compose hands the focus to the sheet's first focusable item — the Aerial card —
    // instead of the row that opened it (the owner, 2026-11-12). Give it back explicitly.
    var lastTile by remember { mutableStateOf(0) }
    val tileFocus = remember { Array(Wallpapers.PER_APP_SLOTS) { FocusRequester() } }
    // Up from the top of a tab's menu always lands on that same tab, never a neighbour.
    val tabFocus = remember { Array(SheetTab.entries.size) { FocusRequester() } }
    // One-time long-press preview tip for the screensaver type row; keeps the chip to return focus to.
    var previewHint by remember { mutableStateOf<FocusRequester?>(null) }
    // The chip whose long press started a preview: focus returns here when the preview ends.
    var previewReturn by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(returnFocusTick) {
        if (returnFocusTick == 0) return@LaunchedEffect
        withFrameNanos { }
        runCatching { previewReturn?.requestFocus() }
    }
    LaunchedEffect(picking) {
        if (picking != null || lastTile !in 1..Wallpapers.PER_APP_SLOTS) return@LaunchedEffect
        withFrameNanos { }
        runCatching { tileFocus[lastTile - 1].requestFocus() }
    }
    // The pictures a tile may take, in the picker's order. The rows name the current choice from
    // this same list, so what a row says is exactly the title of the card that was picked.
    val tileChoices = perAppChoices()
    // The screensaver video picker ("All, in turn" or one film on a loop), over the sheet.
    var saverPicking by remember { mutableStateOf(false) }
    // The player list opened from the Film Player row: emby or stream; null when closed.
    var playerPicking by remember { mutableStateOf<String?>(null) }
    // A host pick is a preference, not a Compose state: bump this when a row is chosen so the
    // wallpaper and screensaver lists redraw with the new tick.
    var hostRev by remember { mutableStateOf(0) }
    // The Emby carousel type lives in preferences too; bump to redraw its tick on the TV sheet.
    var embyRev by remember { mutableStateOf(0) }
    // The host being renamed or retargeted, over the sheet; null when closed.
    // Home Guard and ADB kept on, as Android has them now: read again each time the sheet opens,
    // since both can be changed elsewhere (the system's accessibility page, ADB itself).
    var guardOn by remember { mutableStateOf(GuardSetup.guardEnabled(context)) }
    var keepAdbOn by remember { mutableStateOf(GuardSetup.keepAdb(context)) }
    // Developer mode put back after each boot, as the firmware sometimes forgets it (2026-11-04).
    var bootDevModeOn by remember { mutableStateOf(GuardSetup.bootDevMode(context)) }
    var wakeAnimOn by remember { mutableStateOf(AerialSettings.wakeAnimation) }

    BackHandler(enabled = visible, onBack = onDismiss)

    // The phone page listens all along (PhoneServer.listen); the address is read again each time,
    // as the TV's may have changed.
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        val url = withContext(Dispatchers.IO) { PhoneServer.start(context) }
        phoneUrl = url
        qr = url?.let { withContext(Dispatchers.Default) { PhoneServer.qr(it).asImageBitmap() } }
    }

    // Guard and ADB may have been changed elsewhere since the sheet last opened.
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        guardOn = GuardSetup.guardEnabled(context)
        keepAdbOn = GuardSetup.keepAdb(context)
        bootDevModeOn = GuardSetup.bootDevMode(context)
        wakeAnimOn = AerialSettings.wakeAnimation
    }

    val shown = remember { MutableTransitionState(false) }
    shown.targetState = visible
    val settled = shown.isIdle && shown.currentState
    LaunchedEffect(settled) { onSettled(settled) }

    AnimatedVisibility(visible = visible, enter = fadeIn(tween(220, easing = Motion.EaseOut)), exit = fadeOut(tween(180, easing = Motion.EaseOut)), modifier = Modifier.fillMaxSize()) {
        // A tap above the sheet closes it, back to Control Center as Back does. Once the sheet is
        // in, the dimming stops where it starts: the sheet is opaque.
        Box(
            Modifier.fillMaxSize().dismissOnTap(onDismiss).drawBehind {
                // With clear panels (通透) the sheet is clear glass over Home's own wallpaper: Home
                // above it is left undimmed so the one picture runs on across the sheet's edge.
                if (AerialSettings.clearPanels) return@drawBehind
                val h = if (settled) size.height - SheetCovers.toPx() else size.height
                drawRect(Color.Black.copy(alpha = 0.25f), size = Size(size.width, h))
            },
        )
    }

    // The sheet as it opens, or (takeFocus false) drawn once nearly clear for the warm-up.
    val sheet: @Composable (takeFocus: Boolean) -> Unit = { takeFocus ->
        Row(
            Modifier
                .fillMaxWidth()
                .height(SheetHeight)
                .consumeTaps()
                // Glass made from the wallpaper itself, opaque: Home is not blurred behind
                // this sheet, so the wallpaper above it stays sharp while you choose, and the
                // app grid must not show through.
                .liquidGlass(SheetCorner, bottomCorners = false, seeThroughClear = true)
                .padding(start = 40.dp, end = 32.dp, top = 24.dp),
        ) {
            val scroll = rememberScrollState()
            val scope = rememberCoroutineScope()
            // One page at a time: the sheet had grown to about seven screens of rows, so its
            // groups sit under tabs instead of one long scroll (owner, 2026-12-26). The tabs are
            // the top bar; the old large title is gone, as "Personalize" is what the sheet is.
            var tab by remember { mutableStateOf(SheetTab.Wallpaper) }
            // Only the sheet's first opening hands focus to the Aerial card; coming back to this
            // tab from another keeps it on the tab, where the owner left it.
            var firstWallpaper by remember { mutableStateOf(true) }
            LaunchedEffect(tab) {
                if (tab == SheetTab.Wallpaper) firstWallpaper = false
                scroll.scrollTo(0)
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SheetTab.entries.forEachIndexed { i, t ->
                        TabChip(
                            stringResource(t.label),
                            on = tab == t,
                            first = i == 0,
                            last = i == SheetTab.entries.lastIndex,
                            modifier = Modifier.weight(1f),
                            focusRequester = tabFocus[i],
                            onSelect = { tab = t },
                        )
                    }
                }
                // The rows scroll under the tabs, which stay put: the switch is always one Up away.
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).latestBringIntoView(scroll)) {
                when (tab) {
                SheetTab.Wallpaper -> {
                WallpaperRows(takeFocus && firstWallpaper, tabFocus[SheetTab.Wallpaper.ordinal])
                // Room between the wallpaper cards and the settings that follow them (the speed
                // slider when an aerial film or video is chosen), owner 2026-12-27.
                Spacer(Modifier.height(16.dp))
                // The image-host wallpaper gets its own list: one host, or all of them in turn.
                if (Wallpapers.selectedId == Wallpapers.WEBHOST)
                    WebHostGroup(
                        wallpaper = true, rev = hostRev, onPicked = { hostRev++ },
                    )
                // The Emby wallpaper gets its carousel type here on the TV, like the image host's
                // list: artwork (backdrop) or thumbnails, set from the sheet before Home returns.
                if (Wallpapers.selectedId == Wallpapers.EMBY)
                    EmbyCarouselGroup(
                        rev = embyRev,
                        onPicked = { embyRev++ },
                        onPlayer = { playerPicking = it },
                    )
                // "Each App": one row for each tile of the first row, by its place. Home's
                // background swaps as the focus moves along that row; a tile keeps its picture when
                // the app in it is changed, and one that falls to the second row (a narrower row)
                // keeps the row's last picture. Only while it is the wallpaper: otherwise the rows
                // would sit there changing nothing.
                if (Wallpapers.selectedId == Wallpapers.PER_APP) {
                    Group(stringResource(R.string.wp_per_app_hint)) { note ->
                        tiles.take(Wallpapers.PER_APP_SLOTS).forEachIndexed { i, (_, label) ->
                            val slot = i + 1
                            val choice = Wallpapers.perAppChoice(slot)
                            // Name the picture the tile has, as the screensaver video row names
                            // its film: "选择" told the owner nothing about a choice already made.
                            val chip = if (choice == null) stringResource(R.string.wp_per_app_inherit)
                            else tileChoices.firstOrNull { it.id == choice }?.title
                                ?: Wallpapers.items.firstOrNull { it.id == choice }?.title
                                ?: stringResource(R.string.wp_per_app_change)
                            PerAppRow(slot, label, chip, note, first = i == 0, focusRequester = tileFocus[i]) {
                                lastTile = slot
                                picking = slot to label
                            }
                        }
                    }
                }
                // The owner's videos, like the aerial films, play all the time: there is no "when
                // still" any more (the owner, 2026-11-04), so there is nothing to choose here.
                // A video as the wallpaper (an aerial film or the owner's own): how fast it plays.
                if (Wallpapers.selectedId == Wallpapers.LIVE || Wallpapers.isVideo()) {
                    val speedHint = stringResource(R.string.wp_speed_hint)
                    Group(speedHint) { note -> SpeedRow(note, speedHint, first = true) }
                }
                // Only for "My Photos, in turn": how often the next photo comes (issue #1314).
                if (Wallpapers.selectedId == Wallpapers.ROTATE_PHOTOS) Group { note ->
                    Choices(
                        R.string.st_photo_every, stringResource(R.string.st_photo_every_hint), note,
                        AerialSettings.PHOTO_MINUTES.map { m ->
                            m to when {
                                m >= AerialSettings.DAY_MINUTES -> stringResource(R.string.st_photo_every_day)
                                m >= 60 -> stringResource(R.string.kids_h, m / 60)
                                else -> stringResource(R.string.kids_m, m)
                            }
                        },
                        AerialSettings.photoMinutes, { AerialSettings.choosePhotoMinutes(it); Wallpapers.rotateIfDue() }, first = true,
                    )
                }
                Spacer(Modifier.height(24.dp))
                }
                // What is on Home and where. The clock and the feel of the remote follow on their
                // own page: seven rows of layout are a page by themselves.
                SheetTab.Home -> {
                Group { note ->
                    Choices(
                        R.string.st_layout, stringResource(R.string.st_home_layout_hint), note,
                        listOf(true to R.string.st_home_one_row, false to R.string.st_home_standard),
                        AerialSettings.oneRowHome, AerialSettings::chooseOneRowHome, first = true,
                        modifier = Modifier.focusProperties { up = tabFocus[SheetTab.Home.ordinal] },
                    )
                    // Two rows show the second row whole; only one row has a peek to hide.
                    if (AerialSettings.oneRowHome) Choices(
                        R.string.st_peek, stringResource(R.string.st_peek_hint), note,
                        listOf(true to R.string.st_peek_show, false to R.string.st_peek_hide),
                        AerialSettings.peekNextRow, AerialSettings::choosePeekNextRow,
                    )
                    Choices(
                        R.string.st_columns, stringResource(R.string.st_columns_hint), note,
                        AerialSettings.HOME_COLUMNS.map { it to it.toString() },
                        AerialSettings.homeColumns, AerialSettings::chooseHomeColumns,
                    )
                    Choices(
                        R.string.st_plate, stringResource(R.string.st_plate_hint), note,
                        listOf(0 to R.string.st_plate_glass, 1 to R.string.plate_liquid, 2 to R.string.st_plate_none),
                        if (!AerialSettings.homePlate) 2 else if (AerialSettings.clearPlate) 1 else 0,
                        AerialSettings::choosePlateStyle,
                    )
                    Choices(
                        R.string.st_names, stringResource(R.string.st_names_hint), note,
                        listOf(false to R.string.st_names_focused, true to R.string.st_names_all),
                        AerialSettings.showAllNames, AerialSettings::chooseShowAllNames,
                    )
                    // The feel of the remote's focus sits with how Home looks, just above Hidden Apps.
                    Choices(
                        R.string.st_focus_style,
                        stringResource(
                            when (AerialSettings.focusStyle) {
                                FocusStyle.HighContrast -> R.string.st_focus_high_hint
                                FocusStyle.Standard -> R.string.st_focus_clear_hint
                                FocusStyle.Plain -> R.string.st_focus_standard_hint
                            },
                        ),
                        note,
                        listOf(
                            FocusStyle.Plain to R.string.st_focus_standard,
                            FocusStyle.Standard to R.string.st_focus_clear,
                            FocusStyle.HighContrast to R.string.st_focus_high,
                        ),
                        AerialSettings.focusStyle, AerialSettings::chooseFocusStyle,
                    )
                    // Apps taken off Home are kept with the rest of how Home looks.
                    SettingRow(R.string.st_hidden_apps, stringResource(R.string.st_hidden_apps_hint), note) {
                        ActionChip(
                            if (hiddenCount == 0) stringResource(R.string.st_hidden_none) else stringResource(R.string.st_hidden_count, hiddenCount),
                            Glyph.ChevronRight,
                            onHiddenApps,
                        )
                    }
                    Choices(
                        R.string.st_home_lock, stringResource(R.string.st_home_lock_hint), note,
                        listOf(false to R.string.st_off, true to R.string.st_on),
                        AerialSettings.homeLocked, onHomeLock,
                    )
                }
                // The clock sits on Home, so it lives with the layout.
                Spacer(Modifier.height(10.dp))
                Group { note ->
                    Choices(
                        R.string.st_clock, stringResource(R.string.st_clock_hint), note,
                        listOf(false to R.string.st_clock_left, true to R.string.st_clock_right),
                        AerialSettings.clockRight, AerialSettings::chooseClockRight, first = true,
                    )
                    Choices(
                        R.string.st_clock_size, stringResource(R.string.st_clock_size_hint), note,
                        listOf(false to R.string.st_clock_small, true to R.string.st_clock_large),
                        AerialSettings.largeClock, AerialSettings::chooseLargeClock,
                    )
                    Choices(
                        R.string.st_clock_hours, stringResource(R.string.st_clock_hours_hint), note,
                        listOf(ClockHours.System to R.string.st_clock_hours_system, ClockHours.H24 to R.string.st_clock_hours_24, ClockHours.H12 to R.string.st_clock_hours_12),
                        AerialSettings.clockHours, AerialSettings::chooseClockHours,
                    )
                    // Two choices: the city and Off. The city named on the phone wins; otherwise
                    // the one located from the network is shown. Picking the city turns weather on.
                    val city = Weather.place?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.wp_weather_current)
                    Choices(
                        R.string.wp_weather, null, note,
                        listOf(true to city, false to stringResource(R.string.st_off)),
                        AerialSettings.showWeather, AerialSettings::chooseShowWeather,
                    )
                }
                Spacer(Modifier.height(24.dp))
                }
                SheetTab.Saver -> {
                Group { note ->
                    ScreensaverKind(
                        onStartScreensaver,
                        tabFocus[SheetTab.Saver.ordinal],
                        onPreviewHint = { previewHint = it },
                        onPreviewFocus = { previewReturn = it },
                    )
                    // The film sources and refresh interval are shared by the wallpaper and the
                    // screensaver, so both menus offer them.
                    if (Wallpapers.screensaver == ScreensaverMode.Emby) {
                        EmbySourcesRow(embyRev, note, { embyRev++ }, wallpaper = false)
                        EmbyRefreshRow(embyRev, note, { embyRev++ }, wallpaper = false)
                    }
                    // The host screensaver gets the same list as the wallpaper, kept separately.
                    if (Wallpapers.screensaver == ScreensaverMode.Webhost) {
                        WebHostChips(
                            wallpaper = false, note = note, first = false, rev = hostRev,
                            onPicked = { hostRev++ },
                        )
                        WebHostRefreshRow(hostRev, note, { hostRev++ }, wallpaper = false)
                    }
                    if (Wallpapers.screensaver == ScreensaverMode.FlipClock) Choices(
                        R.string.ss_seconds, stringResource(R.string.ss_seconds_hint), note,
                        listOf(true to R.string.st_on, false to R.string.st_off),
                        AerialSettings.flipClockSeconds, AerialSettings::chooseFlipClockSeconds,
                    )
                    // The videos screensaver plays them all in turn; one of them may be picked to
                    // loop instead, until another is picked or it is deleted. A second-level menu:
                    // the row opens the picker over the sheet.
                    if (Wallpapers.screensaver == ScreensaverMode.Videos) {
                        val films = remember(Wallpapers.items) {
                            Wallpapers.items.filter { it.kind == WallpaperKind.Video && it.id != Wallpapers.VIDEOS }
                        }
                        if (films.isNotEmpty()) SettingRow(
                            R.string.ss_saver_video, stringResource(R.string.ss_saver_video_hint), note,
                        ) {
                            val chosenTitle = films.firstOrNull { it.id == Wallpapers.VIDEO_PREFIX + Wallpapers.screensaverVideo }?.title
                            ActionChip(
                                chosenTitle ?: stringResource(R.string.ss_saver_video_all),
                                Glyph.ChevronRight,
                                onClick = { saverPicking = true },
                            )
                        }
                    }
                    // Only the qualities this TV can play; a 1080p-only TV has nothing to choose.
                    val qualities = remember { AerialFormats.supported(context) }
                    // The screensaver is a video too (Apple's aerials or the owner's own): the same speed.
                    if (Wallpapers.screensaver == ScreensaverMode.Aerial || Wallpapers.screensaver == ScreensaverMode.Videos) {
                        SpeedRow(note, stringResource(R.string.wp_speed_hint))
                    }
                    // The quality is the aerial films' own: it has nothing to say for the other
                    // saver kinds, so it appears only while the aerials are the chosen one.
                    if (qualities.size > 1 && Wallpapers.screensaver == ScreensaverMode.Aerial) {
                        // The one film kept on the TV (AerialSet, AerialStream): how much space
                        // at most, and how it changes. In place of the quality's own note, as a
                        // note shows two lines at most.
                        val keeps = stringResource(
                            R.string.ss_aerial_keeps,
                            remember { android.text.format.Formatter.formatShortFileSize(context, AerialStream.keepLimit(context)) },
                        )
                        Choices(
                            R.string.ss_quality, keeps, note,
                            listOf(AerialQuality.Auto to R.string.ss_quality_auto, AerialQuality.Hd to R.string.ss_quality_hd) +
                                listOf(AerialQuality.Uhd to R.string.ss_quality_uhd, AerialQuality.DolbyVision to R.string.ss_quality_dv)
                                    .filter { it.first in qualities },
                            AerialSettings.aerialQuality, AerialSettings::chooseAerialQuality,
                        )
                    }
                    // The clock screensaver is its clock, and the others show none. Image-host
                    // pictures and the local videos use the same Labels clock as aerial and photos.
                    if (Wallpapers.screensaver == ScreensaverMode.Aerial || Wallpapers.screensaver == ScreensaverMode.Photos || Wallpapers.screensaver == ScreensaverMode.Webhost || Wallpapers.screensaver == ScreensaverMode.Videos || Wallpapers.screensaver == ScreensaverMode.Emby) Choices(
                        R.string.ss_show_time, stringResource(R.string.ss_show_time_hint), note,
                        listOf(true to R.string.st_on, false to R.string.st_off),
                        AerialSettings.screensaverClock, AerialSettings::chooseScreensaverClock,
                    )
                    // A place name only exists for the aerial and photo screensavers, not the host.
                    if (Wallpapers.screensaver == ScreensaverMode.Aerial || Wallpapers.screensaver == ScreensaverMode.Photos) Choices(
                        R.string.ss_show_caption, stringResource(R.string.ss_show_caption_hint), note,
                        listOf(true to R.string.st_on, false to R.string.st_off),
                        AerialSettings.screensaverCaption, AerialSettings::chooseScreensaverCaption,
                    )
                    // The Emby saver's own switch, apart from the place-name one (owner, 2026-12-15).
                    if (Wallpapers.screensaver == ScreensaverMode.Emby) Choices(
                        R.string.ss_emby_info, stringResource(R.string.ss_emby_info_hint), note,
                        listOf(true to R.string.st_on, false to R.string.st_off),
                        AerialSettings.screensaverEmbyInfo, AerialSettings::chooseScreensaverEmbyInfo,
                    )
                    // The firmware's screensaver starts on the firmware's timer: Aerial's delay
                    // did nothing there, and Xiaomi's 1 minute came before the 5 chosen (issue #675).
                    if (Wallpapers.screensaver == ScreensaverMode.System) SettingRow(R.string.ss_delay, null, note) {
                        val delay = remember { SystemScreensaver.firmwareDelayMs(context) }
                        BasicText(
                            when {
                                delay == null -> stringResource(R.string.ss_delay_system)
                                delay == 0L -> stringResource(R.string.ss_delay_system_off)
                                else -> stringResource(R.string.ss_delay_system_minutes, ((delay + 30_000) / 60_000).coerceAtLeast(1).toInt())
                            },
                            style = Type.Body.copy(color = panelText(Palette.SecondaryLabel)),
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    } else Choices(
                        R.string.ss_delay, null, note,
                        AerialSettings.screensaverChoices.map {
                            it to if (it == AerialSettings.NEVER) stringResource(R.string.ss_never) else stringResource(R.string.ss_minutes, it)
                        },
                        AerialSettings.screensaverMinutes, AerialSettings::chooseScreensaverMinutes,
                    )
                    // A paused player holds the keep-screen-on flag, so the TV's own screensaver
                    // and screen-off never reach the frozen picture (MiTV-MFTR0, 2026-12-05); the
                    // guard covers it from Home after the same delay chosen above, when asked.
                    Choices(
                        R.string.ss_pause, stringResource(R.string.ss_pause_hint), note,
                        listOf(true to R.string.ss_pause_on, false to R.string.ss_pause_off),
                        AerialSettings.pauseSaver, AerialSettings::choosePauseSaver,
                    )
                    Choices(
                        R.string.ss_back, stringResource(R.string.ss_back_choice_hint), note,
                        listOf(true to R.string.ss_back_on, false to R.string.ss_back_off),
                        AerialSettings.backStartsScreensaver, AerialSettings::chooseBackStartsScreensaver,
                    )
                }
                Spacer(Modifier.height(24.dp))
                }
                SheetTab.System -> {
                // Key sounds and panel effect, above Home Guard.
                Group { note ->
                    Choices(
                        R.string.st_sounds,
                        stringResource(if (AerialSettings.uiSounds == UiSounds.Tv) R.string.st_sounds_tv_hint else R.string.st_sounds_hint),
                        note,
                        listOf(UiSounds.Tv to R.string.st_sounds_tv, UiSounds.Aerial to R.string.st_sounds_aerial, UiSounds.Off to R.string.st_off),
                        AerialSettings.uiSounds, { AerialSettings.chooseUiSounds(it); Sounds.prepare() },
                        first = true,
                        modifier = Modifier.focusProperties { up = tabFocus[SheetTab.System.ordinal] },
                    )
                    Choices(
                        R.string.st_effects,
                        stringResource(
                            if (AerialSettings.effects == Effects.Auto && AerialSettings.lowEnd) R.string.st_effects_auto_lite_hint
                            else R.string.st_effects_hint,
                        ),
                        note,
                        listOf(
                            Effects.Auto to R.string.st_effects_auto,
                            Effects.Full to R.string.st_effects_full,
                            Effects.Clear to R.string.st_effects_clear,
                            Effects.Lite to R.string.st_effects_lite,
                        ),
                        AerialSettings.effects, AerialSettings::chooseEffects,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Group { note ->
                    // Both were only reachable over ADB once this build owned Home (the Setup page
                    // shows when it does not): the owner asked for them back, on the TV.
                    Choices(
                        R.string.st_guard,
                        stringResource(R.string.st_guard_hint),
                        note,
                        listOf(true to R.string.st_on, false to R.string.st_off),
                        guardOn,
                        { on ->
                            // Written straight into Android's list, which needs WRITE_SECURE_SETTINGS
                            // (tools/install-ts.sh grants it). Without it, the system's page, where
                            // the owner can switch it by hand.
                            if (GuardSetup.setGuardEnabled(context, on)) guardOn = on
                            else SystemProbe.guardSettingsIntent(context)?.let { runCatching { context.startActivity(it) } }
                        },
                        first = true,
                    )
                    Choices(
                        R.string.st_keep_adb,
                        stringResource(R.string.st_keep_adb_hint),
                        note,
                        listOf(true to R.string.st_on, false to R.string.st_off),
                        keepAdbOn,
                        { on -> GuardSetup.setKeepAdb(context, on); keepAdbOn = on },
                    )
                    // The firmware drops developer mode at some starts, and the ADB switch lives
                    // inside it: put all of it back when that is on (the owner, 2026-11-04).
                    Choices(
                        R.string.st_dev_mode,
                        stringResource(R.string.st_dev_mode_hint),
                        note,
                        listOf(true to R.string.st_on, false to R.string.st_off),
                        bootDevModeOn,
                        { on -> GuardSetup.setBootDevMode(context, on); bootDevModeOn = on },
                    )
                    // Three seconds of spinner when the TV wakes from standby (2026-11-05).
                    Choices(
                        R.string.st_wake_anim,
                        stringResource(R.string.st_wake_anim_hint),
                        note,
                        listOf(true to R.string.st_on, false to R.string.st_off),
                        wakeAnimOn,
                        { on -> AerialSettings.chooseWakeAnimation(on); wakeAnimOn = on },
                    )
                }
                Spacer(Modifier.height(24.dp))
                }
                SheetTab.Parental -> {
                // No explicit scrolling here on focus, unlike before: the Group's own responder
                // already brings the whole group in, note included, and an extra request of our
                // own only fought it — to the sheet's absolute bottom once (the row then hidden
                // above whenever anything followed the group), and to the sheet's top with a
                // 1 dp anchor (2026-11-04). Every other group scrolls right without one.
                Group(stringResource(R.string.st_pin_hint)) { note ->
                    SettingRow(
                        R.string.st_pin, null, note, first = true,
                        modifier = Modifier.focusProperties { up = tabFocus[SheetTab.Parental.ordinal] },
                    ) {
                        PinChoice(onPin)
                    }
                    SettingRow(R.string.st_kids, stringResource(R.string.st_kids_hint), note) {
                        ActionChip(
                            when {
                                !Restricted.enabled -> stringResource(R.string.st_off)
                                Restricted.kind == RestrictedKind.Kids -> stringResource(R.string.kids_kind_kids)
                                else -> stringResource(R.string.kids_kind_elders)
                            },
                            Glyph.ChevronRight,
                            onKids,
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
                }
                }
            }
            }
            Spacer(Modifier.width(28.dp))
            PhoneCard(phoneUrl, qr)
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        // The first opening composed the sheet and gave the GPU its pictures, glyphs and shaders
        // for the first time: frames of 250 and 316 ms, 1.16 s for the slide-in, against about
        // 140 ms at worst on later openings (Xiaomi MiTV-MFTR0). Drawn once at 1% while Home is
        // idle, without focus (HomeScreen, as Control Center), the first opening is like the next.
        if (warm && !visible) Box(Modifier.graphicsLayer { alpha = 0.01f }) { sheet(false) }
        AnimatedVisibility(
            visibleState = shown,
            enter = fadeIn(tween(200, easing = Motion.EaseOut)) + slideInVertically(tween(380, easing = Motion.Drawer)) { it / 3 },
            exit = fadeOut(tween(160, easing = Motion.EaseOut)) + slideOutVertically(tween(200, easing = Motion.EaseOut)) { it / 4 },
        ) {
            sheet(true)
        }
    }

    // One-time hint, like the film dots' swap tip: long-press OK on a screensaver type previews it.
    previewHint?.let { back ->
        SwapHint(
            text = stringResource(R.string.ss_preview_hint),
            onAck = {
                Wallpapers.saverPreviewHintAck()
                previewHint = null
                runCatching { back.requestFocus() }
            },
        )
    }

    // Over the sheet: the pictures one of the first tiles may take.
    picking?.let { (slot, label) ->
        PerAppPicker(
            slot = slot,
            label = label,
            choices = tileChoices,
            chosen = Wallpapers.perAppChoice(slot),
            onDismiss = { picking = null },
            onPick = { id ->
                Wallpapers.setPerApp(slot, id)
                // The tile rows only exist while "Follow Tile" is the wallpaper, so there is no
                // mode to switch into here. Closing the picker restores the row's focus.
                picking = null
            },
        )
    }

    // Over the sheet: which of the videos the screensaver plays — all of them in turn, or one.
    if (saverPicking) SaverVideoPicker(onDismiss = { saverPicking = false })
    if (playerPicking != null) PlayerPicker(
        mode = playerPicking!!,
        onDismiss = { playerPicking = null },
        onPicked = { embyRev++ },
    )
}

/**
 * Every wallpaper in one row, in the order most people want them: the moving aerial, Bing's photo
 * of the day, the owner's own photos, then a few of the built-in pictures and "Follow App". Past
 * daily photos and the rest of the built-ins are left out unless one of them is the current
 * choice. The focused card's note is under the row, as under a group of settings.
 */
@Composable
private fun WallpaperRows(takeFocus: Boolean, upTab: FocusRequester) {
    val items = Wallpapers.items
    val selected = Wallpapers.selectedId
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!takeFocus) return@LaunchedEffect
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    val dailyTitle = stringResource(R.string.wp_daily_latest)
    val rotateTitle = stringResource(R.string.wp_photos_rotate)
    val videosTitle = stringResource(R.string.wp_videos_rotate)
    val list = remember(items, selected, dailyTitle, rotateTitle, videosTitle) {
        buildList {
            addAll(items.filter { it.kind == WallpaperKind.Live })
            // "Each App" right after the aerial wallpaper. Not also further down, where the
            // built-ins are: it is one of those, and a card seen twice is a crash (LazyRow keys).
            items.firstOrNull { it.id == Wallpapers.PER_APP }?.let { add(it) }
            // The image host's picture before the owner's own (the owner, 2026-11-04).
            addAll(items.filter { it.kind == WallpaperKind.Webhost })
            // The Emby library, set up from the phone page, sits beside it.
            addAll(items.filter { it.kind == WallpaperKind.Emby })
            // The owner's photos before their videos (the owner, 2026-11-04). With two or more
            // photos, one card takes turns through all of them, one a day (#27).
            val photos = items.filter { it.kind == WallpaperKind.Photo }
            if (photos.size > 1) add(Wallpaper(Wallpapers.ROTATE_PHOTOS, WallpaperKind.Photo, rotateTitle))
            addAll(photos)
            // Each video on its own, and with two or more one card that plays them in turn (#762).
            val videos = items.filter { it.kind == WallpaperKind.Video && it.id != Wallpapers.VIDEOS }
            if (videos.size > 1 || selected == Wallpapers.VIDEOS) add(Wallpaper(Wallpapers.VIDEOS, WallpaperKind.Video, videosTitle))
            addAll(videos)
            // "Daily Photo" is a choice in its own right, offered even before the first picture
            // arrives: picking it is what starts the download (owner, 2026-11-13).
            add(Wallpaper(Wallpapers.LATEST_DAILY, WallpaperKind.Daily, dailyTitle))
            addAll(items.filter { it.kind == WallpaperKind.Daily && it.id == selected })
            addAll(items.filter { it.kind == WallpaperKind.Builtin && (it.id in Wallpapers.FEATURED_BUILTINS || (it.id == selected && it.id != Wallpapers.PER_APP)) })
            addAll(items.filter { it.kind == WallpaperKind.Auto })
            // The inputs' pictures last: a choice for a home with a set-top box, not the usual one.
            addAll(items.filter { it.kind == WallpaperKind.Source })
        }
    }
    // A row clips to its bounds, and the focused card grows by 8%: room on the left for that,
    // with the row moved back by as much so the cards still line up with the titles.
    LazyRow(
        modifier = Modifier.offset(x = (-10).dp).drawWithContent {
            // Keep the cards out of the phone column on old GPUs (#557), independently of the
            // scroll layer's clip. Leave vertical room for the focused card's 8% zoom.
            val focusRoom = 16.dp.toPx()
            clipRect(top = -focusRoom, bottom = size.height + focusRoom) {
                this@drawWithContent.drawContent()
            }
        },
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        contentPadding = PaddingValues(start = 10.dp, end = 24.dp, top = 6.dp, bottom = 4.dp),
    ) {
        items(list, key = { it.id }) { wp ->
            // Up from any card in this first row returns to the active tab, not a neighbouring
            // one chosen by the default horizontal focus search (owner, 2026-12-27).
            val firstItem = wp === list.first()
            WallpaperCard(
                wp, if (firstItem) first else null,
                modifier = Modifier.focusProperties { up = upTab },
            )
        }
    }
}

private val CardCorner = 12.dp

@Composable
private fun WallpaperCard(
    wp: Wallpaper,
    focusRequester: FocusRequester?,
    onFocused: () -> Unit = {},
    selected: Boolean = Wallpapers.selectedId == wp.id,
    holdUp: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = { Wallpapers.select(wp.id) },
) {
    // A moving wallpaper's card is made again when the frame it stopped on changes, also while the
    // sheet is open: the film stopped as the sheet opened is decoded seconds later (Xiaomi MiTV-MFTR0).
    val picture = if (wp.kind == WallpaperKind.Live || wp.kind == WallpaperKind.Video) Wallpapers.pictureVersion else 0
    // The picture is cut to the card's continuous outline once, at the size it is drawn, so the
    // card is one image draw and nothing is clipped (see SmoothCorners.kt).
    val density = LocalDensity.current
    val cardW = with(density) { 168.dp.roundToPx() }
    val cardH = with(density) { 94.dp.roundToPx() }
    val corner = with(density) { CardCorner.toPx() }
    val thumb by produceState<ImageBitmap?>(null, wp.id, Wallpapers.items, picture, cardW, cardH, Wallpapers.sourceIconStamp(wp.id)) {
        value = withContext(Dispatchers.Default) {
            Wallpapers.thumbnail(wp.id)?.let { smoothCut(it, cardW, cardH, corner).asImageBitmap() }
        }
    }
    Pressable(onClick = onClick, modifier = modifier, focusRequester = focusRequester, focusedScale = 1.08f, onKey = { e -> holdTop(e, holdUp) }) { state ->
        LaunchedEffect(state.focused) { if (state.focused) onFocused() }
        Column(Modifier.width(168.dp)) {
            Box(
                Modifier
                    .size(168.dp, 94.dp)
                    .smoothBackground(if (thumb == null) Palette.Fill else Color.Transparent, CardCorner)
                    .smoothBorder(
                        if (state.focused || selected) 3.dp else 1.dp,
                        when {
                            state.focused -> Palette.Focus
                            selected -> Palette.Focus.copy(alpha = 0.55f)
                            else -> Palette.Hairline
                        },
                        CardCorner,
                    ),
            ) {
                thumb?.let {
                    Canvas(Modifier.fillMaxSize()) {
                        drawImage(it, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium)
                    }
                }
                if (selected) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(7.dp).size(22.dp).clip(CircleShape).background(Palette.Focus),
                        contentAlignment = Alignment.Center,
                    ) { GlyphIcon(Glyph.Check, Palette.OnFocus, 13.dp) }
                }
                // The aerial wallpaper moves; its card shows the last frame it stopped on.
                if (wp.kind == WallpaperKind.Live || wp.kind == WallpaperKind.Video) {
                    GlyphIcon(Glyph.Play, Color.White, 22.dp, Modifier.align(Alignment.BottomStart).padding(7.dp))
                }
                // Without an owner's icon the input's card keeps its mark over the dark picture;
                // with one the icon is the card (see Wallpapers.thumbnail).
                if (wp.kind == WallpaperKind.Source && Wallpapers.sourceIconStamp(wp.id) == 0L) {
                    GlyphIcon(Glyph.Hdmi, Color.White, 34.dp, Modifier.align(Alignment.Center))
                }
            }
            Spacer(Modifier.height(6.dp))
            BasicText(
                wp.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = Type.Caption.copy(color = if (state.focused) Palette.Label else panelText(Palette.SecondaryLabel)),
            )
        }
    }
}

/* The image hosts, as the owner named them. Without a name they are 图床一, 图床二, … on the
   Chinese UI and "Image host 1", "Image host 2", … elsewhere — the same order as the phone page. */
private val HOST_CN = arrayOf("一", "二", "三", "四", "五", "六", "七", "八", "九", "十")

@Composable
private fun webHostLabel(host: WebHost, i: Int): String {
    val context = LocalContext.current
    val lang = Locale.getDefault().language
    return remember(host, i, lang) {
        if (host.name.isNotBlank()) host.name
        else {
            val n = if (lang == "zh") (HOST_CN.getOrNull(i) ?: (i + 1).toString()) else (i + 1).toString()
            context.getString(R.string.wh_host_name, n)
        }
    }
}

/** "All aggregated" and one chip per host: the wallpaper and the screensaver keep their own picks. */
@Composable
private fun WebHostGroup(
    wallpaper: Boolean,
    rev: Int,
    onPicked: () -> Unit,
) {
    Group(stringResource(R.string.wh_pick_hint)) { note ->
        WebHostChips(wallpaper, note, first = true, rev, onPicked)
        WebHostRefreshRow(rev, note, onPicked, wallpaper = wallpaper)
    }
}

/** How often the image host's wallpaper or screensaver takes a new picture. */
@Composable
private fun WebHostRefreshRow(
    rev: Int, note: (String?) -> Unit, onPicked: () -> Unit,
    wallpaper: Boolean, first: Boolean = false,
) {
    Choices(
        R.string.wp_emby_refresh, stringResource(R.string.wh_refresh_hint), note,
        Wallpapers.WEBHOST_REFRESH_CHOICES.map { it to stringResource(R.string.wp_emby_seconds, it) },
        remember(rev) { Wallpapers.webHostRefreshSeconds(wallpaper) },
        { value ->
            Wallpapers.setWebHostRefreshSeconds(value, wallpaper)
            onPicked()
        },
        first = first,
    )
}

/**
 * One row of chips, as with Focus Style / Key Sounds / Effects: a label on the left and, on the
 * right, "All aggregated" and one chip per named host. Any number can be on at once; an on chip
 * carries a tick. The address is set on the web page (the owner, 2026-11-19).
 */
@Composable
private fun WebHostChips(
    wallpaper: Boolean,
    note: (String?) -> Unit,
    first: Boolean,
    rev: Int,
    onPicked: () -> Unit,
) {
    val hosts = remember(rev) { Wallpapers.webHosts() }
    val picked = remember(rev) { Wallpapers.webHostSelected(wallpaper) }
    val defaultHint = stringResource(R.string.wh_pick_hint)
    val needOne = stringResource(R.string.wh_need_one)
    val toggle: (String) -> Unit = { url ->
        val next = if (url.isEmpty()) {
            emptySet()
        } else {
            picked.toMutableSet().apply { if (url in this) remove(url) else add(url) }
        }
        // An empty pick silently becomes "all aggregated" on the TV, so never let the last host
        // be ticked off that way: keep the pick and say why instead (the owner, 2026-11-19).
        if (url.isNotEmpty() && next.isEmpty()) {
            note(needOne)
        } else {
            Wallpapers.setWebHostSelected(wallpaper, next)
            onPicked()
            note(defaultHint)
        }
    }
    SettingRow(R.string.ss_webhost, defaultHint, note, first) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // A focused chip scales up; these spacers are part of the scrollable content, so the
            // first and last chip keep room to grow instead of being clipped at the edge (2026-11-19).
            Spacer(Modifier.width(8.dp))
            Chip(
                stringResource(R.string.wh_all_agg),
                on = picked.size >= hosts.size && hosts.isNotEmpty(),
                onFocused = { note(defaultHint) },
                holdLeft = true,
                holdRight = hosts.isEmpty(),
            ) { toggle("") }
            hosts.forEachIndexed { i, h ->
                Chip(
                    webHostLabel(h, i),
                    on = h.url in picked,
                    onFocused = { note(defaultHint) },
                    holdRight = i == hosts.lastIndex,
                ) { toggle(h.url) }
            }
            Spacer(Modifier.width(8.dp))
        }
    }
}

/**
 * The Emby wallpaper's settings, in the order the owner asked for (2026-12-12): picture, name,
 * info, status time, player, background composition, corner dim, trailers. Kept in preferences,
 * so [rev] is bumped after a pick to redraw the tick — as with the hosts above.
 */
@Composable
private fun EmbyCarouselGroup(rev: Int, onPicked: () -> Unit, onPlayer: (String) -> Unit) {
    val hint = stringResource(R.string.wp_emby_carousel_hint)
    Group(hint) { note ->
        val current = remember(rev) { Emby.imageKind() }
        val nameMode = remember(rev) { Emby.nameMode() }
        val showInfo = remember(rev) { Emby.showInfo() }
        val showStatusBarTime = remember(rev) { Emby.showStatusBarTime() }
        val mode = remember(rev) { Emby.player() }
        val full = remember(rev) { Emby.fullBackground() }
        val dim = remember(rev) { Emby.showDim() }
        val trailer = remember(rev) { Emby.autoTrailer() }
        EmbySourcesRow(rev, note, onPicked, wallpaper = true, first = true)
        EmbyRefreshRow(rev, note, onPicked, wallpaper = true)
        Choices(
            R.string.wp_emby_carousel, hint, note,
            listOf("fanart" to R.string.wp_emby_art, "thumb" to R.string.wp_emby_thumb),
            current,
            { kind ->
                if (Emby.setImageKind(kind)) {
                    Wallpapers.embyChanged(clearPicture = true)
                    onPicked()
                }
            },
        )
        Choices(
            R.string.wp_emby_name, stringResource(R.string.wp_emby_name_hint), note,
            listOf(
                "logo" to R.string.wp_emby_name_logo,
                "text" to R.string.wp_emby_name_text,
                "off" to R.string.st_off,
            ),
            nameMode,
            { value ->
                Emby.setNameMode(value)
                Wallpapers.embyChanged(clearPicture = true)
                onPicked()
            },
        )
        Choices(
            R.string.wp_emby_show_info, stringResource(R.string.wp_emby_show_info_hint), note,
            listOf(true to R.string.st_on, false to R.string.st_off),
            showInfo,
            { on ->
                Emby.setShowInfo(on)
                Wallpapers.embyChanged(clearPicture = true)
                onPicked()
            },
        )
        Choices(
            R.string.wp_emby_show_status_time, stringResource(R.string.wp_emby_show_status_time_hint), note,
            listOf(true to R.string.st_on, false to R.string.st_off),
            showStatusBarTime,
            { on ->
                Emby.setShowStatusBarTime(on)
                onPicked()
            },
        )
        // The two chips open a picker over the sheet: choosing a player also closes it.
        Choices(
            R.string.wp_emby_player, stringResource(R.string.wp_emby_player_hint), note,
            listOf(
                "emby" to R.string.wp_emby_player_emby,
                "stream" to R.string.wp_emby_player_stream,
            ),
            mode,
            { value -> onPlayer(value) },
        )
        Choices(
            R.string.wp_emby_poster, stringResource(R.string.wp_emby_poster_hint), note,
            listOf(true to R.string.st_on, false to R.string.st_off),
            full,
            { on ->
                Emby.setFullBackground(on)
                Wallpapers.embyChanged()
                onPicked()
            },
        )
        Choices(
            R.string.wp_emby_dim, stringResource(R.string.wp_emby_dim_hint), note,
            listOf(true to R.string.st_on, false to R.string.st_off),
            dim,
            { on ->
                Emby.setShowDim(on)
                onPicked()
            },
        )
        Choices(
            R.string.wp_emby_dynamic, stringResource(R.string.wp_emby_dynamic_hint), note,
            listOf(true to R.string.st_on, false to R.string.st_off),
            trailer,
            { on ->
                Emby.setAutoTrailer(on)
                onPicked()
            },
        )
    }
}

/**
 * Film sources for both the wallpaper and the screensaver: TMDB Trending plus every added Emby
 * library, any number ticked at once. Shares the enabled set with the phone page, so a change
 * here is reflected there too. Any source can be unticked, including the last (the owner, 2026-12-23).
 */
@Composable
private fun EmbySourcesRow(
    rev: Int, note: (String?) -> Unit, onPicked: () -> Unit,
    wallpaper: Boolean, first: Boolean = false,
) {
    // Preferences are not Compose state: key the reads on [rev] so a pick redraws the ticks.
    val sources = remember(rev) { Emby.all() }
    val active = remember(rev) { Emby.activeIds(wallpaper) }
    val hint = stringResource(R.string.wp_emby_sources_hint)
    SettingRow(R.string.wp_emby_sources, hint, note, first) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Spacer(Modifier.width(8.dp))
            sources.forEachIndexed { i, c ->
                val label = if (c.kind == Emby.KIND_TMDB) stringResource(R.string.wp_emby_source_tmdb)
                            else c.name.ifBlank { c.base }.take(24)
                Chip(
                    label,
                    on = c.id in active,
                    onFocused = { note(hint) },
                    holdLeft = i == 0,
                    holdRight = i == sources.lastIndex,
                ) {
                    val chosen = Emby.activeIds(wallpaper)
                    val on = c.id in chosen
                    if (Emby.setActive(c.id, !on, wallpaper)) {
                        Wallpapers.embyChanged(clearPicture = true)
                        onPicked()
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
        }
    }
}

/** How often the film turns, shared by the wallpaper and the Emby screensaver. */
@Composable
private fun EmbyRefreshRow(
    rev: Int, note: (String?) -> Unit, onPicked: () -> Unit,
    wallpaper: Boolean, first: Boolean = false,
) {
    val sec = remember(rev) { Emby.refreshSeconds(wallpaper) }
    Choices(
        R.string.wp_emby_refresh, stringResource(R.string.wp_emby_refresh_hint), note,
        Emby.REFRESH_CHOICES.map { it to stringResource(R.string.wp_emby_seconds, it) },
        sec,
        { value ->
            Emby.setRefreshSeconds(value, wallpaper)
            onPicked()
        },
        first = first,
    )
}

/**
 * The list of players that can take a film in [mode], over the sheet. Auto comes first for Emby
 * links: it forces no package and lets every Emby app have a turn. Picking one closes the sheet.
 */
@Composable
private fun PlayerPicker(mode: String, onDismiss: () -> Unit, onPicked: () -> Unit) {
    val emby = mode == "emby"
    val players = remember(emby) {
        if (emby) Emby.installedPlayers() else Emby.installedStreamPlayers()
    }
    val current = if (emby) Emby.directPlayer() else Emby.streamPlayer()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    BackHandler(onBack = onDismiss)

    fun chosen() {
        Emby.setPlayer(mode)
        onPicked()
        onDismiss()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .dismissOnTap(onDismiss)
            .consumeTaps()
            .pickerKeys(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(780.dp)
                .liquidGlass(24.dp)
                .padding(horizontal = 26.dp, vertical = 20.dp),
        ) {
            BasicText(
                stringResource(if (emby) R.string.wp_emby_player_emby else R.string.wp_emby_player_stream),
                style = Type.Headline,
            )
            Spacer(Modifier.height(12.dp))
            if (players.isEmpty() && !emby) {
                BasicText(
                    stringResource(R.string.wp_emby_player_stream_none),
                    style = Type.Body.copy(color = panelText(Palette.SecondaryLabel)),
                )
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                var firstUsed = false
                if (emby) {
                    Chip(
                        stringResource(R.string.wp_emby_player_auto),
                        on = current.isBlank(),
                        focusRequester = first,
                        onFocused = { },
                        holdLeft = true,
                        holdRight = players.isEmpty(),
                    ) {
                        Emby.setAutoPlayer()
                        chosen()
                    }
                    firstUsed = true
                }
                players.forEachIndexed { i, app ->
                    Chip(
                        app.label,
                        on = current == app.packageName,
                        focusRequester = if (firstUsed) null else first,
                        onFocused = { },
                        holdLeft = !emby && i == 0,
                        holdRight = i == players.lastIndex,
                    ) {
                        if (emby) Emby.setDirectPlayer(app.packageName) else Emby.setStreamPlayer(app.packageName)
                        chosen()
                    }
                    firstUsed = true
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

/**
 * The sheet's pages, in the order Home is set up: its picture, its layout, the screensaver, the
 * system (including how Home feels), then parental controls. Split when the single scroll had
 * grown to about seven screens (owner, 2026-12-26).
 */
private enum class SheetTab(val label: Int) {
    Wallpaper(R.string.wp_wallpaper),
    Home(R.string.st_home_layout),
    Saver(R.string.wp_screensaver),
    System(R.string.st_tv_system),
    Parental(R.string.st_parental_controls),
}

/** A page tab: a pill like a chip but without its tick — the lit one is the page on screen. */
@Composable
private fun TabChip(
    label: String,
    on: Boolean,
    first: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onSelect: () -> Unit,
) {
    Pressable(
        onClick = onSelect,
        modifier = modifier,
        focusRequester = focusRequester,
        // No growth: the first and last chips stay flush with the cards below (owner, 2026-12-27).
        focusedScale = 1f,
        onKey = { e -> holdEdge(e, first, last) },
    ) { state ->
        // Focusing a tab switches the page at once; the white fill stays on the active tab after
        // focus moves down into the menu so it is distinct from the other four (owner, 2026-12-27).
        LaunchedEffect(state.focused) { if (state.focused) onSelect() }
        val bg by animateColorAsState(
            if (state.focused || on) Palette.Focus else Palette.Fill,
            tween(140, easing = Motion.EaseOut), label = "tab-bg",
        )
        val fg = if (state.focused || on) Palette.OnFocus else Palette.Label
        Row(
            Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(50)).drawBehind { drawRect(bg) }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            BasicText(label, style = Type.Body.copy(color = fg), maxLines = 1, softWrap = false)
        }
    }
}

/**
 * A card of setting rows, as in tvOS Settings. Descriptions under the rows are gone (owner,
 * 2026-12-27): the sheet stays compact and only the setting names and controls are shown.
 */
@Composable
private fun Group(note: String? = null, rows: @Composable ColumnScope.(note: (String?) -> Unit) -> Unit) {
    // No BringIntoViewResponder here: stretching a row's request down to the whole group made the
    // sheet scroll by one row, three rows or a sliver depending on where in the group the focus
    // sat (owner, 2026-12-23). latestBringIntoView keeps a fixed bottom margin.
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .smoothBackground(Color.White.copy(alpha = 0.05f), 16.dp),
        ) { rows { } }
    }
}

/** One row: the setting's name on the left, its control on the right, a hairline above all but the first. */
@Composable
private fun SettingRow(
    label: Int, hint: String?, note: (String?) -> Unit, first: Boolean = false,
    modifier: Modifier = Modifier, control: @Composable () -> Unit,
) {
    if (!first) Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(1.dp).background(Palette.Hairline))
    Row(
        modifier
            .fillMaxWidth()
            .height(58.dp)
            .padding(start = 18.dp, end = 10.dp)
            .onFocusChanged { if (it.hasFocus) note(hint) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(stringResource(label), style = Type.Body, modifier = Modifier.weight(1f), maxLines = 1)
        control()
    }
}

/** A row of chips for one of a few values. */
@Composable
private fun <T> Choices(
    label: Int,
    hint: String?,
    note: (String?) -> Unit,
    options: List<Pair<T, Any>>,
    current: T,
    choose: (T) -> Unit,
    first: Boolean = false,
    modifier: Modifier = Modifier,
) {
    SettingRow(label, hint, note, first, modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            options.forEachIndexed { i, (value, text) ->
                Chip(
                    if (text is Int) stringResource(text) else text.toString(),
                    on = current == value,
                    holdLeft = i == 0,
                    holdRight = i == options.lastIndex,
                ) { choose(value) }
            }
        }
    }
}

/**
 * How fast videos play (AerialSettings.videoSpeed): one setting for every video surface — the
 * aerial film and the owner's videos as the wallpaper, either as the screensaver — so the slider
 * is shown wherever one of them is in use. Focus the row, then Left and Right step it a tenth of
 * a speed between 0.5× and 1.5×; the change reaches the playing film at once (VideoSpeed).
 */
@Composable
private fun SpeedRow(note: (String?) -> Unit, hint: String, first: Boolean = false) {
    if (!first) Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(1.dp).background(Palette.Hairline))
    Pressable(
        onClick = {},
        focusedScale = 1f,
        modifier = Modifier.fillMaxWidth().height(58.dp),
        onKey = { e ->
            val code = e.nativeKeyEvent.keyCode
            if (code != NativeKeyEvent.KEYCODE_DPAD_LEFT && code != NativeKeyEvent.KEYCODE_DPAD_RIGHT) return@Pressable false
            if (e.type == KeyEventType.KeyDown) {
                val next = AerialSettings.videoSpeed +
                    (if (code == NativeKeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1) * AerialSettings.VIDEO_SPEED_STEP
                val kept = next < AerialSettings.MIN_VIDEO_SPEED - 0.001f || next > AerialSettings.MAX_VIDEO_SPEED + 0.001f
                if (kept) Sounds.limit() else Sounds.step()
                AerialSettings.chooseVideoSpeed(next)
            }
            true
        },
    ) { state ->
        // Read here, not passed in: a step from the keys has the row and the film behind Home
        // move at once, without a round trip through the sheet's state.
        val atSpeed = AerialSettings.videoSpeed
        val focused = state.focused
        val fg = if (focused) Palette.OnFocus else Palette.Label
        val track by animateColorAsState(if (focused) Palette.Focus else Palette.Fill, tween(140, easing = Motion.EaseOut), label = "speed-bg")
        // The pill turns near-white under focus, so the fill must turn with it (dark on light) or
        // white-on-white hides the notch — the owner, 2026-11-05.
        val fill by animateColorAsState(if (focused) Palette.OnFocus else Color.White, tween(140, easing = Motion.EaseOut), label = "speed-fill")
        val fraction by animateFloatAsState(
            ((atSpeed - AerialSettings.MIN_VIDEO_SPEED) / (AerialSettings.MAX_VIDEO_SPEED - AerialSettings.MIN_VIDEO_SPEED)).coerceIn(0f, 1f),
            spring(dampingRatio = 1f, stiffness = 700f),
            label = "speed",
        )
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 18.dp, end = 16.dp)
                .onFocusChanged { if (it.hasFocus) note(hint) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BasicText(stringResource(R.string.wp_speed), style = Type.Body, modifier = Modifier.weight(1f), maxLines = 1)
            Row(
                Modifier.smoothBackground(track, 14.dp).height(40.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Canvas(Modifier.size(width = 180.dp, height = 6.dp)) {
                    val r = CornerRadius(size.height / 2)
                    drawRoundRect(fill.copy(alpha = 0.3f), cornerRadius = r)
                    drawRoundRect(fill, size = Size(size.width * fraction, size.height), cornerRadius = r)
                }
                BasicText(
                    String.format(java.util.Locale.US, "%.1f×", atSpeed),
                    style = Type.Body.copy(color = fg),
                    modifier = Modifier.width(46.dp),
                )
            }
        }
    }
}

/** Parental PIN on or off; either way goes through the PIN pad (issue #10). */
@Composable
private fun PinChoice(onPin: (on: Boolean) -> Unit, onFocused: (() -> Unit)? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(false to R.string.st_pin_off, true to R.string.st_pin_on).forEachIndexed { i, (on, label) ->
            Chip(
                stringResource(label), on = AerialSettings.pinSet == on, onFocused = onFocused,
                holdLeft = i == 0, holdRight = i == 1,
            ) {
                if (AerialSettings.pinSet != on) onPin(on)
            }
        }
    }
}

/**
 * A chip at a row's edge keeps the key that points out of that row: without this, Compose's focus
 * search finds no neighbour in the direction and jumps to a chip on another row (the owner,
 * 2026-11-19). Returning true consumes the key before that search runs; the other direction is
 * left alone, so Left/Right still move inside the row. A held key only sounds once.
 */
private fun holdEdge(e: KeyEvent, holdLeft: Boolean, holdRight: Boolean): Boolean {
    val held = when (e.nativeKeyEvent.keyCode) {
        NativeKeyEvent.KEYCODE_DPAD_LEFT -> holdLeft
        NativeKeyEvent.KEYCODE_DPAD_RIGHT -> holdRight
        else -> false
    }
    if (held && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) Sounds.limit()
    return held
}

/**
 * The wallpaper row is the topmost focusable row of the sheet. Up from it finds no neighbour in
 * the sheet and Compose hands the focus to Home behind it — the remote then appears to lose focus
 * (the owner, 2026-12-14). Consume Up on this row so focus stays on the card; Down still reaches
 * the rows beneath. Only the sheet's own wallpaper row uses this, not the pickers over it.
 */
private fun holdTop(e: KeyEvent, hold: Boolean): Boolean {
    if (!hold) return false
    val held = e.nativeKeyEvent.keyCode == NativeKeyEvent.KEYCODE_DPAD_UP
    if (held && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) Sounds.limit()
    return held
}

/** A pill to pick one of a few options: a check on the chosen one, white when focused. */
@Composable
private fun Chip(
    label: String, on: Boolean, onFocused: (() -> Unit)? = null, pad: Dp = 20.dp,
    holdLeft: Boolean = false, holdRight: Boolean = false,
    focusRequester: FocusRequester? = null, onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    Pressable(
        onClick = onClick,
        modifier = modifier,
        focusRequester = focusRequester,
        focusedScale = 1.06f,
        onLongClick = onLongClick,
        onKey = { e -> holdEdge(e, holdLeft, holdRight) },
    ) { state ->
        if (onFocused != null) LaunchedEffect(state.focused) { if (state.focused) onFocused() }
        val bg by animateColorAsState(
            when {
                state.focused -> Palette.Focus
                on -> Palette.FillStrong
                else -> Palette.Fill
            },
            tween(140, easing = Motion.EaseOut), label = "chip-bg",
        )
        val fg = if (state.focused) Palette.OnFocus else Palette.Label
        Row(
            Modifier.clip(RoundedCornerShape(50)).drawBehind { drawRect(bg) }.height(40.dp).padding(horizontal = pad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (on) GlyphIcon(Glyph.Check, fg, 14.dp)
            // One line always: in a row that runs out of width a label used to wrap into a
            // vertical stack of single characters rather than being shortened.
            BasicText(label, style = Type.Body.copy(color = fg), maxLines = 1, softWrap = false)
        }
    }
}

/** A pill that does something rather than choosing a value: white when focused, a glyph after its label. */
@Composable
private fun ActionChip(
    label: String,
    glyph: Glyph,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    Pressable(
        onClick = onClick,
        focusRequester = focusRequester,
        focusedScale = 1.06f,
        // The only control in its row: Left/Right would otherwise hunt for a neighbour on another
        // row and land there (the owner, 2026-11-19).
        onKey = { e -> holdEdge(e, true, true) },
    ) { state ->
        val bg by animateColorAsState(if (state.focused) Palette.Focus else Palette.FillStrong, tween(140, easing = Motion.EaseOut), label = "action-bg")
        val fg = if (state.focused) Palette.OnFocus else Palette.Label
        Row(
            Modifier.clip(RoundedCornerShape(50)).drawBehind { drawRect(bg) }.height(40.dp).padding(start = 20.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // A wallpaper's name can be long (an uploaded photo, a film's file name): keep the
            // pill from pushing the row's own title off the screen.
            BasicText(
                label,
                style = Type.Body.copy(color = fg),
                modifier = Modifier.widthIn(max = 260.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            GlyphIcon(glyph, fg, 18.dp)
        }
    }
}

/** The kinds of screensaver, one row of chips: the labels are kept short so all seven fit. */
@Composable
private fun ScreensaverKind(
    onStart: () -> Unit,
    upTab: FocusRequester,
    onPreviewHint: (FocusRequester) -> Unit,
    onPreviewFocus: (FocusRequester) -> Unit,
) {
    val kinds = listOf(
        ScreensaverMode.FlipClock to R.string.ss_flipclock,
        ScreensaverMode.Aerial to R.string.ss_aerial,
        ScreensaverMode.Videos to R.string.ss_videos,
        ScreensaverMode.Photos to R.string.ss_photos,
        ScreensaverMode.Webhost to R.string.ss_webhost,
        ScreensaverMode.Emby to R.string.ss_emby,
        ScreensaverMode.System to R.string.ss_system,
    )
    val focus = remember { Array(kinds.size) { FocusRequester() } }
    SettingRow(R.string.ss_kind, null, note = {}, first = true) {
        // Tighter gaps than the other rows: seven chips have to fit beside the title.
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(6.dp))
            kinds.forEachIndexed { i, (mode, label) ->
                Chip(
                    stringResource(label),
                    on = Wallpapers.screensaver == mode,
                    onFocused = {
                        if (Wallpapers.saverPreviewHintNeeded()) onPreviewHint(focus[i])
                    },
                    pad = 12.dp,
                    holdLeft = i == 0,
                    holdRight = i == kinds.lastIndex,
                    focusRequester = focus[i],
                    // Long press OK previews the focused kind, without needing a separate button.
                    onLongClick = {
                        if (Wallpapers.screensaver != mode) Wallpapers.chooseScreensaver(mode)
                        onPreviewFocus(focus[i])
                        onStart()
                    },
                    // Up from any type chip returns to the Screensaver tab, not a neighbour.
                    modifier = Modifier.focusProperties { up = upTab },
                ) { Wallpapers.chooseScreensaver(mode) }
            }
            Spacer(Modifier.width(6.dp))
        }
    }
}

@Composable
private fun PhoneCard(url: String?, qr: ImageBitmap?) {
    Column(Modifier.width(220.dp).padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(176.dp).smoothBackground(Color.White, 18.dp).padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (qr != null) {
                Image(qr, contentDescription = null, contentScale = ContentScale.Fit, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize())
            } else {
                GlyphIcon(Glyph.Offline, Color.Black.copy(alpha = 0.35f), 40.dp)
            }
        }
        Spacer(Modifier.height(14.dp))
        BasicText(stringResource(R.string.wp_phone_title), style = Type.Headline)
        Spacer(Modifier.height(4.dp))
        BasicText(
            stringResource(if (url != null) R.string.wp_phone_body else R.string.wp_phone_offline),
            style = Type.Caption.copy(color = panelText(Palette.SecondaryLabel), textAlign = androidx.compose.ui.text.style.TextAlign.Center),
        )
        if (url != null) {
            Spacer(Modifier.height(6.dp))
            // The whole fixed address, to type into a computer's browser.
            BasicText(url.removePrefix("http://"), style = Type.Caption.copy(color = panelText(Palette.SecondaryLabel)))
        }
    }
}

/** The sheet's top edge sits just below the large clock's digits, with a small breathing gap. */
val SheetHeight = 340.dp
private val SheetCorner = 30.dp

/** "Each App": one of Home's first tiles, by its place, with the picture it has now. */
@Composable
private fun PerAppRow(
    slot: Int,
    label: String,
    chip: String,
    note: (String?) -> Unit,
    first: Boolean,
    focusRequester: FocusRequester? = null,
    onPick: () -> Unit,
) {
    if (!first) Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(1.dp).background(Palette.Hairline))
    Row(
        Modifier
            .fillMaxWidth()
            .height(58.dp)
            .padding(start = 18.dp, end = 10.dp)
            .onFocusChanged { if (it.hasFocus) note(null) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            stringResource(R.string.wp_per_app_row, slot, label),
            style = Type.Body,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ActionChip(chip, Glyph.ChevronRight, onPick, focusRequester = focusRequester)
    }
}

/**
 * The pictures one of Home's first tiles may take, in the order its picker shows them: the
 * wallpaper row's spread, with "Follow Tile" itself left out. Shared with the tile rows, which
 * name their current choice from this very list — so a row says exactly the title of the card
 * that was picked, instead of the button's own "选择" (the owner, 2026-11-12).
 */
@Composable
private fun perAppChoices(): List<Wallpaper> {
    val all = Wallpapers.items
    val rotateTitle = stringResource(R.string.wp_photos_rotate)
    val videosTitle = stringResource(R.string.wp_videos_rotate)
    val dailyTitle = stringResource(R.string.wp_daily_latest)
    return remember(all, rotateTitle, videosTitle, dailyTitle) {
        // Live films, the image host, the Emby library, My Photos (and their rotation with two or
        // more), My Videos (and each film), the day's photo, the built-ins, the inputs last.
        // Emby belongs here as much as in the main row: a tile given the library shows the
        // current film's still, re-baked on each turn (the wallpaper engine already handles a
        // per-app Emby in embyWanted/setPerApp/embyChanged); the picker just never listed it.
        buildList {
            addAll(all.filter { it.kind == WallpaperKind.Live })
            addAll(all.filter { it.kind == WallpaperKind.Webhost })
            addAll(all.filter { it.kind == WallpaperKind.Emby })
            val photos = all.filter { it.kind == WallpaperKind.Photo }
            if (photos.size > 1) add(Wallpaper(Wallpapers.ROTATE_PHOTOS, WallpaperKind.Photo, rotateTitle))
            addAll(photos)
            val videos = all.filter { it.kind == WallpaperKind.Video && it.id != Wallpapers.VIDEOS }
            if (videos.isNotEmpty()) add(Wallpaper(Wallpapers.VIDEOS, WallpaperKind.Video, videosTitle))
            addAll(videos)
            // "Daily Photo" is a choice, not a photo on disk: it always follows the newest one.
            // The dated cards below only exist once a picture has been downloaded, and a tile
            // that wants the daily photo must be able to ask for it before that (owner, 2026-11-13).
            add(Wallpaper(Wallpapers.LATEST_DAILY, WallpaperKind.Daily, dailyTitle))
            addAll(all.filter { it.kind == WallpaperKind.Daily })
            addAll(all.filter { it.kind == WallpaperKind.Builtin && it.id != Wallpapers.PER_APP })
            addAll(all.filter { it.kind == WallpaperKind.Source })
        }
    }
}

/**
 * One tile's picker: "Follow App" first (it bakes nothing — Home shows the focused app's art),
 * then the same spread the wallpaper row offers. Anything else shows a still: the bake takes a
 * film's poster or its last stopped frame, an input's and the aerial's stand-in picture.
 */
@Composable
private fun PerAppPicker(
    slot: Int,
    label: String,
    choices: List<Wallpaper>,
    chosen: String?,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    BackHandler(onBack = onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .dismissOnTap(onDismiss)
            .consumeTaps()
            .pickerKeys(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(780.dp)
                .liquidGlass(24.dp)
                .padding(horizontal = 26.dp, vertical = 20.dp),
        ) {
            // Which app sits in that tile just now: the picture stays with the tile, not the app.
            BasicText(
                stringResource(R.string.wp_per_app_title, slot, label),
                style = Type.Headline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            LazyRow(
                modifier = Modifier.pickerRowRoom(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(start = 14.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
            ) {
                item(key = "inherit") {
                    InheritCard(selected = chosen == null, focusRequester = first) { onPick(null) }
                }
                items(choices, key = { it.id }) { wp ->
                    WallpaperCard(wp, null, onFocused = {}, selected = wp.id == chosen) { onPick(wp.id) }
                }
            }
        }
    }
}

/**
 * Which of the owner's videos the screensaver plays: all of them in turn, or one on a loop until
 * another is picked or it is deleted (VideosSaver falls back to all when the film is gone).
 */
@Composable
private fun SaverVideoPicker(onDismiss: () -> Unit) {
    val films = remember(Wallpapers.items) {
        Wallpapers.items.filter { it.kind == WallpaperKind.Video && it.id != Wallpapers.VIDEOS }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    BackHandler(onBack = onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .dismissOnTap(onDismiss)
            .consumeTaps()
            .pickerKeys(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(780.dp)
                .liquidGlass(24.dp)
                .padding(horizontal = 26.dp, vertical = 20.dp),
        ) {
            BasicText(stringResource(R.string.ss_saver_video), style = Type.Headline)
            Spacer(Modifier.height(12.dp))
            LazyRow(
                modifier = Modifier.pickerRowRoom(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(start = 14.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
            ) {
                item(key = "all") {
                    InheritCard(
                        selected = Wallpapers.screensaverVideo == null,
                        focusRequester = first,
                        onClick = { Wallpapers.chooseScreensaverVideo(null); onDismiss() },
                        label = R.string.ss_saver_video_all,
                    )
                }
                items(films, key = { it.id }) { film ->
                    val id = film.id.removePrefix(Wallpapers.VIDEO_PREFIX)
                    WallpaperCard(film, null, onFocused = {}, selected = Wallpapers.screensaverVideo == id) {
                        Wallpapers.chooseScreensaverVideo(id); onDismiss()
                    }
                }
            }
        }
    }
}

/**
 * Keep a picker's focus inside its own row: Up/Down had no focusable target inside the dialog, so
 * Android's focus search fell through to the sheet underneath it (owner, 2026-12-27). Swallowing
 * those two keys here leaves Left/Right and OK to the row.
 */
private fun Modifier.pickerKeys(): Modifier = onPreviewKeyEvent { e ->
    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    e.nativeKeyEvent.keyCode == NativeKeyEvent.KEYCODE_DPAD_UP ||
        e.nativeKeyEvent.keyCode == NativeKeyEvent.KEYCODE_DPAD_DOWN
}

/**
 * Room for a picker's first card to grow into. The first card takes focus as the picker opens and
 * [Pressable] scales it by 8%; with only 4 dp of leading padding the row clipped the left edge of
 * its white frame (owner, 2026-11-14). The row is moved back by the same amount it gained, so the
 * cards stay where they were under the titles; the vertical clip leaves room for the zoom too.
 */
private fun Modifier.pickerRowRoom(): Modifier = offset(x = (-10).dp).drawWithContent {
    val focusRoom = 16.dp.toPx()
    clipRect(top = -focusRoom, bottom = size.height + focusRoom) {
        this@drawWithContent.drawContent()
    }
}

/** The default card: the tile takes no picture of its own, so Home follows the focused app's artwork. */
@Composable
private fun InheritCard(selected: Boolean, focusRequester: FocusRequester?, label: Int = R.string.wp_per_app_inherit, onClick: () -> Unit) {
    Pressable(onClick = onClick, focusRequester = focusRequester, focusedScale = 1.08f) { state ->
        Box(
            Modifier
                .width(168.dp)
                .height(94.dp)
                .smoothBackground(Palette.Fill, CardCorner)
                .smoothBorder(
                    if (state.focused || selected) 3.dp else 1.dp,
                    when {
                        state.focused -> Palette.Focus
                        selected -> Palette.Focus.copy(alpha = 0.55f)
                        else -> Palette.Hairline
                    },
                    CardCorner,
                ),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                stringResource(label),
                style = Type.Caption.copy(color = panelText(Palette.SecondaryLabel)),
            )
        }
    }
}

/**
 * How much of the screen's bottom the settled sheet hides whole: its height less its rounded top
 * corners, under which Home shows. Home drew all of itself under the opaque sheet every frame,
 * three full-screen layers and the tiles that nobody sees (Xiaomi MiTV-MFTR0).
 */
val SheetCovers = SheetHeight - SheetCorner
