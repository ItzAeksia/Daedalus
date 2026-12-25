package io.github.itzaeksia.daedalus.theme

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.itzaeksia.daedalus.R
import io.github.itzaeksia.daedalus.data.ReadingFont
import io.github.itzaeksia.daedalus.data.Settings

/** A [Palette] as Compose colours. */
@Immutable
class Shades(palette: Palette) {
    val dark = palette.dark
    val bg = Color(palette.bg)
    val surface = Color(palette.surface)
    val raised = Color(palette.raised)
    val line = Color(palette.line)
    val text = Color(palette.text)
    val muted = Color(palette.muted)
    val main = Color(palette.main)
    val link = Color(palette.link)
    val pop = Color(palette.pop)
    val warn = Color(palette.warn)
    val bad = Color(palette.bad)
    val onAccent = Color(palette.onAccent)
    val gradient: List<Color> = palette.gradient.map(::Color)

    /** The same gradient, a little darker, for white text to sit on. */
    val shadedGradient: Brush =
        Brush.linearGradient(gradient.map { Color.Black.copy(alpha = Palette.GRADIENT_SHADE).compositeOver(it) })
    val bars: Brush = Brush.horizontalGradient(listOf(link, main, pop))
}

val LocalShades = staticCompositionLocalOf { Shades(Palette.NIGHT) }

object Fonts {
    private val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold)

    @OptIn(ExperimentalTextApi::class)
    private fun variable(file: Int) = FontFamily(
        weights.map { Font(file, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight))) },
    )

    val heading = variable(R.font.bricolage)
    private val literata = variable(R.font.literata)
    private val jetbrains = variable(R.font.jetbrains_mono)
    private val atkinson = FontFamily(Font(R.font.atkinson, FontWeight.Normal), Font(R.font.atkinson_bold, FontWeight.Bold))

    fun of(font: ReadingFont): FontFamily = when (font) {
        ReadingFont.PHONE -> FontFamily.Default
        ReadingFont.LITERATA -> literata
        ReadingFont.ATKINSON -> atkinson
        ReadingFont.JETBRAINS -> jetbrains
    }
}

private fun typography(body: FontFamily): Typography {
    // Every digit the same width, so amounts line up under each other.
    val digits = "tnum"
    fun heading(size: Int, weight: FontWeight) =
        TextStyle(fontFamily = Fonts.heading, fontWeight = weight, fontSize = size.sp, lineHeight = 1.15.em, letterSpacing = (-0.012).em, fontFeatureSettings = digits)
    fun text(size: Int, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = body, fontWeight = weight, fontSize = size.sp, lineHeight = 1.4.em, fontFeatureSettings = digits)
    return Typography(
        displayLarge = heading(50, FontWeight.ExtraBold),
        displayMedium = heading(40, FontWeight.ExtraBold),
        displaySmall = heading(32, FontWeight.Bold),
        headlineLarge = heading(30, FontWeight.ExtraBold),
        headlineMedium = heading(26, FontWeight.Bold),
        headlineSmall = heading(22, FontWeight.Bold),
        titleLarge = heading(20, FontWeight.Bold),
        titleMedium = heading(17, FontWeight.SemiBold),
        titleSmall = heading(15, FontWeight.SemiBold),
        bodyLarge = text(16),
        bodyMedium = text(14),
        bodySmall = text(13),
        labelLarge = text(15, FontWeight.Bold),
        labelMedium = text(13, FontWeight.Bold),
        labelSmall = text(12, FontWeight.Bold),
    )
}

@Composable
fun DaedalusTheme(settings: Settings, palette: Palette, content: @Composable () -> Unit) {
    val shades = remember(palette) { Shades(palette) }
    val typography = remember(settings.font) { typography(Fonts.of(settings.font)) }
    val scheme = remember(shades) {
        (if (shades.dark) darkColorScheme() else lightColorScheme()).copy(
            primary = shades.main, onPrimary = shades.onAccent,
            primaryContainer = shades.raised, onPrimaryContainer = shades.text,
            secondary = shades.link, onSecondary = shades.bg,
            secondaryContainer = shades.raised, onSecondaryContainer = shades.text,
            tertiary = shades.pop, onTertiary = shades.bg,
            background = shades.bg, onBackground = shades.text,
            surface = shades.surface, onSurface = shades.text,
            surfaceVariant = shades.raised, onSurfaceVariant = shades.muted,
            surfaceTint = shades.main,
            surfaceContainerLowest = shades.bg, surfaceContainerLow = shades.surface, surfaceContainer = shades.surface,
            surfaceContainerHigh = shades.surface, surfaceContainerHighest = shades.raised,
            outline = shades.muted, outlineVariant = shades.line,
            error = shades.bad, onError = shades.bg,
        )
    }
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalShades provides shades,
        LocalDensity provides Density(density.density, density.fontScale * settings.textScale),
        LocalTextSelectionColors provides TextSelectionColors(shades.main, shades.main.copy(alpha = 0.35f)),
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
