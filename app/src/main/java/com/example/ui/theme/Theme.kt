package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class AppThemeMode(val label: String) {
    LIGHT("Light Pastel"),
    DARK("Soft Dark"),
    AMOLED("AMOLED Black")
}

enum class AppAccentColor(val label: String, val color: Color) {
    PRIMARY_BLUE("Sky Blue", Color(0xFF1D8CF8)),
    NAVY("Deep Navy", Color(0xFF1B2158)),
    VIOLET("Soft Violet", Color(0xFF7C5CFF)),
    MINT("Fresh Mint", Color(0xFF1E9E6B)),
    CORAL("Rose Pink", Color(0xFFE0579E))
}

data class TxtPadExtendedColors(
    val isDark: Boolean,
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val cardSurface: Color,
    val secondarySurface: Color,
    val inactiveSurface: Color,
    val border: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val mutedText: Color,
    val yellowCard: Color,
    val pinkCard: Color,
    val purpleCard: Color,
    val blueCard: Color,
    val selectedBlue: Color,
    val ctaNavy: Color,
    val accent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color
)

val LocalTxtPadColors = staticCompositionLocalOf {
    TxtPadExtendedColors(
        isDark = false,
        backgroundTop = TxtPadColors.LightBackground,
        backgroundBottom = TxtPadColors.LightBackgroundBottom,
        cardSurface = TxtPadColors.LightSurface,
        secondarySurface = TxtPadColors.LightSecondarySurface,
        inactiveSurface = TxtPadColors.LightInactiveSurface,
        border = TxtPadColors.LightBorder,
        primaryText = TxtPadColors.LightPrimaryText,
        secondaryText = TxtPadColors.LightSecondaryText,
        mutedText = TxtPadColors.LightMutedText,
        yellowCard = TxtPadColors.YellowPastel,
        pinkCard = TxtPadColors.PinkPastel,
        purpleCard = TxtPadColors.PurplePastel,
        blueCard = TxtPadColors.LightSecondarySurface,
        selectedBlue = TxtPadColors.SelectedBlue,
        ctaNavy = TxtPadColors.Navy,
        accent = TxtPadColors.PrimaryBlue,
        success = TxtPadColors.MintDeep,
        warning = TxtPadColors.AmberWarning,
        danger = TxtPadColors.CoralError
    )
}

val TxtPadShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun TxtPadTheme(
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    accentColor: AppAccentColor = AppAccentColor.PRIMARY_BLUE,
    fontChoice: AppFontChoice = AppFontChoice.NUNITO,
    content: @Composable () -> Unit
) {
    val accent = accentColor.color
    val extendedColors = when (themeMode) {
        AppThemeMode.LIGHT -> TxtPadExtendedColors(
            isDark = false,
            backgroundTop = TxtPadColors.LightBackground,
            backgroundBottom = TxtPadColors.LightBackgroundBottom,
            cardSurface = TxtPadColors.LightSurface,
            secondarySurface = TxtPadColors.LightSecondarySurface,
            inactiveSurface = TxtPadColors.LightInactiveSurface,
            border = TxtPadColors.LightBorder,
            primaryText = TxtPadColors.LightPrimaryText,
            secondaryText = TxtPadColors.LightSecondaryText,
            mutedText = TxtPadColors.LightMutedText,
            yellowCard = TxtPadColors.YellowPastel,
            pinkCard = TxtPadColors.PinkPastel,
            purpleCard = TxtPadColors.PurplePastel,
            blueCard = TxtPadColors.LightSecondarySurface,
            selectedBlue = TxtPadColors.SelectedBlue,
            ctaNavy = TxtPadColors.Navy,
            accent = accent,
            success = TxtPadColors.MintDeep,
            warning = TxtPadColors.AmberWarning,
            danger = TxtPadColors.CoralError
        )
        AppThemeMode.DARK -> TxtPadExtendedColors(
            isDark = true,
            backgroundTop = TxtPadColors.DarkBackground,
            backgroundBottom = TxtPadColors.DarkBackgroundBottom,
            cardSurface = TxtPadColors.DarkSurface,
            secondarySurface = TxtPadColors.DarkSecondarySurface,
            inactiveSurface = TxtPadColors.DarkInactiveSurface,
            border = TxtPadColors.DarkBorder,
            primaryText = TxtPadColors.DarkPrimaryText,
            secondaryText = TxtPadColors.DarkSecondaryText,
            mutedText = TxtPadColors.DarkMutedText,
            yellowCard = TxtPadColors.DarkYellowPastel,
            pinkCard = TxtPadColors.DarkPinkPastel,
            purpleCard = TxtPadColors.DarkPurplePastel,
            blueCard = TxtPadColors.DarkBluePastel,
            selectedBlue = TxtPadColors.DarkSecondarySurface,
            ctaNavy = accent,
            accent = accent,
            success = Color(0xFF4CD99A),
            warning = Color(0xFFFFB74D),
            danger = Color(0xFFFF6E7F)
        )
        AppThemeMode.AMOLED -> TxtPadExtendedColors(
            isDark = true,
            backgroundTop = TxtPadColors.AmoledBackground,
            backgroundBottom = TxtPadColors.AmoledBackground,
            cardSurface = TxtPadColors.AmoledSurface,
            secondarySurface = TxtPadColors.AmoledSecondarySurface,
            inactiveSurface = TxtPadColors.AmoledInactiveSurface,
            border = TxtPadColors.AmoledBorder,
            primaryText = TxtPadColors.DarkPrimaryText,
            secondaryText = TxtPadColors.DarkSecondaryText,
            mutedText = TxtPadColors.DarkMutedText,
            yellowCard = Color(0xFF282214),
            pinkCard = Color(0xFF291624),
            purpleCard = Color(0xFF1E1930),
            blueCard = Color(0xFF102035),
            selectedBlue = Color(0xFF152942),
            ctaNavy = accent,
            accent = accent,
            success = Color(0xFF4CD99A),
            warning = Color(0xFFFFB74D),
            danger = Color(0xFFFF6E7F)
        )
    }

    val colorScheme = if (extendedColors.isDark) {
        darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = extendedColors.blueCard,
            onPrimaryContainer = extendedColors.primaryText,
            secondary = TxtPadColors.PurplePastel,
            onSecondary = TxtPadColors.Navy,
            secondaryContainer = extendedColors.purpleCard,
            onSecondaryContainer = extendedColors.primaryText,
            tertiary = TxtPadColors.PinkPastel,
            onTertiary = TxtPadColors.Navy,
            tertiaryContainer = extendedColors.pinkCard,
            onTertiaryContainer = extendedColors.primaryText,
            background = extendedColors.backgroundTop,
            onBackground = extendedColors.primaryText,
            surface = extendedColors.cardSurface,
            onSurface = extendedColors.primaryText,
            surfaceVariant = extendedColors.inactiveSurface,
            onSurfaceVariant = extendedColors.secondaryText,
            outline = extendedColors.border,
            error = extendedColors.danger,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = TxtPadColors.SelectedBlue,
            onPrimaryContainer = TxtPadColors.LightPrimaryText,
            secondary = TxtPadColors.Navy,
            onSecondary = Color.White,
            secondaryContainer = TxtPadColors.PurplePastel,
            onSecondaryContainer = TxtPadColors.LightPrimaryText,
            tertiary = TxtPadColors.PinkPastel,
            onTertiary = TxtPadColors.LightPrimaryText,
            tertiaryContainer = TxtPadColors.YellowPastel,
            onTertiaryContainer = TxtPadColors.LightPrimaryText,
            background = TxtPadColors.LightBackground,
            onBackground = TxtPadColors.LightPrimaryText,
            surface = TxtPadColors.LightSurface,
            onSurface = TxtPadColors.LightPrimaryText,
            surfaceVariant = TxtPadColors.LightInactiveSurface,
            onSurfaceVariant = TxtPadColors.LightSecondaryText,
            outline = TxtPadColors.LightBorder,
            error = TxtPadColors.CoralError,
            onError = Color.White
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                window.statusBarColor = Color.Transparent.toArgb()
                window.navigationBarColor = Color.Transparent.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !extendedColors.isDark
                controller.isAppearanceLightNavigationBars = !extendedColors.isDark
            }
        }
    }

    CompositionLocalProvider(LocalTxtPadColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildTxtPadTypography(fontChoice),
            shapes = TxtPadShapes,
            content = content
        )
    }
}
