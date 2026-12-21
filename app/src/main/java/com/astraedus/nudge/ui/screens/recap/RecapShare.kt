package com.astraedus.nudge.ui.screens.recap

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.widget.Toast
import androidx.core.content.FileProvider
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.domain.text.text
import com.astraedus.nudge.ui.text.resolve
import java.io.File
import java.io.IOException
import kotlin.random.Random

/**
 * The picture behind "Share my recap": the year's type and three numbers on one card.
 *
 * Drawn straight onto a [Bitmap] with `android.graphics`, not captured from the screen, so it is
 * the same 1080 x 1350 picture on every phone and does not depend on which card is showing. It
 * leaves the device only through the share sheet target the user picks; Nudge still has no
 * INTERNET permission. The file goes through the app's one FileProvider, as `QrShare` does.
 *
 * It names the app the user reached for most. That is theirs to share or not: nothing is sent
 * until they pick a target, and the share sheet shows the picture first.
 */
object RecapShare {

    internal const val SHARE_DIR = "recap"
    internal const val WIDTH = 1080
    internal const val HEIGHT = 1350

    fun fileName(year: Int): String = "nudge-recap-$year.png"

    /** The lines on the card, top to bottom. Separate from the drawing so the words are testable. */
    internal fun lines(summary: RecapSummary, topAppLabel: String?, is24Hour: Boolean): List<Pair<UiText, UiText>> =
        buildList {
            add(raw(RecapPages.count(summary.attempts)) to text(R.string.recap_share_caption_times))
            add(raw("${RecapPages.percent(summary.rate)}%") to text(R.string.recap_share_caption_walked_away))
            topAppLabel?.let { add(raw(it) to text(R.string.recap_share_caption_top_app)) }
            summary.weakHour?.let {
                add(RecapPages.hourLabel(it.hour, is24Hour) to text(R.string.recap_share_caption_weak_hour))
            }
        }

    fun render(context: Context, summary: RecapSummary, topAppLabel: String?, is24Hour: Boolean): Bitmap {
        val resources = context.resources
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        paint.shader = LinearGradient(0f, 0f, 0f, h, DEEP, NIGHT, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // The same paper confetti as the "type" card, kept to the edges so it never sits on text.
        val random = Random(12)
        val palette = intArrayOf(GOLD, MINT, BERRY, CREAM)
        repeat(70) {
            val x = random.nextFloat() * w
            val y = random.nextFloat() * h
            val edge = x < 90f || x > w - 90f || y < 110f || y > h - 150f
            val size = 10f + random.nextFloat() * 16f
            val colour = palette[random.nextInt(palette.size)]
            val angle = random.nextFloat() * 360f
            if (edge) {
                paint.color = colour
                paint.alpha = 150
                canvas.save()
                canvas.rotate(angle, x, y)
                canvas.drawRect(RectF(x - size / 2f, y - size / 4f, x + size / 2f, y + size / 4f), paint)
                canvas.restore()
            }
        }
        paint.alpha = 255

        val left = 110f
        val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val regular = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)

        paint.typeface = bold
        paint.color = MINT
        paint.textSize = 34f
        paint.letterSpacing = 0.16f
        canvas.drawText(context.getString(R.string.recap_share_heading, summary.year).uppercase(), left, 230f, paint)
        paint.letterSpacing = 0f

        paint.color = GOLD
        val personaTitle = context.getString(summary.persona.titleRes)
        val personaLine = context.getString(summary.persona.lineRes)
        paint.textSize = fitTextSize(paint, personaTitle, maxWidth = w - 2 * left, start = 124f)
        canvas.drawText(personaTitle, left, 380f, paint)

        paint.typeface = regular
        paint.color = CREAM
        paint.alpha = 215
        paint.textSize = fitTextSize(paint, personaLine, maxWidth = w - 2 * left, start = 40f)
        canvas.drawText(personaLine, left, 450f, paint)
        paint.alpha = 255

        var y = 610f
        for ((figureText, labelText) in lines(summary, topAppLabel, is24Hour)) {
            val figure = figureText.resolve(resources)
            val label = labelText.resolve(resources)
            paint.typeface = bold
            paint.color = CREAM
            paint.textSize = fitTextSize(paint, figure, maxWidth = w - 2 * left, start = 80f)
            canvas.drawText(figure, left, y, paint)
            paint.typeface = regular
            paint.alpha = 190
            paint.textSize = 36f
            canvas.drawText(label, left, y + 50f, paint)
            paint.alpha = 255
            y += 152f
        }

        paint.typeface = bold
        paint.color = MINT
        paint.textSize = 38f
        canvas.drawText(context.getString(R.string.app_name_short), left, h - 128f, paint)
        paint.typeface = regular
        paint.color = CREAM
        paint.alpha = 180
        paint.textSize = 30f
        canvas.drawText(context.getString(R.string.recap_share_tagline), left, h - 84f, paint)
        return bitmap
    }

    /** Shrinks from [start] until [text] fits [maxWidth], so a long app name is never cut off. */
    private fun fitTextSize(paint: Paint, text: String, maxWidth: Float, start: Float): Float {
        var size = start
        paint.textSize = size
        while (size > 24f && paint.measureText(text) > maxWidth) {
            size -= 2f
            paint.textSize = size
        }
        return size
    }

    fun share(context: Context, summary: RecapSummary, topAppLabel: String?, is24Hour: Boolean) {
        try {
            val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
            val file = File(dir, fileName(summary.year))
            val bitmap = render(context, summary, topAppLabel, is24Hour)
            val written = file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            if (!written) throw IOException("PNG encoder refused the bitmap")

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                // ClipData carries the read grant to the chosen target and gives the chooser its
                // preview; EXTRA_STREAM alone gets neither on current Android (see QrShare).
                clipData = ClipData.newUri(context.contentResolver, file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, context.getString(R.string.recap_share_chooser_title))
            if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (e: IOException) {
            Toast.makeText(context, context.getString(R.string.recap_share_error_save), Toast.LENGTH_SHORT).show()
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, context.getString(R.string.recap_share_error_no_app), Toast.LENGTH_SHORT).show()
        }
    }

    // The recap palette (RecapColors) as ARGB ints for android.graphics.
    private const val NIGHT = 0xFF0B2621.toInt()
    private const val DEEP = 0xFF0F3A32.toInt()
    private const val MINT = 0xFF8BD6C1.toInt()
    private const val CREAM = 0xFFF6F1E4.toInt()
    private const val GOLD = 0xFFF2C66B.toInt()
    private const val BERRY = 0xFFF08A7C.toInt()
}
