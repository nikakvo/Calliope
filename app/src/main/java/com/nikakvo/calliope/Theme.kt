// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope

import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.material3.SliderState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Calliope's own colours ("neon muse"): no dynamic colour, the look is the brand. */
@Immutable
data class CalliopeColors(
    val dark: Boolean,
    val background: Color,
    val banner: Color,
    val bannerOutline: Color,
    val glow: Color,
    val card: Color,
    val outline: Color,
    val outlineStrong: Color,
    val tonal: Color,
    val onTonal: Color,
    val text: Color,
    val textSecondary: Color,
    val name: Color,
    val primary: Color,
    val tabVoices: Color,
    val tabCatalog: Color,
    val tabTest: Color,
    val tabSettings: Color,
    val divider: Color,
    val green: Color,
    val orange: Color,
    val red: Color,
    val warnContainer: Color,
    val onWarn: Color,
    val delete: Color,
    val deleteOutline: Color,
    val info: Color,
    val gradientStart: Color,
    val gradientEnd: Color,
    val onGradient: Color,
    val highlight: Color,
    val languages: List<Color>,
)

val DarkColors = CalliopeColors(
    dark = true,
    background = Color(0xFF0D0B17), banner = Color(0xFF17132B), bannerOutline = Color(0xFF3A2F6E),
    glow = Color(0x2E785AFF), card = Color(0xFF1A1630), outline = Color(0xFF2E2650), outlineStrong = Color(0xFF3A3358),
    tonal = Color(0xFF2C2350), onTonal = Color(0xFFE9E2FF),
    text = Color(0xFFE6E1F5), textSecondary = Color(0xFFA39CBE), name = Color(0xFFF4EBDD), primary = Color(0xFFB48CFF),
    tabVoices = Color(0xFFB48CFF), tabCatalog = Color(0xFF6EA8FF), tabTest = Color(0xFF4FD8C4), tabSettings = Color(0xFFFFB86B),
    divider = Color(0xFF241F38),
    green = Color(0xFF5BE0A0), orange = Color(0xFFFFB86B), red = Color(0xFFFF7A8A),
    warnContainer = Color(0xFF3A2A14), onWarn = Color(0xFFFFCB8A), delete = Color(0xFFFF9AAE), deleteOutline = Color(0xFF4A2B3A),
    info = Color(0xFF7FC4FF),
    gradientStart = Color(0xFF6EA8FF), gradientEnd = Color(0xFFA77BFF), onGradient = Color(0xFF0D0B17),
    highlight = Color(0xFF4A3B86),
    languages = listOf(
        Color(0xFF5BE0A0), Color(0xFFFFD66B), Color(0xFF6EA8FF), Color(0xFFFFB86B),
        Color(0xFF4FD8C4), Color(0xFFB48CFF), Color(0xFFFF7FBF), Color(0xFFFF9A7A),
    ),
)

/** Same structure, darker accents so text keeps at least 4.5:1 on the light surfaces. */
val LightColors = CalliopeColors(
    dark = false,
    background = Color(0xFFF6F4FB), banner = Color(0xFFFFFFFF), bannerOutline = Color(0xFFCFC3F2),
    glow = Color(0x226A3FD6), card = Color(0xFFFFFFFF), outline = Color(0xFFE1DAF2), outlineStrong = Color(0xFFCEC5E6),
    tonal = Color(0xFFEBE4FF), onTonal = Color(0xFF2E1F66),
    text = Color(0xFF1C1830), textSecondary = Color(0xFF5B5474), name = Color(0xFF3A2470), primary = Color(0xFF6A3FD6),
    tabVoices = Color(0xFF6A3FD6), tabCatalog = Color(0xFF2B5FC4), tabTest = Color(0xFF0B7468), tabSettings = Color(0xFF9A5200),
    divider = Color(0xFFE6E0F3),
    green = Color(0xFF167A4A), orange = Color(0xFF9A5200), red = Color(0xFFB3261E),
    warnContainer = Color(0xFFFFEFD9), onWarn = Color(0xFF6E4100), delete = Color(0xFFB0284A), deleteOutline = Color(0xFFEBC3CE),
    info = Color(0xFF1C64A8),
    gradientStart = Color(0xFF6EA8FF), gradientEnd = Color(0xFFA77BFF), onGradient = Color(0xFF14102A),
    highlight = Color(0xFFD9CCFF),
    languages = listOf(
        Color(0xFF167A4A), Color(0xFF7D6200), Color(0xFF2B5FC4), Color(0xFF9A5200),
        Color(0xFF0B7468), Color(0xFF6A3FD6), Color(0xFFB1306B), Color(0xFFAE4426),
    ),
)

val LocalCalliopeColors = staticCompositionLocalOf { DarkColors }

object C {
    val colors: CalliopeColors @Composable get() = LocalCalliopeColors.current
}

/** Stable colour of a language (hash of the language code into the fixed palette). */
fun languageColorIndex(code: String): Int {
    var h = 13545
    for (ch in code.lowercase()) h = h * 31 + ch.code
    h = h xor (h ushr 16)
    h *= 0x45d9f3b
    h = h xor (h ushr 16)
    return (h.toUInt() % 8u).toInt()
}

@Composable
fun langColor(code: String): Color = C.colors.languages[languageColorIndex(code)]

/** Theme chosen in Settings: 0 = follow the system, 1 = dark, 2 = light. Set from the settings at start. */
object ThemeMode {
    var mode by mutableIntStateOf(0)
}

@Composable
fun isDarkTheme(): Boolean = when (ThemeMode.mode) {
    1 -> true
    2 -> false
    else -> isSystemInDarkTheme()
}

@Composable
fun CalliopeTheme(content: @Composable () -> Unit) {
    val c = if (isDarkTheme()) DarkColors else LightColors
    val scheme = if (c.dark) darkColorScheme(
        primary = c.primary, onPrimary = Color(0xFF1A0E3D), primaryContainer = c.tonal, onPrimaryContainer = c.onTonal,
        secondary = c.tabCatalog, secondaryContainer = c.tonal, onSecondaryContainer = c.onTonal,
        tertiary = c.tabTest, background = c.background, onBackground = c.text, surface = c.background, onSurface = c.text,
        surfaceVariant = c.card, onSurfaceVariant = c.textSecondary, surfaceContainer = c.card, surfaceContainerHigh = c.banner,
        surfaceContainerHighest = c.tonal, surfaceContainerLow = c.card, outline = c.outlineStrong, outlineVariant = c.outline,
        error = c.delete, errorContainer = Color(0xFF3A1830), onErrorContainer = c.delete,
    ) else lightColorScheme(
        primary = c.primary, onPrimary = Color.White, primaryContainer = c.tonal, onPrimaryContainer = c.onTonal,
        secondary = c.tabCatalog, secondaryContainer = c.tonal, onSecondaryContainer = c.onTonal,
        tertiary = c.tabTest, background = c.background, onBackground = c.text, surface = c.background, onSurface = c.text,
        surfaceVariant = c.card, onSurfaceVariant = c.textSecondary, surfaceContainer = c.card, surfaceContainerHigh = c.banner,
        surfaceContainerHighest = c.tonal, surfaceContainerLow = c.card, outline = c.outlineStrong, outlineVariant = c.outline,
        error = c.delete, errorContainer = Color(0xFFFFE4EA), onErrorContainer = c.delete,
    )
    CompositionLocalProvider(LocalCalliopeColors provides c) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

// ---- icons (the stroke icons of the design, 24x24 viewport) -----------------------

private fun strokeIcon(name: String, vararg paths: String): ImageVector {
    val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    for (p in paths) {
        b.addPath(
            pathData = addPathNodes(p), stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }
    return b.build()
}

private fun fillIcon(name: String, vararg paths: String): ImageVector {
    val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    for (p in paths) b.addPath(pathData = addPathNodes(p), fill = SolidColor(Color.Black))
    return b.build()
}

object CIcons {
    val Voices = strokeIcon("voices", "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3z", "M5 11a7 7 0 0 0 14 0M12 18v3")
    val Catalog = strokeIcon("catalog", "M7 18a4 4 0 0 1-.6-8A6 6 0 0 1 18 9a4 4 0 0 1-1 9", "M12 12v8M9 17l3 3 3-3")
    val Test = strokeIcon("test", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z", "M10 8.5v7l6-3.5z")
    val Settings = strokeIcon(
        "settings", "M4 6h10M18 6h2M4 12h4M12 12h8M4 18h12",
        "M16 4a2 2 0 1 0 0 4a2 2 0 1 0 0-4z", "M10 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4z", "M18 16a2 2 0 1 0 0 4a2 2 0 1 0 0-4z",
    )
    val Import = strokeIcon("import", "M12 15V3M7 8l5-5 5 5M4 15v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4")
    val Search = strokeIcon("search", "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14z", "M21 21l-5-5")
    val ChevronDown = strokeIcon("chevron_down", "M6 9l6 6 6-6")
    val ChevronUp = strokeIcon("chevron_up", "M6 15l6-6 6 6")
    val ChevronRight = strokeIcon("chevron_right", "M9 6l6 6-6 6")
    val Back = strokeIcon("back", "M19 12H5M12 19l-7-7 7-7")
    val Warning = strokeIcon("warning", "M12 3l10 18H2z", "M12 10v5M12 18v0.5")
    val Book = strokeIcon("book", "M4 5a2 2 0 0 1 2-2h13v16H6a2 2 0 0 0-2 2z", "M4 19V5M8 7h7")
    val Gauge = strokeIcon("gauge", "M4 16a8 8 0 1 1 16 0", "M12 16l4-5")
    val Info = strokeIcon("info", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z", "M12 11v6M12 7.5v0.5")
    val Close = strokeIcon("close", "M6 6l12 12M18 6L6 18")
    val Play = fillIcon("play", "M8 5.5v13l11-6.5z")
    val Stop = fillIcon("stop", "M7 7h10v10H7z")
}

// ---- building blocks --------------------------------------------------------------

/** Card: 22 dp radius on the card colour, optional coloured outline. */
@Composable
fun CCard(
    modifier: Modifier = Modifier, outline: Color? = null, container: Color = C.colors.card,
    padding: PaddingValues = PaddingValues(14.dp), content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = container,
        border = outline?.let { BorderStroke(1.dp, it) },
    ) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

/** Upper-case card title (READING, ENGINE, MEASURED ...). */
@Composable
fun CardTitle(text: String, color: Color = C.colors.primary) {
    Text(text.uppercase(), color = color, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
}

@Composable
fun Secondary(text: String, modifier: Modifier = Modifier, color: Color = C.colors.textSecondary) {
    Text(text, modifier = modifier, color = color, fontSize = 12.5.sp, lineHeight = 18.sp)
}

/** Main action: gradient pill with a soft glow (Speak, Browse all languages). */
@Composable
fun GradientButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    height: Dp = 52.dp, icon: ImageVector? = null,
) {
    val c = C.colors
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .height(height)
            .shadow(if (enabled) 14.dp else 0.dp, shape, ambientColor = c.gradientEnd, spotColor = c.gradientEnd)
            .clip(shape)
            .background(
                if (enabled) Brush.horizontalGradient(listOf(c.gradientStart, c.gradientEnd))
                else SolidColor(c.outlineStrong),
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val fg = if (enabled) c.onGradient else c.textSecondary
            icon?.let { Icon(it, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp)) }
            Text(text, color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

enum class PillStyle { TONAL, OUTLINE, DELETE, INFO }

/** Flat pill button, 38-40 dp high, 48 dp touch area. */
@Composable
fun Pill(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, style: PillStyle = PillStyle.OUTLINE,
    enabled: Boolean = true, icon: ImageVector? = null, iconTint: Color? = null,
) {
    val c = C.colors
    val (bg, fg, border) = when (style) {
        PillStyle.TONAL -> Triple(c.tonal, c.onTonal, c.tonal)
        PillStyle.OUTLINE -> Triple(Color.Transparent, c.text, c.outlineStrong)
        PillStyle.DELETE -> Triple(Color.Transparent, c.delete, c.deleteOutline)
        PillStyle.INFO -> Triple(if (c.dark) Color(0xFF1E3354) else Color(0xFFDDEBFF), if (c.dark) Color(0xFFDCEBFF) else Color(0xFF16406E), Color.Transparent)
    }
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 40.dp),
        shape = RoundedCornerShape(50), border = BorderStroke(1.dp, if (enabled) border else c.outline),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = bg, contentColor = fg, disabledContentColor = c.textSecondary),
        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 0.dp),
    ) {
        icon?.let {
            Icon(it, contentDescription = null, tint = iconTint ?: fg, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Round icon button with an outline (sample play, Stop). */
@Composable
fun CircleIconButton(
    icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    size: Dp = 40.dp, tint: Color = C.colors.primary, enabled: Boolean = true,
) {
    val c = C.colors
    Box(
        modifier
            .size(maxOf(size, 48.dp))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick)
            .then(Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(size).clip(CircleShape).border(1.dp, c.outlineStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = description, tint = if (enabled) tint else c.textSecondary, modifier = Modifier.size(size * 0.42f))
        }
    }
}

@Composable
fun Dot(color: Color, size: Dp = 9.dp, glow: Boolean = false) {
    Box(
        Modifier
            .size(size)
            .then(if (glow) Modifier.drawBehind {
                drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.45f), Color.Transparent), radius = this.size.minDimension), radius = this.size.minDimension)
            } else Modifier)
            .clip(CircleShape)
            .background(color),
    )
}

/** "BG" style code badge in the language colour. */
@Composable
fun CodeBadge(code: String, size: Dp = 42.dp) {
    val col = langColor(code)
    Box(
        Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(col.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(code.uppercase().take(3), color = col, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

/** Small badge (Loaded ...). */
@Composable
fun SmallBadge(text: String, bg: Color, fg: Color) {
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(10.dp)) {
        Text(text, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

/** Filter chip, 34 dp high. */
@Composable
fun CChip(text: String, selected: Boolean, onClick: () -> Unit, dot: Color? = null, enabled: Boolean = true) {
    val c = C.colors
    val selBg = dot?.copy(alpha = 0.16f) ?: c.tonal
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(17.dp),
        color = if (selected) selBg else Color.Transparent,
        border = BorderStroke(1.dp, if (selected) (dot?.copy(alpha = 0.6f) ?: c.primary.copy(alpha = 0.6f)) else c.outline),
        modifier = Modifier.heightIn(min = 34.dp),
    ) {
        Row(
            Modifier.height(34.dp).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            dot?.let { Dot(it, 8.dp) }
            Text(text, color = if (selected) c.text else c.text.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** Warning container (slow voice, restricted background...). */
@Composable
fun WarnBox(text: String, modifier: Modifier = Modifier) {
    val c = C.colors
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.warnContainer).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(CIcons.Warning, contentDescription = null, tint = c.onWarn, modifier = Modifier.size(16.dp))
        Text(text, color = c.onWarn, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}

/** Row with a coloured icon tile, title, subtitle and chevron (opens a sub-screen). */
@Composable
fun NavRow(icon: ImageVector, tint: Color, title: String, subtitle: String, onClick: () -> Unit) {
    val c = C.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Secondary(subtitle)
        }
        Icon(CIcons.ChevronRight, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
    }
}

/** Setting with a switch; the whole row toggles. */
@Composable
fun SwitchRow(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit, accent: Color = C.colors.primary) {
    val c = C.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Switch) { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 15.sp)
            hint?.let { Secondary(it) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = accent, checkedThumbColor = if (c.dark) Color(0xFF1A0E3D) else Color.White,
                uncheckedTrackColor = c.tonal, uncheckedBorderColor = c.outlineStrong, uncheckedThumbColor = c.textSecondary,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
/** Slider with the title left and the value right, hint below the title. */
@Composable
fun SliderRow(
    title: String, value: String, hint: String?, v: Float, range: ClosedFloatingPointRange<Float>, steps: Int,
    accent: Color = C.colors.primary, onChange: (Float) -> Unit,
) {
    val c = C.colors
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = c.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(value, color = accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        hint?.let { Secondary(it) }
        val colors = SliderDefaults.colors(
            thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = c.tonal,
            activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
        )
        // Thin track and a round thumb (design), no stop indicator or ticks
        val state = remember(steps, range) { SliderState(v, steps, range) }
        SideEffect { if (state.value != v) state.value = v }
        val frac = ((v - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
        Slider(
            state = state, onValueChange = { state.value = it; onChange(it) }, colors = colors,
            thumb = { Box(Modifier.size(20.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(accent)) },
            track = {
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    val y = size.height / 2
                    drawLine(c.tonal, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), size.height, StrokeCap.Round)
                    drawLine(accent, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width * frac, y), size.height, StrokeCap.Round)
                }
            },
        )
    }
}

/** Sub-screen with a top app bar and back (dictionary, benchmark, about, licenses, guide). */
@Composable
fun SubScreen(title: String, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    val c = C.colors
    Column(Modifier.fillMaxSize().background(c.background)) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(CIcons.Back, contentDescription = "Back", tint = c.text) }
            } else Spacer(Modifier.width(16.dp))
            Text(title, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.fillMaxSize(), content = content)
    }
}

/** The app icon (art) in a rounded square. */
@Composable
fun AppIcon(size: Dp, radius: Dp, glow: Boolean = false) {
    val c = C.colors
    Image(
        painterResource(R.drawable.calliope_art), contentDescription = null,
        modifier = Modifier
            .size(size)
            .then(if (glow) Modifier.shadow(28.dp, RoundedCornerShape(radius), ambientColor = c.gradientEnd, spotColor = c.gradientEnd) else Modifier)
            .clip(RoundedCornerShape(radius)),
    )
}

@Composable
fun LinkText(text: String, onClick: () -> Unit, color: Color = C.colors.primary) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(text, color = color, fontSize = 14.sp, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
    }
}

@Composable
fun CenteredTitle(text: String) {
    Text(text, color = C.colors.text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}
