package com.chipmullins.tablewhere.group

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.chipmullins.tablewhere.core.ReceiptPiece
import com.chipmullins.tablewhere.core.ReceiptRows
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
import java.io.File

/**
 * Reads a receipt photo into text the parser understands (ReceiptReader.swift):
 * ML Kit finds the words, [ReceiptRows] puts each line back together (name … price).
 * Everything happens on the phone; the photo is never uploaded.
 */
object ReceiptReader {
    suspend fun read(context: Context, uri: Uri): String {
        val image = InputImage.fromFilePath(context, uri)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val result = recognizer.process(image).await()
            // Pixels are fine: rows are grouped relative to the typical line height.
            val pieces = result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                ReceiptPiece(line.text, box.left.toDouble(), box.top.toDouble(), box.height().toDouble())
            }
            return ReceiptRows.join(pieces)
        } finally {
            recognizer.close()
        }
    }

    /** Somewhere for the camera to put the photo (cache/receipts, shared through the app's FileProvider). */
    fun newPhotoUri(context: Context): Uri {
        val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }  // only ever the one we're reading
        val file = File(dir, "receipt-${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.share", file)
    }
}
