package app.storm.weather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.storm.core.WeatherKind
import kotlin.math.cos
import kotlin.math.sin

/**
 * Flat two-tone weather glyphs drawn on a 24-unit grid, so the app (Compose) and the home screen widget
 * (a bitmap) show the same pictures without an icon library. [ink] is the cloud/line colour, [sun] the sun.
 */
object WeatherArt {
    const val SUN = 0xFFFFB020.toInt()
    const val MOON = 0xFFC9CEF5.toInt()
    const val RAIN = 0xFF64B5F6.toInt()

    fun draw(canvas: Canvas, kind: WeatherKind, isDay: Boolean, size: Float, ink: Int) {
        canvas.save()
        canvas.scale(size / 24f, size / 24f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 1.8f
        }
        when (kind) {
            WeatherKind.Clear -> if (isDay) sun(canvas, 12f, 12f, 4.6f, fill, line) else moon(canvas, 12f, 12f, 7f, fill)
            WeatherKind.PartlyCloudy -> {
                if (isDay) sun(canvas, 9f, 8.5f, 3.4f, fill, line, rays = 2.2f) else moon(canvas, 9.5f, 8.5f, 5f, fill)
                cloud(canvas, 2f, 3f, 0.82f, ink, fill)
            }
            WeatherKind.Cloudy -> cloud(canvas, 0f, 0f, 1f, ink, fill)
            WeatherKind.Fog -> {
                cloud(canvas, 1.5f, -3.5f, 0.8f, ink, fill)
                line.color = ink
                canvas.drawLine(4f, 17.5f, 20f, 17.5f, line)
                canvas.drawLine(6.5f, 21f, 17.5f, 21f, line)
            }
            WeatherKind.Drizzle -> {
                cloud(canvas, 0f, -3f, 1f, ink, fill)
                fill.color = RAIN
                for (x in floatArrayOf(8.5f, 12.5f, 16.5f)) canvas.drawCircle(x, 19.5f, 1.2f, fill)
            }
            WeatherKind.Rain -> {
                cloud(canvas, 0f, -3f, 1f, ink, fill)
                line.color = RAIN
                for (x in floatArrayOf(9f, 13f, 17f)) canvas.drawLine(x, 17.5f, x - 1.6f, 21.5f, line)
            }
            WeatherKind.Snow -> {
                cloud(canvas, 0f, -3f, 1f, ink, fill)
                fill.color = ink
                canvas.drawCircle(8.5f, 18.5f, 1.3f, fill)
                canvas.drawCircle(13f, 20.5f, 1.3f, fill)
                canvas.drawCircle(17.5f, 18.5f, 1.3f, fill)
            }
            WeatherKind.Thunder -> {
                cloud(canvas, 0f, -3f, 1f, ink, fill)
                fill.color = SUN
                val bolt = Path().apply {
                    moveTo(13.6f, 14.5f); lineTo(10f, 19.2f); lineTo(12.4f, 19.2f)
                    lineTo(11.2f, 23f); lineTo(15.2f, 17.6f); lineTo(12.8f, 17.6f); close()
                }
                canvas.drawPath(bolt, fill)
            }
        }
        canvas.restore()
    }

    fun bitmap(kind: WeatherKind, isDay: Boolean, sizePx: Int, ink: Int): Bitmap =
        Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).also { draw(Canvas(it), kind, isDay, sizePx.toFloat(), ink) }

    private fun sun(c: Canvas, cx: Float, cy: Float, r: Float, fill: Paint, line: Paint, rays: Float = 2.6f) {
        fill.color = SUN
        line.color = SUN
        c.drawCircle(cx, cy, r, fill)
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            val r1 = r + 1.8f
            val r2 = r1 + rays
            c.drawLine(cx + r1 * cos(a).toFloat(), cy + r1 * sin(a).toFloat(), cx + r2 * cos(a).toFloat(), cy + r2 * sin(a).toFloat(), line)
        }
    }

    private fun moon(c: Canvas, cx: Float, cy: Float, r: Float, fill: Paint) {
        fill.color = MOON
        val outer = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
        val bite = Path().apply { addCircle(cx + r * 0.55f, cy - r * 0.4f, r * 0.8f, Path.Direction.CW) }
        outer.op(bite, Path.Op.DIFFERENCE)
        c.drawPath(outer, fill)
    }

    /** A cloud filling roughly x 3..21, y 8..19 at scale 1, moved by (dx, dy). */
    private fun cloud(c: Canvas, dx: Float, dy: Float, scale: Float, ink: Int, fill: Paint) {
        c.save()
        c.translate(dx, dy)
        c.scale(scale, scale, 12f, 14f)
        fill.color = ink
        val p = Path().apply {
            addCircle(8.5f, 14f, 4.2f, Path.Direction.CW)
            addCircle(13.5f, 11.5f, 5.3f, Path.Direction.CW)
            addCircle(17.6f, 15f, 3.6f, Path.Direction.CW)
            addRoundRect(RectF(3.5f, 13.5f, 21.2f, 18.6f), 2.6f, 2.6f, Path.Direction.CW)
        }
        c.drawPath(p, fill)
        c.restore()
    }
}
