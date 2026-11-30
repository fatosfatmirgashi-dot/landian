package eu.reluxgroup.landian.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.ui.theme.DriedGrey
import eu.reluxgroup.landian.ui.theme.GlassSurface
import eu.reluxgroup.landian.ui.theme.LandianBlue
import eu.reluxgroup.landian.ui.theme.MidnightBlue
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Crisp Landian blue drop VectorDrawable badge used consistently in app list, transfer history & shortcuts.
 */
@Composable
fun LandianDropBadge(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
) {
    Image(
        painter = painterResource(id = R.drawable.ic_landian_badge),
        contentDescription = stringResource(R.string.app_name),
        modifier = modifier.size(size),
    )
}

/**
 * Switch with tactile haptic feedback and Material 3 Expressive colors.
 */
@Composable
fun HapticSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    Switch(
        checked = checked,
        onCheckedChange = { next ->
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCheckedChange(next)
        },
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = LandianBlue,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
    )
}

/**
 * Material 3 Expressive Preset Selector with fluid shape-morphing corner radius and color springs.
 */
@Composable
fun ExpressivePresetBar(
    selected: BridgePreset,
    onSelect: (BridgePreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val items = listOf(
        BridgePreset.OPEN to stringResource(R.string.bridge_preset_open),
        BridgePreset.FILES_ONLY to stringResource(R.string.bridge_preset_files_only),
        BridgePreset.ISOLATED to stringResource(R.string.bridge_preset_isolated),
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { (preset, label) ->
            val isSelected = selected == preset
            val cornerRadius by animateDpAsState(
                targetValue = if (isSelected) 22.dp else 12.dp,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                label = "presetShapeMorph",
            )
            val bgColor by animateColorAsState(
                targetValue = when {
                    isSelected && preset == BridgePreset.ISOLATED -> DriedGrey
                    isSelected -> LandianBlue
                    else -> Color.Transparent
                },
                label = "presetBg",
            )
            val textColor by animateColorAsState(
                targetValue = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                label = "presetFg",
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(cornerRadius))
                    .background(bgColor)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSelect(preset)
                    }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = textColor,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Calm Dieter Rams section container with clean spacing and low visual noise.
 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    tonalColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = tonalColor,
    ) {
        content()
    }
}

/**
 * Floating blurred top bar wrapper used when list content scrolls underneath.
 */
@Composable
fun ScrolledGlassHeader(
    scrolled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (scrolled) {
        GlassSurface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
            blurRadius = 20.dp,
        ) {
            content()
        }
    } else {
        Box(modifier = modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * Empty state using our Blender-rendered minimal illustration.
 */
@Composable
fun LandianEmptyState(
    title: String,
    subtitle: String? = null,
    @DrawableRes illustrationRes: Int = R.drawable.illus_empty_state,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(id = illustrationRes),
            contentDescription = null,
            modifier = Modifier.size(164.dp),
            contentScale = ContentScale.Fit,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Expressive "file drips across" animation played whenever a file transfers between Privat & Arbeit.
 */
@Composable
fun DripTransferOverlay(
    triggerKey: Int,
    leftToRight: Boolean,
    modifier: Modifier = Modifier,
) {
    if (triggerKey <= 0) return
    val progress = remember(triggerKey) { Animatable(0f) }

    LaunchedEffect(triggerKey) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing),
        )
    }

    val t = progress.value
    if (t >= 1f) return

    val arcY = (-42f * sin(t * Math.PI)).toFloat()
    val xDir = if (leftToRight) 1f else -1f
    val xOffset = xDir * (t - 0.5f) * 260f
    val scale = 0.75f + 0.55f * sin(t * Math.PI).toFloat()
    val alpha = if (t < 0.85f) 1f else (1f - t) / 0.15f

    Box(
        modifier = modifier
            .offset { IntOffset(xOffset.roundToInt(), arcY.roundToInt()) }
            .scale(scale)
            .alpha(alpha),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MidnightBlue.copy(alpha = 0.85f)),
            contentAlignment = Alignment.Center,
        ) {
            LandianDropBadge(size = 22.dp)
        }
    }
}

@Composable
fun SettingToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        HapticSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
