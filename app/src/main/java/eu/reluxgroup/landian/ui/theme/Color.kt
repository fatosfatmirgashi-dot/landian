package eu.reluxgroup.landian.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Core Brand Tokens — Landian (蓝点)
val LandianBlue = Color(0xFF00A8E1)
val LandianBlueDeep = Color(0xFF007EAD)
val LandianBlueBright = Color(0xFF44C9F5)
val MidnightBlue = Color(0xFF232F3F)
val MidnightDeep = Color(0xFF161F2B)
val MidnightLowest = Color(0xFF121A24)
val MidnightLow = Color(0xFF1C2634)
val MidnightHigh = Color(0xFF2B394C)
val MidnightHighest = Color(0xFF34455B)
val PorcelainWhite = Color(0xFFF6F8FB)
val PureWhite = Color(0xFFFFFFFF)
val DriedGrey = Color(0xFF7B8794)
val PanicRed = Color(0xFFE03131)
val MintAccent = Color(0xFF4FD8C6)

val LandianDarkColorScheme = darkColorScheme(
    primary = LandianBlue,
    onPrimary = Color(0xFF002333),
    primaryContainer = Color(0xFF004C69),
    onPrimaryContainer = Color(0xFFC4ECFF),
    secondary = Color(0xFF8EA8C3),
    onSecondary = Color(0xFF132233),
    secondaryContainer = Color(0xFF2C3B4F),
    onSecondaryContainer = Color(0xFFD7E6F5),
    tertiary = MintAccent,
    onTertiary = Color(0xFF003731),
    tertiaryContainer = Color(0xFF005048),
    onTertiaryContainer = Color(0xFFBDF5EC),
    background = MidnightDeep,
    onBackground = Color(0xFFECF2F8),
    surface = MidnightBlue,
    onSurface = Color(0xFFEDF3F9),
    surfaceVariant = MidnightHigh,
    onSurfaceVariant = Color(0xFFA8BACB),
    surfaceContainerLowest = MidnightLowest,
    surfaceContainerLow = MidnightLow,
    surfaceContainer = MidnightBlue,
    surfaceContainerHigh = MidnightHigh,
    surfaceContainerHighest = MidnightHighest,
    outline = Color(0xFF4B5E73),
    outlineVariant = Color(0xFF324256),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF420006),
    errorContainer = Color(0xFF6B1218),
    onErrorContainer = Color(0xFFFFDAD8),
)

val LandianLightColorScheme = lightColorScheme(
    primary = Color(0xFF008EC0),
    onPrimary = PureWhite,
    primaryContainer = Color(0xFFCEEFFD),
    onPrimaryContainer = Color(0xFF002636),
    secondary = MidnightBlue,
    onSecondary = PureWhite,
    secondaryContainer = Color(0xFFDCE4EE),
    onSecondaryContainer = Color(0xFF16202C),
    tertiary = Color(0xFF006B60),
    onTertiary = PureWhite,
    tertiaryContainer = Color(0xFFC4F3EC),
    onTertiaryContainer = Color(0xFF00201C),
    background = PorcelainWhite,
    onBackground = Color(0xFF16202C),
    surface = PureWhite,
    onSurface = Color(0xFF16202C),
    surfaceVariant = Color(0xFFE6ECF3),
    onSurfaceVariant = Color(0xFF526377),
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = Color(0xFFF4F7FA),
    surfaceContainer = Color(0xFFEEF2F7),
    surfaceContainerHigh = Color(0xFFE6ECF3),
    surfaceContainerHighest = Color(0xFFDDE5EE),
    outline = Color(0xFF7E8FA3),
    outlineVariant = Color(0xFFCBD5E1),
    error = Color(0xFFC92A2A),
    onError = PureWhite,
    errorContainer = Color(0xFFFFE3E3),
    onErrorContainer = Color(0xFF490004),
)
