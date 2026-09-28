package com.connected.palm.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.connected.palm.R

// --- Scanner/position semantic colors (existing) ---
val Good = Color(0xFF2F9E44)
val Adjust = Color(0xFFE8A317)
val Idle = Color(0xFF7A7A7A)
val Danger = Color(0xFF9B2226)

// --- DESIGN.md attendance-state semantics: surface / border-icon / ink triples ---
// Verified / Present (biometric match)
val VerifiedSurface = Color(0xFFE7F4EE)
val VerifiedBorder = Color(0xFF1B4D3E)
val VerifiedInk = Color(0xFF0B281F)

// Fallback / Pending Sync (QR / queued)
val FallbackSurface = Color(0xFFFEF3E7)
val FallbackBorder = Color(0xFFD35400)
val FallbackInk = Color(0xFF6E2900)

// Absent / Action Required
val AbsentSurface = Color(0xFFFDE8E8)
val AbsentBorder = Color(0xFFB91C1C)
val AbsentInk = Color(0xFF600A0A)

// Hardware attached / ready — solid high-chroma status dot
val HardwareReady = Color(0xFF00875A)

// --- Color tokens, taken verbatim from DESIGN.md's YAML frontmatter (the literal token
// export) rather than the prose section's slightly different shorthand for the same palette. ---
private val LightColors = lightColorScheme(
    primary = Color(0xFF003629),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF1B4D3E),
    onPrimaryContainer = Color(0xFF8ABDA9),
    inversePrimary = Color(0xFF9ED1BD),
    secondary = Color(0xFFA23F00),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFC7127),
    onSecondaryContainer = Color(0xFF5C2000),
    tertiary = Color(0xFF16342A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF2D4B40),
    onTertiaryContainer = Color(0xFF99BAAB),
    background = Color(0xFFF5FBF5),
    onBackground = Color(0xFF171D1A),
    surface = Color(0xFFF5FBF5),
    onSurface = Color(0xFF171D1A),
    surfaceVariant = Color(0xFFDEE4DF),
    onSurfaceVariant = Color(0xFF404945),
    surfaceTint = Color(0xFF376757),
    inverseSurface = Color(0xFF2C322E),
    inverseOnSurface = Color(0xFFECF2ED),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    outline = Color(0xFF707974),
    outlineVariant = Color(0xFFC0C9C3),
    surfaceBright = Color(0xFFF5FBF5),
    surfaceDim = Color(0xFFD5DBD6),
    surfaceContainer = Color(0xFFE9EFEA),
    surfaceContainerHigh = Color(0xFFE4EAE4),
    surfaceContainerHighest = Color(0xFFDEE4DF),
    surfaceContainerLow = Color(0xFFEFF5F0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
)

// DESIGN.md defines no dark-mode palette (the app targets bright outdoor use, not dark
// mode) — this keeps the previous placeholder scheme's structure but pulls the brand hue
// from the YAML's own inverse-tone roles so a device set to dark theme doesn't clash with
// the new light palette. A real dark redesign would need its own Decision/DESIGN pass.
private val DarkColors = darkColorScheme(
    primary = Color(0xFF9ED1BD),
    secondary = Color(0xFFFFB595),
)

// --- Typography: Plus Jakarta Sans, bundled as a static resource (see res/font) rather
// than fetched via the Google Fonts downloadable-font provider, since this app must render
// correctly offline in the field (rural/low-connectivity classrooms) and a first-run network
// fetch is not guaranteed there. ---
@OptIn(ExperimentalTextApi::class)
val PlusJakartaSans = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    Font(R.font.plus_jakarta_sans, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(800))),
)

// Mapping from DESIGN.md's named scale to the closest M3 Typography slot:
//   numeral-counter (44/800) -> displayMedium   headline-xl (32/800) -> displaySmall
//   headline-lg (24/700)     -> headlineMedium  headline-sm (20/700) -> headlineSmall
//   body-xl (19/600)         -> titleMedium     body-lg (17/500)     -> bodyLarge
//   body-md (15/500)         -> bodyMedium      label-lg (14/700)    -> labelLarge
//   label-md (13/700)        -> labelMedium
// Slots DESIGN.md doesn't name (displayLarge, headlineLarge, titleLarge, titleSmall,
// bodySmall, labelSmall) keep M3's default sizes but still switch to Plus Jakarta Sans so
// nothing in the app silently falls back to the system font.
private val DefaultTypography = Typography()

val ConnectEdTypography = Typography(
    displayLarge = DefaultTypography.displayLarge.copy(fontFamily = PlusJakartaSans),
    displayMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 44.sp,
        lineHeight = 48.sp,
        letterSpacing = (-0.03).em,
    ),
    displaySmall = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.02).em,
    ),
    headlineLarge = DefaultTypography.headlineLarge.copy(fontFamily = PlusJakartaSans),
    headlineMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.01).em,
    ),
    headlineSmall = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = DefaultTypography.titleLarge.copy(fontFamily = PlusJakartaSans),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 26.sp,
    ),
    titleSmall = DefaultTypography.titleSmall.copy(fontFamily = PlusJakartaSans),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodySmall = DefaultTypography.bodySmall.copy(fontFamily = PlusJakartaSans),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.04.em,
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.02.em,
    ),
    labelSmall = DefaultTypography.labelSmall.copy(fontFamily = PlusJakartaSans),
)

// --- Shapes: DESIGN.md's `rounded` scale (sm/DEFAULT/md/lg/xl) mapped onto M3's
// extraSmall..extraLarge slots. ---
val ConnectEdShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun ConnectEdPalmTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ConnectEdTypography,
        shapes = ConnectEdShapes,
        content = content,
    )
}
