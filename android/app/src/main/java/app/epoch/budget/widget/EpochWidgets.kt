package app.epoch.budget.widget

import app.epoch.budget.core.Now
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import app.epoch.budget.MainActivity
import app.epoch.budget.R
import app.epoch.budget.core.Ledger
import app.epoch.budget.core.MonthView
import app.epoch.budget.data.BudgetRepository
import app.epoch.budget.data.SettingsStore
import app.epoch.budget.data.SyncFolder
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import kotlin.concurrent.thread

/** What the home screen widget shows. */
data class WidgetSnapshot(
    val setUp: Boolean,
    val hasPlan: Boolean = false,
    val left: Long = 0,
    val budget: Long = 0,
    val spent: Long = 0,
    val daysLeft: Int = 0,
    val privacy: Boolean = false,
)

/** Everything the home screen widget, the Quick Settings tile and the app shortcut share. */
object EpochWidgets {
    /** Opens the app on the Add screen (widget +, Quick Settings tile, launcher shortcut). */
    const val ACTION_ADD = "app.epoch.budget.action.ADD"
    /** Opens the app on Insights (tapping the widget itself). */
    const val ACTION_INSIGHTS = "app.epoch.budget.action.INSIGHTS"

    /** What the widget should show for this month's numbers. */
    fun snapshot(view: MonthView, privacy: Boolean, today: LocalDate = Now.date()): WidgetSnapshot {
        val t = view.totals
        return WidgetSnapshot(
            setUp = true, hasPlan = view.plan != null, left = t.effective - t.spent, budget = t.effective, spent = t.spent,
            // Today counts as a day left, the same as the line under the month name in the app (see monthSub).
            daysLeft = today.lengthOfMonth() - today.dayOfMonth + 1, privacy = privacy,
        )
    }

    /** An amount as text, or "$•••" in privacy mode. */
    private fun money(cents: Long, privacy: Boolean) = if (privacy) "$•••" else Ledger.formatMoney(cents)

    /** The tap action that opens the app on a particular screen. */
    fun openIntent(context: Context, action: String): PendingIntent =
        PendingIntent.getActivity(
            context, if (action == ACTION_ADD) 1 else 2,
            Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Builds the widget's contents. Widgets are drawn by the launcher, not the app, so this fills in a RemoteViews (see res/layout/widget_epoch.xml) instead of using Compose. */
    fun views(context: Context, s: WidgetSnapshot): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_epoch)
        val days = if (s.daysLeft == 1) "1 day left" else "${s.daysLeft} days left"
        var over = false
        var progress = 0
        when {
            !s.setUp -> {
                v.setTextViewText(R.id.w_label, "Open Epoch to pick your budget folder")
                v.setTextViewText(R.id.w_amount, "Not set up")
            }
            !s.hasPlan -> {
                v.setTextViewText(R.id.w_label, "Spent this month · no plan yet")
                v.setTextViewText(R.id.w_amount, money(s.spent, s.privacy))
            }
            else -> {
                over = s.left < 0
                val of = if (s.privacy) "this month" else "of ${Ledger.formatMoney(s.budget).removeSuffix(".00")}"
                v.setTextViewText(R.id.w_label, (if (over) "Over budget · " else "Left $of · ") + days)
                v.setTextViewText(R.id.w_amount, money(kotlin.math.abs(s.left), s.privacy))
                progress = if (s.budget > 0) (s.spent * 1000 / s.budget).toInt().coerceIn(0, 1000) else 0
            }
        }
        v.setTextColor(R.id.w_amount, if (over) 0xFFF87171.toInt() else 0xFFF2F4F8.toInt())
        v.setProgressBar(R.id.w_bar, 1000, progress, false)
        v.setViewVisibility(R.id.w_bar, if (!over && s.setUp && s.hasPlan) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.w_bar_over, if (over) View.VISIBLE else View.GONE)
        v.setOnClickPendingIntent(R.id.w_root, openIntent(context, ACTION_INSIGHTS))
        v.setOnClickPendingIntent(R.id.w_add, openIntent(context, ACTION_ADD))
        return v
    }

    /** The ids of every Epoch widget on the home screen; empty if there are none. */
    private fun widgetIds(context: Context): IntArray =
        runCatching { AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, EpochWidget::class.java)) }.getOrNull() ?: IntArray(0)

    /** Updates every Epoch widget on the home screen. */
    fun show(context: Context, s: WidgetSnapshot) {
        val ids = widgetIds(context)
        if (ids.isNotEmpty()) AppWidgetManager.getInstance(context).updateAppWidget(ids, views(context, s))
    }

    /** From the app, whenever this month's numbers are worked out: no extra reading needed. */
    fun push(context: Context, view: MonthView, privacy: Boolean) {
        runCatching { if (widgetIds(context).isNotEmpty()) show(context, snapshot(view, privacy)) }
    }

    /** Works this month out from the folder (so a partner's synced spending shows up without opening the app). Blocking. */
    fun load(context: Context): WidgetSnapshot = try {
        val s = runBlocking { SettingsStore(context).load() }
        val uri = s.treeUri
        if (uri.isNullOrEmpty() || s.author.isBlank()) WidgetSnapshot(setUp = false)
        else {
            val folder = SyncFolder(context, Uri.parse(uri))
            if (!folder.hasPersistedPermission() || !folder.isAccessible()) WidgetSnapshot(setUp = false)
            else snapshot(BudgetRepository(folder, s.deviceId).loadMonthView(Ledger.localMonth()), s.privacy)
        }
    } catch (e: Exception) {
        WidgetSnapshot(setUp = false)
    }
}

/** Receives Android's "update the widget" broadcasts (when one is added, and about every half hour) and redraws it from the folder. */
class EpochWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val app = context.applicationContext
        thread(name = "epoch-widget") {
            try {
                manager.updateAppWidget(ids, EpochWidgets.views(app, EpochWidgets.load(app)))
            } finally {
                pending.finish()
            }
        }
    }
}
