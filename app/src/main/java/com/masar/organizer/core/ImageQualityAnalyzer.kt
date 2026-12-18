package com.masar.organizer.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

object ImageQualityAnalyzer {

    /**
     * Pure-JVM Laplacian variance calculation over an 8-bit grayscale pixel buffer.
     * Higher variance = sharper edges; lower variance = blurry/out-of-focus image.
     */
    fun computeLaplacianVariance(gray: IntArray, width: Int, height: Int): Double {
        if (width < 3 || height < 3 || gray.size < width * height) return 0.0
        var sum = 0.0
        var sumSq = 0.0
        var count = 0

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val lap = (
                    gray[idx - width] +
                        gray[idx + width] +
                        gray[idx - 1] +
                        gray[idx + 1] -
                        4 * gray[idx]
                    ).toDouble()
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return 0.0
        val mean = sum / count
        return max(0.0, sumSq / count - mean * mean)
    }

    private fun computeBitmapSharpness(bmp: Bitmap): Double {
        val maxDim = max(bmp.width, bmp.height)
        val working = if (maxDim > 360) {
            val scale = 360f / maxDim.toFloat()
            Bitmap.createScaledBitmap(
                bmp,
                max(3, (bmp.width * scale).roundToInt()),
                max(3, (bmp.height * scale).roundToInt()),
                true
            )
        } else {
            bmp
        }

        return try {
            val w = working.width
            val h = working.height
            val pixels = IntArray(w * h)
            working.getPixels(pixels, 0, w, 0, 0, w, h)
            val gray = IntArray(w * h) { i ->
                val c = pixels[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            }
            computeLaplacianVariance(gray, w, h)
        } finally {
            if (working !== bmp) working.recycle()
        }
    }

    fun evaluateMetrics(
        file: FileRecord,
        width: Int,
        height: Int,
        sharpnessScore: Double,
        minWidth: Int = 640,
        minHeight: Int = 480,
        minSharpness: Double = 85.0,
        minSizeBytes: Long = 40_960L
    ): ImageQualityReport {
        val roundedSharpness = (sharpnessScore * 10.0).roundToInt() / 10.0
        val ratio = ((width.toDouble() / max(height, 1).toDouble()) * 100.0).roundToInt() / 100.0
        val isLowRes = width < minWidth || height < minHeight
        val isBlurry = roundedSharpness < minSharpness
        val isTiny = file.sizeBytes < minSizeBytes

        val reasons = mutableListOf<String>()
        if (isLowRes) reasons.add("Low resolution (${width}x${height} < ${minWidth}x${minHeight})")
        if (isBlurry) reasons.add("Blurry focus (Laplacian $roundedSharpness < $minSharpness)")
        if (isTiny) reasons.add("Tiny compressed file (${file.sizeBytes / 1024} KB)")

        return ImageQualityReport(
            file = file,
            width = width,
            height = height,
            sharpnessScore = roundedSharpness,
            aspectRatio = ratio,
            isLowResolution = isLowRes,
            isBlurry = isBlurry,
            isTinyFile = isTiny,
            reasons = reasons,
            mediaType = FileCategory.IMAGES
        )
    }

    fun evaluateVideoMetrics(
        file: FileRecord,
        width: Int,
        height: Int,
        durationMs: Long,
        bitrateKbps: Int,
        sharpnessScore: Double,
        minWidth: Int = 640,
        minHeight: Int = 360,
        minBitrateKbps: Int = 450,
        minSharpness: Double = 55.0,
        minSizeBytes: Long = 102_400L
    ): ImageQualityReport {
        val roundedSharpness = (sharpnessScore * 10.0).roundToInt() / 10.0
        val ratio = ((width.toDouble() / max(height, 1).toDouble()) * 100.0).roundToInt() / 100.0
        val shortEdge = kotlin.math.min(width, height)
        val longEdge = max(width, height)
        val isLowRes = longEdge < minWidth || shortEdge < minHeight
        val isBlurry = sharpnessScore > 0.0 && roundedSharpness < minSharpness
        val isLowBitrate = bitrateKbps in 1 until minBitrateKbps
        val isTiny = file.sizeBytes < minSizeBytes

        val reasons = mutableListOf<String>()
        if (isLowRes) reasons.add("Low video resolution (${width}x${height})")
        if (isLowBitrate) reasons.add("Low bitrate (${bitrateKbps} kbps < ${minBitrateKbps} kbps)")
        if (isBlurry) reasons.add("Soft/blurry frame ($roundedSharpness < $minSharpness)")
        if (isTiny) reasons.add("Tiny clip (${file.sizeBytes / 1024} KB)")

        return ImageQualityReport(
            file = file,
            width = width,
            height = height,
            sharpnessScore = roundedSharpness,
            aspectRatio = ratio,
            isLowResolution = isLowRes,
            isBlurry = isBlurry,
            isTinyFile = isTiny,
            reasons = reasons,
            mediaType = FileCategory.VIDEOS,
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            isLowBitrate = isLowBitrate
        )
    }

    fun inspectAndroidImage(
        file: FileRecord,
        minWidth: Int = 640,
        minHeight: Int = 480,
        minSharpness: Double = 85.0,
        minSizeBytes: Long = 40_960L
    ): ImageQualityReport? {
        val target = File(file.path)
        if (!target.exists()) return null

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(target.path, boundsOpts)
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return null

        var sampleSize = 1
        while (origW / sampleSize > 480 || origH / sampleSize > 480) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bmp = BitmapFactory.decodeFile(target.path, decodeOpts) ?: return null
        return try {
            val sharpness = computeBitmapSharpness(bmp)
            evaluateMetrics(
                file = file,
                width = origW,
                height = origH,
                sharpnessScore = sharpness,
                minWidth = minWidth,
                minHeight = minHeight,
                minSharpness = minSharpness,
                minSizeBytes = minSizeBytes
            )
        } finally {
            bmp.recycle()
        }
    }

    fun inspectAndroidVideo(
        file: FileRecord,
        minWidth: Int = 640,
        minHeight: Int = 360,
        minBitrateKbps: Int = 450,
        minSharpness: Double = 55.0
    ): ImageQualityReport? {
        val target = File(file.path)
        if (!target.exists()) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(target.path)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val metaBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            if (w <= 0 || h <= 0) return null

            val bitrateKbps = if (metaBitrate > 0) {
                metaBitrate / 1000
            } else if (durationMs > 500L) {
                ((file.sizeBytes * 8L) / durationMs).toInt()
            } else 0

            val probeTimeUs = if (durationMs > 2_000L) 1_000_000L else (durationMs * 400L)
            val frame = retriever.getFrameAtTime(probeTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)

            val sharpness = if (frame != null) {
                try {
                    computeBitmapSharpness(frame)
                } finally {
                    frame.recycle()
                }
            } else 0.0

            evaluateVideoMetrics(
                file = file,
                width = w,
                height = h,
                durationMs = durationMs,
                bitrateKbps = bitrateKbps,
                sharpnessScore = sharpness,
                minWidth = minWidth,
                minHeight = minHeight,
                minBitrateKbps = minBitrateKbps,
                minSharpness = minSharpness
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
