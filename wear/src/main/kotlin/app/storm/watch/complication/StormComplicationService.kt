package app.storm.watch.complication

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import app.storm.watch.MainActivity
import app.storm.watch.R
import app.storm.watch.WatchStore
import app.storm.watch.agenda
import app.storm.watch.ui.time
import java.time.Instant
import java.time.ZoneId

/**
 * Watch face complication.
 * Short text: tasks left today. Long text: next event plus tasks left. Ranged value: today's tasks done vs total.
 */
class StormComplicationService : SuspendingComplicationDataSourceService() {

    private data class Numbers(val left: Int, val doneToday: Int, val next: String?)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        WatchStore.init(this)
        val zone = ZoneId.systemDefault()
        val a = WatchStore.state.value.agenda(Instant.now(), zone)
        val next = a.next?.let { "${time(it.start, zone)} ${it.title}" }
        return build(request.complicationType, Numbers(a.dueToday.size, a.doneToday, next))
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        build(type, Numbers(3, 2, "10:30 Physics"))

    private fun build(type: ComplicationType, n: Numbers): ComplicationData? {
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val icon = MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_storm_check)).build()
        val desc = text(
            (if (n.left == 1) "1 task left today" else "${n.left} tasks left today") + (n.next?.let { ", next: $it" } ?: "")
        )
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text(n.left.toString()), desc)
                .setTitle(text(if (n.left == 1) "task" else "tasks"))
                .setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(text(n.next ?: "No more events today"), desc)
                .setTitle(text(if (n.left == 1) "1 task left" else "${n.left} tasks left"))
                .setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            ComplicationType.RANGED_VALUE -> {
                val total = (n.left + n.doneToday).coerceAtLeast(1)
                RangedValueComplicationData.Builder(n.doneToday.toFloat(), 0f, total.toFloat(), desc)
                    .setText(text(n.left.toString()))
                    .setMonochromaticImage(icon)
                    .setTapAction(tap)
                    .build()
            }
            else -> null
        }
    }

    private fun text(s: String) = PlainComplicationText.Builder(s).build()
}
