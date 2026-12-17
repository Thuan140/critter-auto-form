package com.dauthu.auto.vision

import android.graphics.Bitmap
import com.dauthu.auto.model.StageId
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class StageOcrEngine {
    private val recognizerDelegate = lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val recognizer by recognizerDelegate

    fun close() {
        if (recognizerDelegate.isInitialized()) {
            runCatching { recognizer.close() }
        }
    }

    /**
     * Crops the top-center stage badge ("17-6") and runs offline ML Kit OCR.
     */
    suspend fun readStageId(screenBitmap: Bitmap, geo: LayoutGeometry): StageId? {
        if (screenBitmap.width < 16 || screenBitmap.height < 16) return null
        val r = geo.stageBadgeRect()
        val x = r.left.toInt().coerceIn(0, screenBitmap.width - 2)
        val y = r.top.toInt().coerceIn(0, screenBitmap.height - 2)
        val w = r.width.toInt().coerceIn(2, screenBitmap.width - x)
        val h = r.height.toInt().coerceIn(2, screenBitmap.height - y)

        val cropped = Bitmap.createBitmap(screenBitmap, x, y, w, h)
        // Upscale 2x for crisp digit recognition on lower-res emulators
        val scaled = Bitmap.createScaledBitmap(cropped, w * 2, h * 2, true)
        if (scaled != cropped) cropped.recycle()

        val rawText = try {
            recognizeText(scaled)
        } finally {
            scaled.recycle()
        }
        return rawText?.let { StageId.parse(it) }
    }

    private suspend fun recognizeText(bitmap: Bitmap): String? =
        suspendCancellableCoroutine { cont ->
            val input = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(input)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result.text)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }
}
