package eu.reluxgroup.landian.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.core.policy.BridgeVisualState
import eu.reluxgroup.landian.ui.components.ExpressivePresetBar
import eu.reluxgroup.landian.ui.components.LandianDropBadge
import eu.reluxgroup.landian.ui.components.ScrolledGlassHeader
import eu.reluxgroup.landian.ui.theme.DriedGrey
import eu.reluxgroup.landian.ui.theme.GlassSurface
import eu.reluxgroup.landian.ui.theme.LandianBlue
import eu.reluxgroup.landian.ui.theme.LandianBlueBright
import eu.reluxgroup.landian.ui.theme.MidnightBlue
import eu.reluxgroup.landian.ui.theme.PanicRed
import eu.reluxgroup.landian.ui.theme.PorcelainWhite
import eu.reluxgroup.landian.ui.theme.modalBackdropBlur

@Composable
fun HomeScreen(
    onOpenBridgeSettings: () -> Unit,
    onOpenMessengerPack: () -> Unit,
    onOpenGlobalSearch: () -> Unit,
    onOpenTransfer: () -> Unit,
    onOpenOnboarding: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val panicDoneText = stringResource(R.string.panic_executed)
    HomeScreenContent(
        state = state,
        onSelectPreset = viewModel::selectPreset,
        onToggleWorkPaused = viewModel::toggleWorkPaused,
        onTriggerPanic = { viewModel.triggerPanicLockdown(panicDoneText) },
        onClearMessage = viewModel::clearMessage,
        onOpenBridgeSettings = onOpenBridgeSettings,
        onOpenMessengerPack = onOpenMessengerPack,
        onOpenGlobalSearch = onOpenGlobalSearch,
        onOpenTransfer = onOpenTransfer,
        onOpenOnboarding = onOpenOnboarding,
    )
}

private fun BridgePolicyConfig.activeRuleCount(): Int = listOf(
    allowSend,
    allowSendMultiple,
    allowView,
    allowGetContent,
    allowOpenDocument,
    allowPick,
    allowCreateDocument,
    allowImageCapture,
).count { it }

@Composable
internal fun HomeScreenContent(
    state: HomeUiState,
    onSelectPreset: (BridgePreset) -> Unit,
    onToggleWorkPaused: () -> Unit,
    onTriggerPanic: () -> Unit,
    onClearMessage: () -> Unit,
    onOpenBridgeSettings: () -> Unit,
    onOpenMessengerPack: () -> Unit,
    onOpenGlobalSearch: () -> Unit,
    onOpenTransfer: () -> Unit,
    onOpenOnboarding: () -> Unit,
) {
    val listState = rememberLazyListState()
    val isScrolled by remember {
        derivedStateOf { listState.firstVisibleItemScrollOffset > 16 || listState.firstVisibleItemIndex > 0 }
    }
    var showPanicDialog by remember { mutableStateOf(false) }
    var openWarningExpanded by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    val policy = state.settings.bridgePolicy
    val visualState = policy.visualState()
    val activeRules = policy.activeRuleCount()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .modalBackdropBlur(showPanicDialog),
        ) {
            ScrolledGlassHeader(scrolled = isScrolled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LandianDropBadge(size = 28.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "蓝点 · ${stringResource(R.string.profile_personal)} & ${stringResource(R.string.profile_work)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalIconButton(onClick = onOpenGlobalSearch) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.action_global_search),
                        )
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Hero Blender Graphic + Symmetrical Profile Cards + Non-redundant Telemetry Pill
                item(key = "hero") {
                    BridgeHeroCard(
                        policy = policy,
                        visualState = visualState,
                        activeRules = activeRules,
                        isWorkActive = state.isWorkProfileActive,
                        isWorkPaused = state.isWorkPaused,
                        personalApps = state.personalAppCount,
                        workApps = state.workAppCount,
                        onOpenBridgeSettings = onOpenBridgeSettings,
                        onOpenOnboarding = onOpenOnboarding,
                    )
                }

                // Expressive Preset Bar + Concise 1-sentence "Offen" Notice with expandable "Mehr"
                item(key = "presets") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ExpressivePresetBar(
                            selected = policy.preset,
                            onSelect = onSelectPreset,
                        )

                        AnimatedVisibility(visible = policy.preset == BridgePreset.OPEN) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = LandianBlue.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, LandianBlue.copy(alpha = 0.28f)),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = LandianBlue,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = stringResource(R.string.bridge_open_warning_short),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = stringResource(
                                                if (openWarningExpanded) R.string.common_less else R.string.common_more,
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = LandianBlue,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { openWarningExpanded = !openWarningExpanded }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                    AnimatedVisibility(visible = openWarningExpanded) {
                                        Text(
                                            text = stringResource(R.string.bridge_open_warning_body),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 8.dp, start = 28.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Status feedback banner if OEM fallback or action completed
                if (!state.statusMessage.isNullOrBlank()) {
                    item(key = "feedback") {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onClearMessage),
                        ) {
                            Text(
                                text = state.statusMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                }

                // Quick Actions: Crisp 2x2 Tonal Cards Grid (Icon + Title + Live Short Status)
                item(key = "quick_actions") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.home_quick_actions),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val workStatusShort = when {
                            !state.isWorkProfileActive -> stringResource(R.string.profile_not_setup)
                            state.isWorkPaused -> stringResource(R.string.profile_paused)
                            else -> stringResource(R.string.profile_active)
                        }
                        val transferStatusShort = if (state.transferCount > 0) {
                            stringResource(R.string.home_transfers_count_short, state.transferCount)
                        } else {
                            stringResource(R.string.home_transfer_ready_short)
                        }
                        val bridgeRulesShort = stringResource(R.string.home_rules_count_short, activeRules)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            QuickActionTonalCard(
                                icon = if (state.isWorkPaused) Icons.Rounded.PlayCircle else Icons.Rounded.PauseCircle,
                                title = stringResource(
                                    if (state.isWorkPaused) R.string.action_resume_work else R.string.action_pause_work,
                                ),
                                status = workStatusShort,
                                accent = LandianBlue,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onToggleWorkPaused()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            QuickActionTonalCard(
                                icon = Icons.Rounded.SwapHoriz,
                                title = stringResource(R.string.nav_transfer),
                                status = transferStatusShort,
                                accent = LandianBlue,
                                onClick = onOpenTransfer,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            QuickActionTonalCard(
                                icon = Icons.AutoMirrored.Rounded.Chat,
                                title = stringResource(R.string.action_messenger_pack),
                                status = stringResource(R.string.home_messenger_short),
                                accent = LandianBlue,
                                onClick = onOpenMessengerPack,
                                modifier = Modifier.weight(1f),
                            )
                            QuickActionTonalCard(
                                icon = Icons.Rounded.Tune,
                                title = stringResource(R.string.bridge_settings_title),
                                status = bridgeRulesShort,
                                accent = LandianBlueBright,
                                onClick = onOpenBridgeSettings,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // Panic Button Card
                item(key = "panic") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = PanicRed.copy(alpha = 0.13f),
                        border = BorderStroke(1.dp, PanicRed.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                showPanicDialog = true
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(PanicRed),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.action_panic_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.action_panic_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = PanicRed,
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    if (showPanicDialog) {
        AlertDialog(
            onDismissRequest = { showPanicDialog = false },
            icon = { Icon(Icons.Rounded.Shield, contentDescription = null, tint = PanicRed) },
            title = { Text(stringResource(R.string.action_panic_title)) },
            text = { Text(stringResource(R.string.action_panic_desc)) },
            confirmButton = {
                Button(
                    onClick = {
                        showPanicDialog = false
                        onTriggerPanic()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PanicRed, contentColor = Color.White),
                ) {
                    Text(stringResource(R.string.action_panic_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPanicDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun BridgeHeroCard(
    policy: BridgePolicyConfig,
    visualState: BridgeVisualState,
    activeRules: Int,
    isWorkActive: Boolean,
    isWorkPaused: Boolean,
    personalApps: Int,
    workApps: Int,
    onOpenBridgeSettings: () -> Unit,
    onOpenOnboarding: () -> Unit,
) {
    val heroRes = when (visualState) {
        BridgeVisualState.FLOWING -> R.drawable.hero_bridge_flow
        BridgeVisualState.DRIPPING -> R.drawable.hero_bridge_drip
        BridgeVisualState.SEALED -> R.drawable.hero_bridge_sealed
    }

    // Concrete policy telemetry in the floating glass pill — complements the Hero graphic without repeating its label
    val telemetryParts = buildList {
        add(stringResource(R.string.home_rules_count_short, activeRules))
        if (policy.allowCrossProfileCopyPaste) add(stringResource(R.string.home_pill_clipboard))
        if (policy.allowContactsSearch) add(stringResource(R.string.home_pill_contacts))
    }
    val pillText = if (visualState == BridgeVisualState.SEALED) {
        stringResource(R.string.home_pill_sealed_telemetry)
    } else {
        telemetryParts.joinToString(" · ")
    }

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Symmetrical Profile Cards (Privat Porcelain White <-> Animated Paint Bridge <-> Arbeit Midnight Blue)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Privat card: crisp Porcelain White with subtle outline & elevation
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = PorcelainWhite,
                    border = BorderStroke(1.dp, MidnightBlue.copy(alpha = 0.16f)),
                    tonalElevation = 2.dp,
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .weight(1f)
                        .height(82.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.profile_personal),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MidnightBlue,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(LandianBlue),
                            )
                        }
                        Text(
                            text = "$personalApps Apps · ${stringResource(R.string.profile_active)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MidnightBlue.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Animated organic paint bridge connecting Privat and Arbeit
                AnimatedBridgeConnector(
                    visualState = visualState,
                    modifier = Modifier
                        .width(46.dp)
                        .height(38.dp),
                )

                // Arbeit card: dedicated Midnight Blue (#232F3F) surface with crisp border & tonal elevation
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MidnightBlue,
                    border = BorderStroke(1.2.dp, LandianBlue.copy(alpha = 0.48f)),
                    tonalElevation = 6.dp,
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .weight(1f)
                        .height(82.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.profile_work),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LandianDropBadge(size = 17.dp)
                        }
                        val workSub = when {
                            !isWorkActive -> stringResource(R.string.profile_not_setup)
                            isWorkPaused -> stringResource(R.string.profile_paused)
                            else -> "$workApps Apps · ${stringResource(R.string.profile_active)}"
                        }
                        Text(
                            text = workSub,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.80f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 3D Blender Hero Render + Floating Frosted Telemetry Pill
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(192.dp)
                    .clip(MaterialTheme.shapes.large)
                    .clickable(onClick = onOpenBridgeSettings),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = heroRes,
                    transitionSpec = { fadeIn(tween(360)) togetherWith fadeOut(tween(240)) },
                    label = "heroBlenderCrossfade",
                ) { resId ->
                    Image(
                        painter = painterResource(id = resId),
                        contentDescription = pillText,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }

                // Selective Blur Glass Pill displaying concrete rule telemetry (no duplicate preset text)
                GlassSurface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(18.dp),
                    blurRadius = 16.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    when (visualState) {
                                        BridgeVisualState.FLOWING -> LandianBlue
                                        BridgeVisualState.DRIPPING -> LandianBlueBright
                                        BridgeVisualState.SEALED -> DriedGrey
                                    },
                                ),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = pillText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (!isWorkActive) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onOpenOnboarding,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(stringResource(R.string.onboarding_provision_now))
                }
            }
        }
    }
}

/**
 * Animated organic paint bridge connecting the Privat and Arbeit cards:
 * - FLOWING: full fluid glossy blue paint meniscus with a traveling specular highlight wave
 * - DRIPPING: active droplets flowing across a narrower stream
 * - SEALED: clean broken matte line
 */
@Composable
private fun AnimatedBridgeConnector(
    visualState: BridgeVisualState,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "paintBridgeFlow")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1650, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "paintWavePhase",
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h / 2f

        when (visualState) {
            BridgeVisualState.FLOWING -> {
                // Organic paint bridge meniscus (flares cleanly into both card edges)
                val bridgePath = Path().apply {
                    moveTo(0f, midY - 10f)
                    cubicTo(w * 0.28f, midY - 4.5f, w * 0.72f, midY - 4.5f, w, midY - 10f)
                    lineTo(w, midY + 10f)
                    cubicTo(w * 0.72f, midY + 4.5f, w * 0.28f, midY + 4.5f, 0f, midY + 10f)
                    close()
                }
                val waveCenter = -w * 0.25f + (w * 1.5f) * phase
                drawPath(
                    path = bridgePath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(LandianBlue, LandianBlueBright, Color(0xFF8BE2FF), LandianBlue),
                        startX = waveCenter - w * 0.6f,
                        endX = waveCenter + w * 0.6f,
                    ),
                )
                // Glossy wet highlight streak along upper contour
                drawLine(
                    color = Color.White.copy(alpha = 0.55f),
                    start = Offset(w * 0.12f, midY - 3.2f),
                    end = Offset(w * 0.88f, midY - 3.2f),
                    strokeWidth = 2.2f,
                    cap = StrokeCap.Round,
                )
                // Traveling bright paint bead
                val beadX = 6f + (w - 12f) * phase
                drawCircle(
                    color = Color.White.copy(alpha = 0.90f),
                    radius = 3.5f,
                    center = Offset(beadX, midY),
                )
            }
            BridgeVisualState.DRIPPING -> {
                drawLine(
                    color = LandianBlue.copy(alpha = 0.30f),
                    start = Offset(2f, midY),
                    end = Offset(w - 2f, midY),
                    strokeWidth = 4f,
                    cap = StrokeCap.Round,
                )
                val drop1X = 6f + (w - 12f) * phase
                val drop2X = 6f + (w - 12f) * ((phase + 0.5f) % 1f)
                drawCircle(color = LandianBlue, radius = 5.5f, center = Offset(drop1X, midY - 2f))
                drawCircle(color = Color.White.copy(alpha = 0.7f), radius = 1.6f, center = Offset(drop1X - 1.5f, midY - 3.5f))
                drawCircle(color = LandianBlueBright, radius = 4.2f, center = Offset(drop2X, midY + 3f))
            }
            BridgeVisualState.SEALED -> {
                drawLine(
                    color = DriedGrey.copy(alpha = 0.55f),
                    start = Offset(4f, midY),
                    end = Offset(w * 0.34f, midY),
                    strokeWidth = 5f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = DriedGrey.copy(alpha = 0.55f),
                    start = Offset(w * 0.66f, midY),
                    end = Offset(w - 4f, midY),
                    strokeWidth = 5f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun QuickActionTonalCard(
    icon: ImageVector,
    title: String,
    status: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        tonalElevation = 2.dp,
        modifier = modifier
            .height(104.dp)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
