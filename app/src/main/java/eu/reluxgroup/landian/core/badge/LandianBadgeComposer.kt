package eu.reluxgroup.landian.core.badge

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import androidx.core.content.ContextCompat
import eu.reluxgroup.landian.R
import kotlin.math.roundToInt

/**
 * Programmatically composes any target app icon with the blue Landian drop badge (#00A8E1)
 * in the bottom-right corner using Canvas, cleanly scaled for adaptive and legacy launcher shapes.
 */
object LandianBadgeComposer {

    const val BADGE_SIZE_RATIO = 0.40f
    const val BADGE_SAFE_MARGIN_RATIO = 0.04f

    fun drawableToBitmap(drawable: Drawable, targetSizePx: Int = 192): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null &&
            drawable.bitmap.width == targetSizePx && drawable.bitmap.height == targetSizePx
        ) {
            return drawable.bitmap.copy(Bitmap.Config.ARGB_8888, true)
        }
        val bitmap = Bitmap.createBitmap(targetSizePx, targetSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (drawable is AdaptiveIconDrawable) {
            // Render adaptive icon cleanly within full canvas without clipping background/foreground
            drawable.setBounds(0, 0, targetSizePx, targetSizePx)
            drawable.draw(canvas)
        } else {
            drawable.setBounds(0, 0, targetSizePx, targetSizePx)
            drawable.draw(canvas)
        }
        return bitmap
    }

    /**
     * Draws the crisp Landian drop VectorDrawable (#00A8E1) onto a subtle Midnight Blue halo
     * in the bottom-right corner of the target app bitmap so it stays sharp on every icon shape.
     */
    fun composeBadgedIcon(
        context: Context,
        appIconBitmap: Bitmap,
        outputSizePx: Int = 192,
    ): Bitmap {
        val result = Bitmap.createBitmap(outputSizePx, outputSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)

        // Draw target app icon inset slightly inside adaptive-icon safe region
        val iconInset = (outputSizePx * 0.06f).roundToInt()
        val destRect = Rect(iconInset, iconInset, outputSizePx - iconInset, outputSizePx - iconInset)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(appIconBitmap, null, destRect, paint)

        // Draw crisp circular Midnight Blue backing ring so the #00A8E1 drop pops over any app icon color
        val badgeSize = (outputSizePx * BADGE_SIZE_RATIO).roundToInt()
        val margin = (outputSizePx * BADGE_SAFE_MARGIN_RATIO).roundToInt()
        val badgeRight = outputSizePx - margin
        val badgeBottom = outputSizePx - margin
        val badgeLeft = badgeRight - badgeSize
        val badgeTop = badgeBottom - badgeSize
        val cx = (badgeLeft + badgeRight) / 2f
        val cy = (badgeTop + badgeBottom) / 2f
        val haloRadius = badgeSize * 0.52f

        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#232F3F")
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, haloRadius, haloPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = 215
            style = Paint.Style.STROKE
            strokeWidth = (outputSizePx * 0.018f).coerceAtLeast(2f)
        }
        canvas.drawCircle(cx, cy, haloRadius, borderPaint)

        // Draw Landian drop VectorDrawable crisply inside the halo
        val badgeDrawable = ContextCompat.getDrawable(context, R.drawable.ic_landian_badge)
        if (badgeDrawable != null) {
            val pad = (badgeSize * 0.14f).roundToInt()
            badgeDrawable.setBounds(
                badgeLeft + pad,
                badgeTop + pad,
                badgeRight - pad,
                badgeBottom - pad,
            )
            badgeDrawable.draw(canvas)
        }
        return result
    }

    fun requestPinnedShortcut(
        context: Context,
        shortcutId: String,
        label: String,
        launchIntent: Intent,
        appIconBitmap: Bitmap,
    ): Boolean {
        val shortcutManager = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!shortcutManager.isRequestPinShortcutSupported) return false

        val badged = composeBadgedIcon(context, appIconBitmap)
        val info = ShortcutInfo.Builder(context, shortcutId)
            .setShortLabel(label.take(24))
            .setLongLabel(label)
            .setIcon(Icon.createWithBitmap(badged))
            .setIntent(launchIntent)
            .build()

        val callbackIntent = shortcutManager.createShortcutResultIntent(info)
        val successCallback = PendingIntent.getBroadcast(
            context,
            shortcutId.hashCode(),
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return shortcutManager.requestPinShortcut(info, successCallback.intentSender)
    }
}
