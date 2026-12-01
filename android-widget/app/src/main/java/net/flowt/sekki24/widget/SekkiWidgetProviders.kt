package net.flowt.sekki24.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import net.flowt.sekki24.data.AppLogger
import net.flowt.sekki24.data.WidgetPrefs

abstract class BaseSekkiWidgetProvider : AppWidgetProvider() {

    protected abstract val defaultTier: WidgetSizeTier

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        AppLogger.info(context, "WidgetProvider", "${javaClass.simpleName} enabled")
        WidgetScheduler.scheduleNextMidnightUpdate(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetScheduler.scheduleNextMidnightUpdate(context)
        appWidgetIds.forEach { appWidgetId ->
            WidgetUpdater.updateWidget(context, appWidgetManager, appWidgetId, defaultTier)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        WidgetUpdater.updateWidget(context, appWidgetManager, appWidgetId, defaultTier)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { id ->
            WidgetPrefs.removeSettings(context, id)
        }
    }
}

class CompactSekkiWidgetProvider : BaseSekkiWidgetProvider() {
    override val defaultTier: WidgetSizeTier = WidgetSizeTier.COMPACT
}

class StandardSekkiWidgetProvider : BaseSekkiWidgetProvider() {
    override val defaultTier: WidgetSizeTier = WidgetSizeTier.STANDARD
}
