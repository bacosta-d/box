// 基于 mochi-compose v0.6.6（Apache-2.0）的 picker/MochiColorPicker.kt 适配到 prism。
package io.github.prism.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** 颜色选择器的默认值 */
public object PrismColorPickerDefaults {
    /** 色块直径 */
    val WellSize = 28.dp

    /** 最近使用最多记几个 */
    const val RecentCount: Int = 8
}

/**
 * 颜色选择面板（iOS 的 UIColorPickerViewController，按 mochi-compose 的颜色选择器移植）：
 * 顶上分段切换「网格 / 色谱 / 滑块」，下面是可选的不透明度滑块、原色/当前色双半对比块、
 * 十六进制色值输入与最近使用横向列表。可直接嵌入页面，也可放进 [PrismModalSheet]。
 *
 * @param color 当前颜色
 * @param onColorChange 颜色变化时回调
 * @param supportsAlpha 是否允许调整不透明度
 * @param presets 固定色块，排在「最近使用」之前
 * @param initialRecents 初始最近使用色
 */
@Composable
public fun PrismColorPicker(
    color: Color,
    onColorChange: (Color) -> Unit,
    modifier: Modifier = Modifier,
    supportsAlpha: Boolean = true,
    presets: List<Color> = emptyList(),
    initialRecents: List<Color> = emptyList(),
) {
    val colors = LocalPrismColors.current
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var spectrumModelIndex by rememberSaveable { mutableIntStateOf(0) }
    var sliderMode by rememberSaveable { mutableIntStateOf(0) }

    val change by rememberUpdatedState(onColorChange)
    val currentColorProp by rememberUpdatedState(color)
    val session = remember {
        val initModel = SpectrumModel.entries[spectrumModelIndex.coerceIn(0, SpectrumModel.entries.lastIndex)]
        ColorPickerSession(color, initModel, supportsAlpha)
    }
    session.syncExternal(color, supportsAlpha)

    val recents = remember { mutableStateListOf<Color>().apply { addAll(initialRecents) } }
    // 颜色停稳后记入最近使用，拖动过程中不会塞满中间色。
    LaunchedEffect(color, supportsAlpha) {
        delay(450)
        val normalized = if (supportsAlpha) color else color.copy(alpha = 1f)
        if (normalized.alpha <= 0f) return@LaunchedEffect
        val targetArgb = normalized.toArgb()
        recents.removeAll { it.toArgb() == targetArgb }
        recents.add(0, normalized)
        while (recents.size > PrismColorPickerDefaults.RecentCount) recents.removeAt(recents.lastIndex)
    }

    val focusManager = LocalFocusManager.current
    var hexFocused by remember { mutableStateOf(false) }
    val commitFromControl: (Color) -> Unit = { next ->
        if (hexFocused) focusManager.clearFocus()
        change(next)
    }
    val swatches = colorWellSwatches(presets, recents, supportsAlpha)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PrismSegmentedControl(
            options = listOf("网格", "色谱", "滑块"),
            selected = mode.coerceIn(0, 2),
            onSelect = { mode = it },
            modifier = Modifier.fillMaxWidth(),
        )
        Crossfade(
            targetState = mode.coerceIn(0, 2),
            modifier = Modifier.fillMaxWidth(),
            animationSpec = PrismMotionTokens.Fade,
            label = "pickerMode",
        ) { m ->
            when (m) {
                0 -> ColorGrid(session.opaqueColor) { commitFromControl(session.selectGridColor(it)) }
                1 -> ColorSpectrum(session, spectrumModelIndex, { spectrumModelIndex = it }, commitFromControl)
                else -> ColorSlidersSection(session, sliderMode, { sliderMode = it }, commitFromControl)
            }
        }
        if (supportsAlpha) {
            val opaque = session.opaqueColor
            LabeledChannelSlider(
                label = "不透明度",
                shown = (session.alpha * 100).roundToInt().toLong(),
                suffix = "%",
                value = session.alpha,
                gradientStops = listOf(opaque.copy(alpha = 0f), opaque),
                thumbColor = opaque,
                onChange = { commitFromControl(session.updateAlpha(it)) },
                checkerboard = true,
            )
        }
        ColorPickerBottomBar(
            session = session,
            supportsAlpha = supportsAlpha,
            recents = swatches,
            onCommitFromHex = { change(it) },
            onCommitFromSwatch = commitFromControl,
            onHexFocusChange = { hexFocused = it },
        )
    }
}

/** 12×10 色块网格：内层圆角裁切，外层不裁切以完整承载同心选中框与浮起放大镜 */
@Composable
private fun ColorGrid(selected: Color, onPick: (Color) -> Unit) {
    val colors = LocalPrismColors.current
    val cols = GridCols
    val rows = GridRows
    val gridColors = StaticGridColors
    val gridBitmap = StaticGridBitmap
    val sel = remember(selected) { gridColors.indexOfFirst { it.toArgb() == selected.toArgb() } }
    val shape = squircle(PickerCorner)
    val outlineColor = colors.outlineVariant.copy(alpha = 0.5f)
    val currentPick by rememberUpdatedState(onPick)
    val haptics = rememberPrismHaptics()
    val currentHaptics by rememberUpdatedState(haptics)
    val loupe = remember { ColorLoupeState() }
    var loupeColor by remember { mutableStateOf(selected) }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(cols / rows.toFloat())
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    var lastIdx = -1
                    fun pickAt(p: Offset) {
                        if (size.width <= 0 || size.height <= 0) return
                        val c = (p.x / size.width * cols).toInt().coerceIn(0, cols - 1)
                        val r = (p.y / size.height * rows).toInt().coerceIn(0, rows - 1)
                        val idx = r * cols + c
                        if (idx != lastIdx) {
                            currentHaptics.tick()
                            lastIdx = idx
                            val picked = gridColors[idx]
                            loupeColor = picked
                            currentPick(picked)
                        }
                    }
                    loupe.show(down.position, size.width.toFloat(), size.height.toFloat())
                    try {
                        pickAt(down.position)
                        while (true) {
                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) {
                                ch.consume()
                                break
                            }
                            ch.consume()
                            loupe.move(ch.position, size.width.toFloat(), size.height.toFloat())
                            pickAt(ch.position)
                        }
                    } finally {
                        loupe.hide()
                    }
                }
            },
    ) {
        Spacer(
            Modifier
                .fillMaxSize()
                .border(0.5.dp, outlineColor, shape)
                .clip(shape)
                .drawWithCache {
                    val dst = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
                    onDrawBehind { drawImage(gridBitmap, dstSize = dst, filterQuality = FilterQuality.None) }
                },
        )
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val scratch = Path()
                    val cw = size.width / cols
                    val ch = size.height / rows
                    val borderW = 2.5.dp.toPx()
                    val hairW = 0.75.dp.toPx()
                    val borderStroke = Stroke(borderW)
                    val hairStroke = Stroke(hairW)
                    val innerR = 4.dp.toPx()
                    val outerCornerR = (PickerCorner.toPx() - borderW / 2f).coerceAtLeast(innerR)
                    onDrawBehind {
                        if (sel < 0) return@onDrawBehind
                        val col = sel % cols
                        val row = sel / cols
                        val cellRect = Rect(col * cw, row * ch, (col + 1) * cw, (row + 1) * ch)
                        val tl = if (col == 0 && row == 0) outerCornerR else innerR
                        val tr = if (col == cols - 1 && row == 0) outerCornerR else innerR
                        val br = if (col == cols - 1 && row == rows - 1) outerCornerR else innerR
                        val bl = if (col == 0 && row == rows - 1) outerCornerR else innerR

                        if (gridColors[sel].luminance() > 0.72f) {
                            val outerHairR = (PickerCorner.toPx() - hairW / 2f).coerceAtLeast(innerR)
                            val midHairR = innerR + borderW / 2f
                            scratch.rewind()
                            scratch.addRoundRect(
                                RoundRect(
                                    left = cellRect.left + hairW / 2f,
                                    top = cellRect.top + hairW / 2f,
                                    right = cellRect.right - hairW / 2f,
                                    bottom = cellRect.bottom - hairW / 2f,
                                    topLeftCornerRadius = CornerRadius(if (col == 0 && row == 0) outerHairR else midHairR),
                                    topRightCornerRadius = CornerRadius(if (col == cols - 1 && row == 0) outerHairR else midHairR),
                                    bottomRightCornerRadius = CornerRadius(if (col == cols - 1 && row == rows - 1) outerHairR else midHairR),
                                    bottomLeftCornerRadius = CornerRadius(if (col == 0 && row == rows - 1) outerHairR else midHairR),
                                ),
                            )
                            drawPath(scratch, Color.Black.copy(alpha = 0.45f), style = hairStroke)

                            val insetInner = borderW + hairW / 2f
                            if (cellRect.width > insetInner * 2f && cellRect.height > insetInner * 2f) {
                                val minR = 2.dp.toPx()
                                scratch.rewind()
                                scratch.addRoundRect(
                                    RoundRect(
                                        left = cellRect.left + insetInner,
                                        top = cellRect.top + insetInner,
                                        right = cellRect.right - insetInner,
                                        bottom = cellRect.bottom - insetInner,
                                        topLeftCornerRadius = CornerRadius((tl - borderW / 2f).coerceAtLeast(minR)),
                                        topRightCornerRadius = CornerRadius((tr - borderW / 2f).coerceAtLeast(minR)),
                                        bottomRightCornerRadius = CornerRadius((br - borderW / 2f).coerceAtLeast(minR)),
                                        bottomLeftCornerRadius = CornerRadius((bl - borderW / 2f).coerceAtLeast(minR)),
                                    ),
                                )
                                drawPath(scratch, Color.Black.copy(alpha = 0.45f), style = hairStroke)
                            }
                        }

                        scratch.rewind()
                        scratch.addRoundRect(
                            RoundRect(
                                left = cellRect.left + borderW / 2f,
                                top = cellRect.top + borderW / 2f,
                                right = cellRect.right - borderW / 2f,
                                bottom = cellRect.bottom - borderW / 2f,
                                topLeftCornerRadius = CornerRadius(tl),
                                topRightCornerRadius = CornerRadius(tr),
                                bottomRightCornerRadius = CornerRadius(br),
                                bottomLeftCornerRadius = CornerRadius(bl),
                            ),
                        )
                        drawPath(scratch, Color.White, style = borderStroke)
                    }
                },
        )
        ColorLoupeOverlay(loupe, loupeColor, Modifier.fillMaxSize())
    }
}

internal fun gridColors(cols: Int, rows: Int): List<Color> {
    val out = ArrayList<Color>(cols * rows)
    for (c in 0 until cols) {
        val v = 1f - c / (cols - 1f)
        out += Color(v, v, v)
    }
    for (r in 1 until rows) {
        val l = 0.16f + (r - 1) * (0.78f / (rows - 2))
        val s = if (r < rows / 2) 1f else 1f - (r - rows / 2) * 0.06f
        for (c in 0 until cols) out += Color(hslToArgb((200f + c * 30f) % 360f, s, l.coerceIn(0f, 1f)))
    }
    return out
}

@Composable
private fun ColorSlidersSection(
    session: ColorPickerSession,
    sliderMode: Int,
    onSliderModeChange: (Int) -> Unit,
    onCommitColor: (Color) -> Unit,
) {
    val clampedMode = sliderMode.coerceIn(0, 1)
    val currentCommit by rememberUpdatedState(onCommitColor)
    val opaque = session.opaqueColor

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PrismSegmentedControl(
            options = SliderModeLabels,
            selected = clampedMode,
            onSelect = onSliderModeChange,
            modifier = Modifier.fillMaxWidth(),
            height = 32.dp,
        )
        Crossfade(
            targetState = clampedMode,
            modifier = Modifier.fillMaxWidth(),
            animationSpec = PrismMotionTokens.Fade,
            label = "pickerSliders",
        ) { subMode ->
            if (subMode == 0) {
                val r = opaque.red
                val g = opaque.green
                val b = opaque.blue
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LabeledChannelSlider(
                        "红色",
                        (r * 255).roundToInt().toLong(),
                        "",
                        r,
                        listOf(Color(0f, g, b), Color(1f, g, b)),
                        opaque,
                        onChange = { currentCommit(session.updateRgb(red = it)) },
                    )
                    LabeledChannelSlider(
                        "绿色",
                        (g * 255).roundToInt().toLong(),
                        "",
                        g,
                        listOf(Color(r, 0f, b), Color(r, 1f, b)),
                        opaque,
                        onChange = { currentCommit(session.updateRgb(green = it)) },
                    )
                    LabeledChannelSlider(
                        "蓝色",
                        (b * 255).roundToInt().toLong(),
                        "",
                        b,
                        listOf(Color(r, g, 0f), Color(r, g, 1f)),
                        opaque,
                        onChange = { currentCommit(session.updateRgb(blue = it)) },
                    )
                }
            } else {
                val h = session.hue
                val s = session.hsbS
                val v = session.hsbV
                val dispV = v.coerceAtLeast(0.18f)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LabeledChannelSlider(
                        "色相",
                        h.roundToInt().toLong(),
                        "°",
                        (h / 360f).coerceIn(0f, 1f),
                        RainbowStops,
                        Color(hsvToArgb(h.mod(360f), 1f, 1f)),
                        onChange = { currentCommit(session.updateHsb(newHue = it * 360f)) },
                    )
                    LabeledChannelSlider(
                        "饱和度",
                        (s * 100).roundToInt().toLong(),
                        "%",
                        s,
                        listOf(Color(hsvToArgb(h, 0f, dispV)), Color(hsvToArgb(h, 1f, dispV))),
                        opaque,
                        onChange = { currentCommit(session.updateHsb(newS = it)) },
                    )
                    LabeledChannelSlider(
                        "明度",
                        (v * 100).roundToInt().toLong(),
                        "%",
                        v,
                        listOf(Color.Black, Color(hsvToArgb(h, s, 1f))),
                        opaque,
                        onChange = { currentCommit(session.updateHsb(newV = it)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorPickerBottomBar(
    session: ColorPickerSession,
    supportsAlpha: Boolean,
    recents: List<Color>,
    onCommitFromHex: (Color) -> Unit,
    onCommitFromSwatch: (Color) -> Unit,
    onHexFocusChange: (Boolean) -> Unit,
) {
    val colors = LocalPrismColors.current
    val haptics = rememberPrismHaptics()
    val currentSwatchCommit by rememberUpdatedState(onCommitFromSwatch)
    val borderColor = colors.outlineVariant.copy(alpha = 0.5f)
    val previewShape = squircle(PickerCorner)
    val currentColor = session.currentColor
    val initialColor = session.initialColor
    val hasChanged = currentColor.toArgb() != initialColor.toArgb()

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(previewShape)
                .border(0.5.dp, borderColor, previewShape),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                if (!hasChanged) {
                    if (currentColor.alpha < 1f) drawCheckerRect(1.dp.toPx())
                    drawRect(currentColor)
                } else {
                    val halfW = size.width / 2f
                    if (initialColor.alpha < 1f || currentColor.alpha < 1f) drawCheckerRect(1.dp.toPx())
                    drawRect(initialColor, topLeft = Offset.Zero, size = Size(halfW, size.height))
                    drawRect(currentColor, topLeft = Offset(halfW, 0f), size = Size(size.width - halfW, size.height))
                    drawLine(borderColor, Offset(halfW, 0f), Offset(halfW, size.height), 0.5.dp.toPx())
                }
            }
            if (hasChanged) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures {
                                haptics.tick()
                                currentSwatchCommit(session.revertToInitial(supportsAlpha))
                            }
                        }
                        .semantics {
                            role = Role.Button
                            contentDescription = "还原初始颜色"
                            onClick {
                                haptics.tick()
                                currentSwatchCommit(session.revertToInitial(supportsAlpha))
                                true
                            }
                        },
                )
            }
        }

        HexInputPill(session, supportsAlpha, onCommitFromHex, onHexFocusChange)

        val shownRecents = recents.take(PrismColorPickerDefaults.RecentCount)
        if (shownRecents.isNotEmpty()) {
            Box(Modifier.width(1.dp).height(28.dp).background(colors.outlineVariant.copy(alpha = 0.6f)))
            val scrollState = rememberScrollState()
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                shownRecents.forEach { c ->
                    RecentColorSwatch(
                        color = c,
                        selected = c.toArgb() == currentColor.toArgb(),
                        borderColor = borderColor,
                        onClick = {
                            if (c.toArgb() != currentColor.toArgb()) haptics.tick()
                            currentSwatchCommit(session.selectFullColor(c, supportsAlpha))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HexInputPill(
    session: ColorPickerSession,
    supportsAlpha: Boolean,
    onCommitColor: (Color) -> Unit,
    onFocusChange: (Boolean) -> Unit,
) {
    val colors = LocalPrismColors.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val currentCommit by rememberUpdatedState(onCommitColor)
    val currentFocusCb by rememberUpdatedState(onFocusChange)
    val formatted = formatHexDigits(session.rgbArgb, session.alpha, supportsAlpha)
    var focused by remember { mutableStateOf(false) }
    var dirtyText by remember { mutableStateOf(false) }
    var lastEditRgb by remember { mutableIntStateOf(session.rgbArgb) }
    var lastEditAlpha by remember { mutableFloatStateOf(session.alpha) }
    var fieldValue by remember { mutableStateOf(TextFieldValue(formatted, TextRange(formatted.length))) }

    if (!focused && fieldValue.text != formatted) {
        SideEffect { fieldValue = TextFieldValue(formatted, TextRange(formatted.length)) }
    } else if (focused && (session.rgbArgb != lastEditRgb || session.alpha != lastEditAlpha)) {
        // 用户在聚焦期间去拖动了色板/滑块：丢弃半成品文本标记，让失焦后直接跟随新拾取色
        SideEffect {
            dirtyText = false
            lastEditRgb = session.rgbArgb
            lastEditAlpha = session.alpha
        }
    }

    fun commitOnFinish() {
        if (dirtyText) {
            dirtyText = false
            parseCommittedHex(fieldValue.text, supportsAlpha)?.let { parsed ->
                val updated = session.applyParsedHex(parsed, supportsAlpha)
                lastEditRgb = session.rgbArgb
                lastEditAlpha = session.alpha
                currentCommit(updated)
            }
        }
        val clean = formatHexDigits(session.rgbArgb, session.alpha, supportsAlpha)
        fieldValue = TextFieldValue(clean, TextRange(clean.length))
    }

    val trackBg = colors.onSurface.copy(alpha = if (colors.dark) 0.24f else 0.12f)
    val outline = if (focused) colors.primary else colors.outlineVariant.copy(alpha = 0.45f)
    val hexStyle = remember { PrismType.Footnote.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum", color = colors.onSurface) }

    Row(
        Modifier
            .width(if (supportsAlpha) 106.dp else 90.dp)
            .height(36.dp)
            .clip(CircleShape)
            .background(trackBg)
            .border(if (focused) 1.dp else 0.5.dp, outline, CircleShape)
            .pointerInput(Unit) { detectTapGestures { focusRequester.requestFocus() } }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (!fieldValue.text.startsWith("0x", ignoreCase = true)) {
            Text("#", style = hexStyle, color = colors.onSurfaceVariant)
        }
        BasicTextField(
            value = fieldValue,
            onValueChange = { incoming ->
                if (incoming.composition != null) {
                    fieldValue = incoming
                } else {
                    val sanitized = editingHexDigits(incoming.text, supportsAlpha)
                    val sel = TextRange(
                        incoming.selection.start.coerceIn(0, sanitized.length),
                        incoming.selection.end.coerceIn(0, sanitized.length),
                    )
                    fieldValue = TextFieldValue(sanitized, sel)
                    dirtyText = true
                    parseRealtimeHex(sanitized, supportsAlpha)?.let { parsed ->
                        val updated = session.applyParsedHex(parsed, supportsAlpha)
                        lastEditRgb = session.rgbArgb
                        lastEditAlpha = session.alpha
                        dirtyText = false
                        currentCommit(updated)
                    }
                }
            },
            singleLine = true,
            textStyle = hexStyle,
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = {
                commitOnFinish()
                focusManager.clearFocus()
            }),
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = "十六进制色值" }
                .focusRequester(focusRequester)
                .onFocusChanged { st ->
                    val wasFocused = focused
                    focused = st.isFocused
                    if (wasFocused != st.isFocused) currentFocusCb(st.isFocused)
                    if (!wasFocused && st.isFocused) {
                        dirtyText = false
                        lastEditRgb = session.rgbArgb
                        lastEditAlpha = session.alpha
                        fieldValue = fieldValue.copy(selection = TextRange(0, fieldValue.text.length))
                    } else if (wasFocused && !st.isFocused) {
                        commitOnFinish()
                    }
                },
        )
    }
}

@Composable
private fun RecentColorSwatch(color: Color, selected: Boolean, borderColor: Color, onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    val currentClick by rememberUpdatedState(onClick)
    val ringColor = colors.primary
    val selState = animateFloatAsState(if (selected) 1f else 0f, PrismMotionTokens.Settle, label = "recentSel")
    Box(
        Modifier
            .height(44.dp)
            .width(34.dp)
            .pointerInput(color) { detectTapGestures { currentClick() } }
            .semantics {
                role = Role.Button
                this.selected = selected
                contentDescription = "最近使用颜色"
                onClick {
                    currentClick()
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Spacer(
            Modifier
                .size(32.dp)
                .drawWithCache {
                    val outerR = size.minDimension / 2f
                    val ringW = 2.dp.toPx()
                    val ringGap = 2.dp.toPx()
                    val borderW = 0.5.dp.toPx()
                    val ringStroke = Stroke(ringW)
                    val borderStroke = Stroke(borderW)
                    val clip = Path()
                    onDrawBehind {
                        val sel = selState.value.coerceIn(0f, 1f)
                        if (sel > 0.01f) drawCircle(ringColor.copy(alpha = sel), outerR - ringW / 2f, style = ringStroke)
                        val discR = (outerR - (ringW + ringGap) * sel).coerceAtLeast(0f)
                        val checkerR = (discR - 1.dp.toPx()).coerceAtLeast(0f)
                        if (color.alpha < 1f && checkerR > 0f) {
                            clip.rewind()
                            clip.addOval(Rect(center, checkerR))
                            drawCheckerCircle(checkerR, clip)
                        }
                        drawCircle(color, radius = discR)
                        drawCircle(borderColor, radius = (discR - borderW / 2f).coerceAtLeast(0f), style = borderStroke)
                    }
                },
        )
    }
}

internal fun DrawScope.drawCheckerCircle(radius: Float, clip: Path) {
    clipPath(clip) {
        drawCircle(Color.White, radius)
        val cell = radius / 2f
        for (i in -2 until 2) {
            for (j in -2 until 2) {
                if ((i + j) % 2 == 0) continue
                drawRect(Color(0xFFCCCCCC), Offset(center.x + i * cell, center.y + j * cell), Size(cell, cell))
            }
        }
    }
}

internal fun DrawScope.drawCheckerRect(inset: Float) {
    val left = inset
    val top = inset
    val right = (size.width - inset).coerceAtLeast(left)
    val bottom = (size.height - inset).coerceAtLeast(top)
    if (right <= left || bottom <= top) return
    drawRect(Color.White, Offset(left, top), Size(right - left, bottom - top))
    val cell = 8.dp.toPx()
    var y = top
    var row = 0
    while (y < bottom) {
        var x = if (row % 2 == 0) left else left + cell
        val h = cell.coerceAtMost(bottom - y)
        while (x < right) {
            drawRect(Color(0xFFCCCCCC), Offset(x, y), Size(cell.coerceAtMost(right - x), h))
            x += cell * 2
        }
        y += cell
        row++
    }
}

private val SliderModeLabels = listOf("RGB", "HSB")
private const val GridCols = 12
private const val GridRows = 10
private val StaticGridColors: List<Color> by lazy { gridColors(GridCols, GridRows) }
private val StaticGridBitmap by lazy {
    val pixels = IntArray(GridCols * GridRows) { i -> StaticGridColors[i].toArgb() }
    pickerBitmap(GridCols, GridRows, pixels)
}
