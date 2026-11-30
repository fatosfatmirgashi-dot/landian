package eu.reluxgroup.landian.ui.theme

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Selective Glass / Blur surface for Landian:
 * - On Android 12+ (API 31+): uses hardware RenderEffect via Modifier.blur on a dedicated frost backdrop layer,
 *   keeping foreground text & icons 100% razor-sharp while creating real physical depth.
 * - Below Android 12 (API 26–30): clean, zero-jank high-opacity translucent surface with crisp 1dp hairline border.
 *
 * Used sparingly only where depth matters: scrolled TopBar, Bottom Sheets, Dialogs, and cards floating over Hero graphics.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    blurRadius: Dp = 18.dp,
    tintColor: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val supportsRenderEffect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val baseTint = tintColor ?: if (isDark) MidnightBlue else PureWhite
    val fillAlpha = when {
        supportsRenderEffect && isDark -> 0.72f
        supportsRenderEffect && !isDark -> 0.78f
        isDark -> 0.92f
        else -> 0.94f
    }
    val hairlineColor = if (isDark) {
        PureWhite.copy(alpha = 0.12f)
    } else {
        MidnightBlue.copy(alpha = 0.10f)
    }

    Box(
        modifier = modifier
            .clip(shape)
            .border(BorderStroke(1.dp, hairlineColor), shape),
    ) {
        // Frosted backdrop layer (blurred only on API 31+, never blurs foreground text)
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(
                    if (supportsRenderEffect && blurRadius > 0.dp) {
                        Modifier.blur(blurRadius, edgeTreatment = BlurredEdgeTreatment.Rectangle)
                    } else {
                        Modifier
                    },
                )
                .background(baseTint.copy(alpha = fillAlpha)),
        )
        content()
    }
}

/**
 * Applies background RenderEffect blur to the underlying screen content when a modal dialog
 * or bottom sheet is presented (Android 12+), with zero-cost no-op fallback below Android 12.
 */
fun Modifier.modalBackdropBlur(active: Boolean, radius: Dp = 14.dp): Modifier =
    if (active && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        this.blur(radius, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        this
    }
