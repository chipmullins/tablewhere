package com.chipmullins.tablewhere.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.chipmullins.tablewhere.R
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.core.Place
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

/**
 * A branded picture of a pick (ShareCard.swift), for group chats and stories:
 * night background, saffron accents, the place in big Outfit type. Always the
 * dark look. 1080×1350 (4:5), the same as iOS at 3×.
 */
object ShareCard {
    /** What the card is announcing (PickShareContext). */
    sealed class Kind(val eyebrow: String, val lead: String) {
        /** Your own spin landed on it. */
        data object Spin : Kind("THE WHEEL PICKED", "The wheel picked")
        /** Shared from a place's details. */
        data object Place : Kind("LET’S EAT AT", "Let’s eat at")
        /** The group decided on it, with the meeting time and the plan's note. */
        data class Group(val meetTime: Instant?, val note: String?) : Kind("WE’RE GOING TO", "We’re going to")
    }

    private const val W = 1080
    private const val H = 1350
    private const val PAD = 84f            // 28 pt at 3×
    private val NIGHT = Color.rgb(0x0B, 0x0B, 0x0F)
    private val SAFFRON = Color.rgb(0xFF, 0xB2, 0x3F)
    private val CREAM = Color.rgb(0xF5, 0xF3, 0xEE)
    private val MUTED = Color.rgb(0xA1, 0x9F, 0xAA)

    /** The city from an address ("12 Main St, Lexington, KY 40507, United States"). */
    fun area(address: String?): String? {
        val parts = address?.split(",")?.map { it.trim() } ?: return null
        return if (parts.size >= 3 && parts[1].isNotEmpty()) parts[1] else null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Shares the picture from a button: draws it off the main thread, and falls back to text if that fails. */
    fun start(context: Context, place: Place, kind: Kind) {
        scope.launch {
            runCatching { share(context, place, kind) }.onFailure {
                android.util.Log.w("TablewhereShare", "share card failed", it)
                PlaceLinks.sharePick(context, place)
            }
        }
    }

    /** Draws the card and opens the share sheet with it (and a line of text). */
    suspend fun share(context: Context, place: Place, kind: Kind) {
        val file = withContext(Dispatchers.Default) {
            val bitmap = draw(context, place, kind)
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "share").apply { mkdirs() }
                File(dir, "tablewhere-pick.png").also { f -> f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, "${kind.lead} ${place.name}!\n${PlaceLinks.mapLink(place)}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(place.name, uri)   // so the share sheet shows a preview
        context.startActivity(Intent.createChooser(send, "Share ${place.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun draw(context: Context, place: Place, kind: Kind): Bitmap {
        val outfit = ResourcesCompat.getFont(context, R.font.outfit_bold) ?: Typeface.DEFAULT_BOLD
        val sansBold = ResourcesCompat.getFont(context, R.font.dmsans_bold) ?: Typeface.DEFAULT_BOLD
        val sansSemi = ResourcesCompat.getFont(context, R.font.dmsans_semibold) ?: Typeface.DEFAULT_BOLD

        val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        c.drawColor(NIGHT)
        // A warm glow in the corner.
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SAFFRON; alpha = (0.22f * 255).toInt(); maskFilter = BlurMaskFilter(210f, BlurMaskFilter.Blur.NORMAL)
        }.let { c.drawCircle(1050f, 225f, 480f, it) }

        // Logo and wordmark.
        val logo = ContextCompat.getDrawable(context, R.drawable.splash_icon)
        // The drawable's saffron disc fills its middle two thirds: size it so the disc is 90 px.
        logo?.setBounds(PAD.toInt() - 22, PAD.toInt() - 22, PAD.toInt() + 113, PAD.toInt() + 113)
        logo?.draw(c)
        val mark = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = outfit; textSize = 54f; color = CREAM }
        val baseline = PAD + 45f - (mark.ascent() + mark.descent()) / 2
        c.drawText("Table", PAD + 120f, baseline, mark)
        val tableWidth = mark.measureText("Table")
        mark.color = SAFFRON
        c.drawText("where", PAD + 120f + tableWidth, baseline, mark)

        // Detail: "Ramen · Lexington", then "Meet tonight at 7:00 PM".
        var detail = listOfNotNull(place.category.ifEmpty { null }, area(place.address)).joinToString(" · ")
        var note: String? = null
        if (kind is Kind.Group) {
            kind.meetTime?.let { detail += (if (detail.isEmpty()) "" else "\n") + "Meet ${MeetTimes.phrase(it)}" }
            note = kind.note?.trim()?.ifEmpty { null }
        }
        val width = W - 2 * PAD.toInt()
        val nameLayout = layout(place.name, TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = outfit; textSize = fitSize(place.name, outfit, width); color = CREAM; letterSpacing = -0.01f
        }, width, 3)
        val detailLayout = layout(detail, TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sansSemi; textSize = 51f; color = MUTED }, width, 3)
        val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(sansSemi, Typeface.ITALIC); textSize = 45f; color = CREAM
        }
        val noteLayout = note?.let { layout("“$it”", notePaint, width - 36 - 30 - 36, 3) }
        val eyebrow = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sansBold; textSize = 39f; color = SAFFRON; letterSpacing = 0.12f }
        val eyebrowHeight = 39f * 1.2f

        // The middle block, centered between the logo and the footer (like the Spacers on iOS).
        val noteBlock = noteLayout?.let { it.height + 72f + 48f } ?: 0f
        val block = eyebrowHeight + 30f + nameLayout.height + 36f + detailLayout.height + noteBlock
        val top = PAD + 90f
        val bottom = H - PAD - 39f * 1.3f - 36f - 12f
        var y = top + ((bottom - top) - block) / 2f

        c.drawText(kind.eyebrow, PAD, y - eyebrow.ascent(), eyebrow)
        y += eyebrowHeight + 30f
        c.save(); c.translate(PAD, y); nameLayout.draw(c); c.restore()
        y += nameLayout.height + 36f
        c.save(); c.translate(PAD, y); detailLayout.draw(c); c.restore()
        y += detailLayout.height
        noteLayout?.let { nl ->
            y += 48f
            val box = RectF(PAD, y, W - PAD, y + nl.height + 72f)
            c.drawRoundRect(box, 36f, 36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; alpha = (0.06f * 255).toInt() })
            c.drawRoundRect(RectF(PAD + 36f, y + 36f, PAD + 45f, y + 36f + nl.height), 5f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SAFFRON })
            c.save(); c.translate(PAD + 36f + 9f + 30f, y + 36f); nl.draw(c); c.restore()
        }

        // Footer: saffron bar and the tagline.
        val footer = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sansSemi; textSize = 39f; color = MUTED }
        val footerBaseline = H - PAD
        c.drawRoundRect(RectF(PAD, footerBaseline - 39f - 36f - 12f, PAD + 108f, footerBaseline - 39f - 36f), 6f, 6f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SAFFRON })
        c.drawText("Tablewhere · let the table decide", PAD, footerBaseline, footer)
        return bitmap
    }

    /** 132 px (44 pt) for most names, shrinking for long ones so they fit in three lines (minimumScaleFactor 0.5). */
    private fun fitSize(name: String, typeface: Typeface, width: Int): Float {
        var size = 132f
        while (size > 66f) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface; textSize = size }
            val l = StaticLayout.Builder.obtain(name, 0, name.length, paint, width).build()
            val longestWord = name.split(" ").maxOfOrNull { paint.measureText(it) } ?: 0f
            if (l.lineCount <= 3 && longestWord <= width) break
            size -= 6f
        }
        return size
    }

    private fun layout(text: String, paint: TextPaint, width: Int, maxLines: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(0f, 1.05f)
            .build()
}
