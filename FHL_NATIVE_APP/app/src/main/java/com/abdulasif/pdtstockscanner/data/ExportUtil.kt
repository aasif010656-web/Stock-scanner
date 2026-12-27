package com.abdulasif.pdtstockscanner.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import androidx.core.content.FileProvider
import com.abdulasif.pdtstockscanner.PdfViewerActivity
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

object ExportUtil {
    const val FILE_PROVIDER_AUTHORITY = "com.abdulasif.pdtstockscanner.fixed.fileprovider"

    /**
     * Generates a crisp barcode Bitmap using ZXing (EAN-13, UPC-A, EAN-8, or Code 128 fallback).
     */
    fun generateBarcodeBitmap(
        code: String,
        width: Int = 720,
        height: Int = 220,
        includeText: Boolean = true
    ): Bitmap? {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return null
        val preferred = when {
            trimmed.matches(Regex("^\\d{13}$")) -> BarcodeFormat.EAN_13
            trimmed.matches(Regex("^\\d{12}$")) -> BarcodeFormat.UPC_A
            trimmed.matches(Regex("^\\d{8}$")) -> BarcodeFormat.EAN_8
            else -> BarcodeFormat.CODE_128
        }
        val matrix: BitMatrix = runCatching {
            MultiFormatWriter().encode(trimmed, preferred, width, height)
        }.getOrElse {
            runCatching {
                MultiFormatWriter().encode(trimmed, BarcodeFormat.CODE_128, width, height)
            }.getOrNull() ?: return null
        }

        val textSpace = if (includeText) 56 else 16
        val bmp = Bitmap.createBitmap(width, height + textSpace, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        for (x in 0 until width) {
            for (y in 0 until height) {
                if (matrix.get(x, y)) bmp.setPixel(x, y, Color.BLACK)
            }
        }
        if (includeText) {
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 34f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.MONOSPACE
            }
            canvas.drawText(trimmed, width / 2f, height + 38f, paint)
        }
        return bmp
    }

    /**
     * Generates a native multi-page A4 label PDF (5 labels per page) with ZXing barcodes & prices.
     * Returns pair of (File, base64Pdf).
     */
    fun generateA4LabelPdf(context: Context, title: String, items: List<LabelItem>): Pair<File, String> {
        val doc = PdfDocument()
        val pageW = 595 // A4 points @ 72dpi
        val pageH = 842
        val perPage = 5
        val margin = 28f
        val gap = 12f
        val cardH = (pageH - margin * 2 - gap * (perPage - 1)) / perPage

        val borderPaint = Paint().apply {
            color = Color.rgb(30, 34, 48)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val bgPaint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val pricePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(180, 12, 18)
            textSize = 26f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 10f
            typeface = Typeface.MONOSPACE
        }

        val pages = items.chunked(perPage).ifEmpty { listOf(emptyList()) }
        pages.forEachIndexed { pageIndex, pageItems ->
            val info = PdfDocument.PageInfo.Builder(pageW, pageH, pageIndex + 1).create()
            val page = doc.startPage(info)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            pageItems.forEachIndexed { slotIdx, item ->
                val top = margin + slotIdx * (cardH + gap)
                val bottom = top + cardH
                val left = margin
                val right = pageW - margin
                canvas.drawRect(left, top, right, bottom, bgPaint)
                canvas.drawRect(left, top, right, bottom, borderPaint)

                // Description
                canvas.save()
                canvas.translate(left + 14f, top + 14f)
                val descWidth = (right - left - 180f).toInt().coerceAtLeast(100)
                val sl = StaticLayout.Builder.obtain(
                    item.description.ifBlank { "Unnamed item" },
                    0,
                    item.description.ifBlank { "Unnamed item" }.length,
                    titlePaint,
                    descWidth
                ).setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(3).build()
                sl.draw(canvas)
                canvas.restore()

                // Price
                if (item.price.isNotBlank()) {
                    canvas.drawText(item.price, right - 16f, top + 46f, pricePaint)
                    canvas.drawText("FHL ELECTRONICS", right - 16f, top + 64f, subPaint.apply { textAlign = Paint.Align.RIGHT })
                }

                // Barcode image
                val bcBmp = generateBarcodeBitmap(item.barcode, 440, 82, includeText = true)
                if (bcBmp != null) {
                    val destW = 240f
                    val destH = 62f
                    val destRect = android.graphics.RectF(
                        left + 14f,
                        bottom - destH - 12f,
                        left + 14f + destW,
                        bottom - 12f
                    )
                    canvas.drawBitmap(bcBmp, null, destRect, null)
                    bcBmp.recycle()
                }
            }
            doc.finishPage(page)
        }

        val safe = title.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "FHL_A4_Labels" }
        val file = File(context.cacheDir, "${safe}_${System.currentTimeMillis()}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        val bos = ByteArrayOutputStream()
        doc.writeTo(bos)
        doc.close()
        val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
        return file to b64
    }

    fun openPdfInNativeViewer(context: Context, file: File, title: String) {
        val intent = Intent(context, PdfViewerActivity::class.java).apply {
            putExtra(PdfViewerActivity.EXTRA_FILE_PATH, file.absolutePath)
            putExtra(PdfViewerActivity.EXTRA_TITLE, title)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openPdfBase64InNativeViewer(context: Context, base64Data: String, title: String) {
        val clean = if (base64Data.startsWith("data:")) {
            base64Data.substringAfter(",", base64Data)
        } else base64Data
        val bytes = Base64.decode(clean, Base64.DEFAULT)
        val file = File(context.cacheDir, "fhl_pdf_${System.currentTimeMillis()}.pdf")
        file.writeBytes(bytes)
        openPdfInNativeViewer(context, file, title)
    }

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri: Uri = FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun shareCsv(context: Context, fileName: String, csvContent: String) {
        val safe = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val file = File(context.cacheDir, if (safe.endsWith(".csv")) safe else "$safe.csv")
        file.writeText("\uFEFF$csvContent", Charsets.UTF_8)
        shareFile(context, file, "text/csv", "Share $fileName")
    }

    fun shareBitmap(context: Context, bitmap: Bitmap, fileName: String) {
        val file = File(context.cacheDir, "$fileName.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        shareFile(context, file, "image/png", "Share Barcode")
    }

    fun shareText(context: Context, text: String, chooserTitle: String = "Share via") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cb.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun csvEscape(value: String): String {
        val needs = value.contains(',') || value.contains('"') || value.contains('\n')
        return if (needs) "\"${value.replace("\"", "\"\"")}\"" else value
    }

    fun openExternalUrl(context: Context, rawUrl: String) {
        val url = rawUrl.trim()
        if (!url.startsWith("https://") && !url.startsWith("http://") && !url.startsWith("whatsapp://")) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
