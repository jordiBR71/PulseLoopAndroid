package com.pulseloop.widgets

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.pulseloop.MainActivity
import com.pulseloop.data.PulseLoopDatabase
import com.pulseloop.ring.MeasurementKind
import com.pulseloop.ui.theme.PulseColors
import com.pulseloop.util.TimeUtil

/**
 * "Anillo" widget: today's steps, the last heart rate and the ring's battery, as plain text.
 * Reads Room directly when Glance asks for content; refreshed with the other widgets by
 * [WidgetSnapshotPublisher.updateAllWidgets].
 */
class PulseRingWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val db = PulseLoopDatabase.getInstance(context)
        val steps = db.activityDailyDao().byDay(TimeUtil.startOfTodayLocal())?.steps
        val hr = db.measurementDao().latest(MeasurementKind.HEART_RATE.name)?.toInt()
        val battery = db.deviceDao().currentReal()?.batteryPercent
        provideContent { RingContent(steps, hr, battery) }
    }

    @Composable
    private fun RingContent(steps: Int?, hr: Int?, battery: Int?) {
        var modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(PulseColors.card))
            .clickable(actionStartActivity<MainActivity>())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) modifier = modifier.cornerRadius(20.dp)
        Row(
            modifier = modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Stat(steps?.let { "%,d".format(it).replace(',', '.') } ?: "—", "pasos", PulseColors.steps)
            Stat(hr?.toString() ?: "—", "pulso", PulseColors.heartRate)
            Stat(battery?.let { "$it%" } ?: "—", "batería", PulseColors.textPrimary)
        }
    }

    @Composable
    private fun androidx.glance.layout.RowScope.Stat(value: String, label: String, color: Color) {
        Column(
            modifier = GlanceModifier.defaultWeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value, style = TextStyle(color = ColorProvider(color), fontSize = 20.sp, fontWeight = FontWeight.Bold))
            Text(label, style = TextStyle(color = ColorProvider(PulseColors.textMuted), fontSize = 12.sp))
        }
    }
}

class PulseRingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PulseRingWidget()
}
