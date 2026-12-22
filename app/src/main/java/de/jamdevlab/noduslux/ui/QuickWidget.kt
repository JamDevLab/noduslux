package de.jamdevlab.noduslux.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import de.jamdevlab.noduslux.R
import de.jamdevlab.noduslux.core.ToolId
import de.jamdevlab.noduslux.data.SettingsStore

/**
 * Home screen widget with the first four home tiles. It only opens tools: no update period,
 * it is redrawn when the app changes the tiles ("nothing runs without a user action").
 */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = views(context)
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    companion object {
        const val ACTION_OPEN_TOOL = "de.jamdevlab.noduslux.OPEN_TOOL"
        const val EXTRA_TOOL = "tool"
        private val CELLS = listOf(
            Triple(R.id.cell0, R.id.icon0, R.id.label0),
            Triple(R.id.cell1, R.id.icon1, R.id.label1),
            Triple(R.id.cell2, R.id.icon2, R.id.label2),
            Triple(R.id.cell3, R.id.icon3, R.id.label3),
        )

        /** Redraws placed widgets; called by the app when the tiles change. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, QuickWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        private fun views(context: Context): RemoteViews {
            val tools = SettingsStore(context).settings.value.tiles.filter { it.visible }.take(CELLS.size).map { it.tool }
            val views = RemoteViews(context.packageName, R.layout.widget_quick)
            CELLS.forEachIndexed { i, (cell, icon, label) ->
                val tool = tools.getOrNull(i)
                views.setViewVisibility(cell, if (tool == null) View.GONE else View.VISIBLE)
                if (tool == null) return@forEachIndexed
                views.setImageViewBitmap(icon, NodusIcons.of(tool).toBitmap(context))
                views.setTextViewText(label, context.getString(tool.shortTitle()))
                views.setOnClickPendingIntent(cell, openIntent(context, tool))
            }
            return views
        }

        private fun openIntent(context: Context, tool: ToolId): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_TOOL)
                // One PendingIntent per tool: intents that differ only in extras would share one.
                .setData("noduslux://tool/${tool.key}".toUri())
                .putExtra(EXTRA_TOOL, tool.key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        /** The outline icons exist only as Compose vectors; RemoteViews needs a bitmap. White, tinted by the layout. */
        private fun ImageVector.toBitmap(context: Context): Bitmap {
            val px = (24 * context.resources.displayMetrics.density).toInt()
            val bitmap = createBitmap(px, px)
            val canvas = Canvas(bitmap)
            canvas.scale(px / viewportWidth, px / viewportHeight)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.8f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = android.graphics.Color.WHITE
            }
            for (i in 0 until root.size) {
                val node = root[i] as? VectorPath ?: continue
                canvas.drawPath(node.pathData.toPath().asAndroidPath(), paint)
            }
            return bitmap
        }
    }
}
