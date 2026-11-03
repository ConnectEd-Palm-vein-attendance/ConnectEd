package com.connected.palm.qr

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import com.connected.palm.data.Student
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// Implements: FR-04 (card issuance). Offline QR card generation (ZXing core) -> PDF -> share/print.
// The scan/identify side of the same QR format is FR-03 (QrPayload, SessionViewModel.onQrScan).

/** Everything printed on one card. The QR itself holds only [payload] (an identifier). */
data class QrCard(
    val schoolName: String,
    val className: String,
    val learnerName: String,
    /** Human-readable id under the name (CSG student_id, or the local admission no.). */
    val displayId: String,
    val payload: String,
    val nameSimulated: Boolean,
    /** True for `LOC:` cards: valid on this phone only, never synced to CSG. */
    val localOnly: Boolean,
)

fun Student.toQrCard(schoolName: String, className: String, installToken: String): QrCard? {
    val payload = QrPayload.encode(this, installToken) ?: return null
    return QrCard(
        schoolName = schoolName,
        className = className,
        learnerName = name,
        displayId = csgStudentId ?: "ADM $admissionNo",
        payload = payload,
        nameSimulated = nameSimulated,
        localOnly = csgStudentId == null,
    )
}

object QrCards {
    // A4 in PostScript points (1/72"), 2 x 3 cards per page.
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 36f
    private const val GAP = 12f
    private const val COLS = 2
    private const val ROWS = 3
    private const val CARD_W = (PAGE_W - 2 * MARGIN - (COLS - 1) * GAP) / COLS
    private const val CARD_H = (PAGE_H - 2 * MARGIN - (ROWS - 1) * GAP) / ROWS
    private const val QR_SIZE = 118f

    private const val DIR = "qr"
    private const val AUTHORITY_SUFFIX = ".fileprovider"

    /**
     * Renders [cards] (one page per six) to a PDF in the app cache and returns the file.
     *
     * PDF lifetime (the cards carry learner names): the cache dir is emptied (a) at the start of
     * every generation, BEFORE the new file is written -- so the file just returned, and any share
     * intent about to be started with it, is never deleted by that same call -- and (b) when the
     * teacher locks/logs out ([clearCache], called from SessionViewModel.lock). A PDF handed to a
     * share target therefore lives until the next generation or the next lock, whichever is first.
     */
    suspend fun createPdf(context: Context, cards: List<QrCard>, fileStem: String): File = withContext(Dispatchers.IO) {
        require(cards.isNotEmpty()) { "No cards to print" }
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }  // (a) previous cards; the new file is created below
        val safeStem = fileStem.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40).ifBlank { "cards" }
        val file = File(dir, "qr-cards-$safeStem.pdf")
        val doc = PdfDocument()
        try {
            cards.chunked(COLS * ROWS).forEachIndexed { pageIndex, chunk ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageIndex + 1).create())
                chunk.forEachIndexed { i, card ->
                    val col = i % COLS
                    val row = i / COLS
                    drawCard(page.canvas, card, MARGIN + col * (CARD_W + GAP), MARGIN + row * (CARD_H + GAP))
                }
                doc.finishPage(page)
            }
            file.outputStream().use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        file
    }

    /** (b) Deletes every generated card PDF (lock/logout). Cheap; safe to call from any thread. */
    fun clearCache(context: Context) {
        File(context.cacheDir, DIR).listFiles()?.forEach { it.delete() }
    }

    /** Hands the PDF to the Android share sheet (which includes Print). Read access is granted
     *  to the chosen app through the FileProvider URI only. */
    fun share(context: Context, file: File, title: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = ClipData.newRawUri(title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun drawCard(canvas: Canvas, card: QrCard, x: Float, y: Float) {
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f; color = Color.GRAY
        }
        canvas.drawRoundRect(x, y, x + CARD_W, y + CARD_H, 8f, 8f, border)

        val pad = 12f
        val textW = CARD_W - 2 * pad
        fun text(size: Float, bold: Boolean, color: Int = Color.BLACK) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        fun line(s: String, p: TextPaint, baseline: Float) {
            val fitted = TextUtils.ellipsize(s, p, textW, TextUtils.TruncateAt.END).toString()
            canvas.drawText(fitted, x + pad, y + baseline, p)
        }

        line(card.schoolName, text(8.5f, false, Color.DKGRAY), 20f)
        line(card.className, text(8.5f, false, Color.DKGRAY), 32f)
        line(card.learnerName, text(14f, true), 52f)
        line(card.displayId, text(10f, false), 67f)

        // QR drawn as vector squares (crisp at any print resolution), with a quiet zone.
        val matrix = QRCodeWriter().encode(
            card.payload, BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2),
        )
        val qrX = x + (CARD_W - QR_SIZE) / 2
        val qrY = y + 76f
        val unit = QR_SIZE / matrix.width
        val ink = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
        for (my in 0 until matrix.height) {
            for (mx in 0 until matrix.width) {
                if (matrix.get(mx, my)) {
                    canvas.drawRect(qrX + mx * unit, qrY + my * unit, qrX + (mx + 1) * unit, qrY + (my + 1) * unit, ink)
                }
            }
        }

        val small = text(7f, false, Color.GRAY)
        val notes = buildList {
            if (card.nameSimulated) add("simulated name")
            if (card.localOnly) add("local learner - works on this phone only")
        }
        if (notes.isNotEmpty()) {
            canvas.drawText(
                TextUtils.ellipsize(notes.joinToString(" | "), small, textW, TextUtils.TruncateAt.END).toString(),
                x + pad, y + CARD_H - 8f, small,
            )
        }
    }
}
