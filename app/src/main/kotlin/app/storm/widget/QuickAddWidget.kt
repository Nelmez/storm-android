package app.storm.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.storm.R
import app.storm.StormApp
import app.storm.ui.MainActivity
import app.storm.ui.Tab

/** One-row widget: "New task" opens the quick-add sheet, the magnifier opens search. */
class QuickAddWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val theme = (context.applicationContext as StormApp).container.settings.theme.value
        provideContent { StormGlanceTheme(theme) { QuickAddWidgetContent() } }
    }
}

class QuickAddWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickAddWidget()
}

@Composable
fun QuickAddWidgetContent() {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    Row(
        GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(28.dp).background(colors.widgetBackground).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            GlanceModifier.defaultWeight().fillMaxHeight().cornerRadius(22.dp).background(colors.primaryContainer)
                .padding(horizontal = 14.dp)
                .clickable(actionStartActivity(openIntent(context, Tab.Today, MainActivity.ACTION_QUICK_ADD))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(ImageProvider(R.drawable.widget_add), null, GlanceModifier.size(22.dp), colorFilter = ColorFilter.tint(colors.onPrimaryContainer))
            Spacer(GlanceModifier.width(8.dp))
            Text("New task", style = TextStyle(color = colors.onPrimaryContainer, fontSize = 15.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        }
        Spacer(GlanceModifier.width(6.dp))
        RoundButton(R.drawable.widget_search, "Search Storm", colors.secondaryContainer, colors.onSecondaryContainer,
            actionStartActivity(openIntent(context, null, MainActivity.ACTION_SEARCH)), size = 44)
    }
}
