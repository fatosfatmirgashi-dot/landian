package eu.reluxgroup.landian.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.core.policy.BridgeVisualState
import eu.reluxgroup.landian.ui.CrossProfileProxyActivity
import eu.reluxgroup.landian.ui.MainActivity

/**
 * Jetpack Glance Home-Screen Widget:
 * Shows live Bridge status, pauses Work profile, and opens Quick Transfer.
 */
class LandianGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs = LandianPreferences(context.applicationContext)
        val snapshot = prefs.current()
        val visualState = snapshot.bridgePolicy.visualState()
        val paused = BridgePolicyManager(context.applicationContext).isWorkProfileQuietModeEnabled()

        provideContent {
            WidgetContent(
                context = context,
                visualState = visualState,
                isPaused = paused,
            )
        }
    }

    @Composable
    private fun WidgetContent(
        context: Context,
        visualState: BridgeVisualState,
        isPaused: Boolean,
    ) {
        val midnight = Color(0xFF232F3F)
        val midnightCard = Color(0xFF2B394C)
        val landianBlue = Color(0xFF00A8E1)
        val driedGrey = Color(0xFF7B8794)
        val accent = when (visualState) {
            BridgeVisualState.FLOWING -> landianBlue
            BridgeVisualState.DRIPPING -> Color(0xFF44C9F5)
            BridgeVisualState.SEALED -> driedGrey
        }
        val statusLabel = when (visualState) {
            BridgeVisualState.FLOWING -> context.getString(R.string.bridge_preset_open)
            BridgeVisualState.DRIPPING -> context.getString(R.string.bridge_preset_files_only)
            BridgeVisualState.SEALED -> context.getString(R.string.bridge_preset_isolated)
        }

        val openTransferIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_START_TAB, "transfer")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(midnight)
                .cornerRadius(24.dp)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_landian_badge),
                    contentDescription = context.getString(R.string.app_name),
                    modifier = GlanceModifier.size(24.dp),
                )
                Spacer(GlanceModifier.width(8.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = context.getString(R.string.app_name),
                        style = TextStyle(
                            color = ColorProvider(Color.White),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Text(
                        text = "${context.getString(R.string.nav_home)}: $statusLabel",
                        style = TextStyle(
                            color = ColorProvider(accent),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }
            }

            Spacer(GlanceModifier.height(12.dp))

            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Box(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .background(midnightCard)
                        .cornerRadius(14.dp)
                        .clickable(actionRunCallback<PauseWorkWidgetAction>())
                        .padding(vertical = 10.dp, horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isPaused) {
                            context.getString(R.string.action_resume_work)
                        } else {
                            context.getString(R.string.action_pause_work)
                        },
                        style = TextStyle(
                            color = ColorProvider(Color.White),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }
                Spacer(GlanceModifier.width(8.dp))
                Box(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .background(landianBlue)
                        .cornerRadius(14.dp)
                        .clickable(actionStartActivity(openTransferIntent))
                        .padding(vertical = 10.dp, horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = context.getString(R.string.nav_transfer),
                        style = TextStyle(
                            color = ColorProvider(Color.White),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
            }
        }
    }
}

class PauseWorkWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val policyManager = BridgePolicyManager(context.applicationContext)
        val paused = policyManager.isWorkProfileQuietModeEnabled()
        val result = policyManager.trySetWorkProfilePaused(!paused)
        if (result !is eu.reluxgroup.landian.core.policy.PolicyResult.Success && !paused) {
            val freeze = Intent(context, CrossProfileProxyActivity::class.java).apply {
                action = CrossProfileProxyActivity.ACTION_PUBLIC_FREEZE_ALL
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(freeze) }
        }
        LandianGlanceWidget().update(context, glanceId)
    }
}

class LandianGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LandianGlanceWidget()
}
