package io.github.yada912.cardscanner.systemui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import io.github.yada912.cardscanner.CardScannerApplication
import io.github.yada912.cardscanner.MainActivity
import io.github.yada912.cardscanner.R
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.EMoneyIssuer
import io.github.yada912.cardscanner.model.EMoneyTopUpRegistry
import kotlinx.coroutines.runBlocking

/**
 * Pure Black OLED home-screen widget showing up to 2 saved e-money cards'
 * last-known balances with one-tap launch into E-Money Hub or Scan.
 */
class EMoneyWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val cards = runCatching {
            val app = context.applicationContext as? CardScannerApplication ?: return@runCatching emptyList()
            runBlocking {
                app.system.vault.listCards(CardFilter(includeArchived = false)).getOrNull().orEmpty()
            }.filter { it.eMoney != null && it.eMoney!!.issuer != EMoneyIssuer.EMV_BANK_CARD }
                .sortedByDescending { it.eMoney?.lastCheckedEpochMs ?: 0L }
        }.getOrDefault(emptyList())

        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_emoney_oled)

            val launchEMoney = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_OPEN_TAB, "emoney")
                putExtra(MainActivity.EXTRA_AUTO_ACTION, "start_emoney")
            }
            val pi = PendingIntent.getActivity(
                context,
                widgetId,
                launchEMoney,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, pi)

            if (cards.isEmpty()) {
                views.setTextViewText(R.id.widget_card1_name, "No e-money cards saved")
                views.setTextViewText(R.id.widget_card1_balance, "Tap to check")
                views.setViewVisibility(R.id.widget_card2_row, View.GONE)
            } else {
                val c1 = cards[0]
                val e1 = c1.eMoney!!
                views.setTextViewText(R.id.widget_card1_name, c1.name)
                views.setTextViewText(R.id.widget_card1_balance, EMoneyTopUpRegistry.formatBalance(e1.balanceMinorUnits, e1.currencyCode))

                if (cards.size >= 2) {
                    val c2 = cards[1]
                    val e2 = c2.eMoney!!
                    views.setViewVisibility(R.id.widget_card2_row, View.VISIBLE)
                    views.setTextViewText(R.id.widget_card2_name, c2.name)
                    views.setTextViewText(R.id.widget_card2_balance, EMoneyTopUpRegistry.formatBalance(e2.balanceMinorUnits, e2.currencyCode))
                } else {
                    views.setViewVisibility(R.id.widget_card2_row, View.GONE)
                }
            }
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context)
                val cn = ComponentName(context, EMoneyWidgetProvider::class.java)
                val ids = mgr.getAppWidgetIds(cn)
                if (ids.isNotEmpty()) {
                    val intent = Intent(context, EMoneyWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    context.sendBroadcast(intent)
                }
            }
        }
    }
}
