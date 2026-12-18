package com.masar.organizer.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale

object Deduplicator {

    private const val PARTIAL_BYTES = 65_536
    private const val BUFFER_BYTES = 262_144

    fun computePartialHash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val length = file.length()
        RandomAccessFile(file, "r").use { raf ->
            val buf = ByteArray(PARTIAL_BYTES)
            val headRead = raf.read(buf)
            if (headRead > 0) digest.update(buf, 0, headRead)
            if (length > PARTIAL_BYTES * 2L) {
                raf.seek(length - PARTIAL_BYTES)
                val tailRead = raf.read(buf)
                if (tailRead > 0) digest.update(buf, 0, tailRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun computeFullSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(BUFFER_BYTES)
        file.inputStream().use { input ->
            var read = input.read(buf)
            while (read != -1) {
                digest.update(buf, 0, read)
                read = input.read(buf)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun computeDHashFromGray9x8(gray72: IntArray): Long {
        if (gray72.size < 72) return 0L
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            val row = y * 9
            for (x in 0 until 8) {
                if (gray72[row + x] > gray72[row + x + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun computeImageDHash(file: File): Long? {
        if (!file.exists()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while (bounds.outWidth / sample > 128 || bounds.outHeight / sample > 128) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeFile(file.path, opts) ?: return null
            val scaled = Bitmap.createScaledBitmap(decoded, 9, 8, true)
            if (scaled !== decoded) decoded.recycle()

            try {
                val pixels = IntArray(72)
                scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
                val gray = IntArray(72) { i ->
                    val c = pixels[i]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    (0.299 * r + 0.587 * g + 0.114 * b).toInt()
                }
                computeDHashFromGray9x8(gray)
            } finally {
                scaled.recycle()
            }
        }.getOrNull()
    }

    fun normalizeSimilarStem(fileName: String): String {
        val stem = fileName.substringBeforeLast('.').lowercase(Locale.US)
        return stem
            .replace(Regex("""\s*\(\d+\)$"""), "")
            .replace(Regex("""(_copy|-copy|_compressed.*|_edited|-\d{1,2})$"""), "")
            .replace(Regex("""[\s_\-]+"""), "_")
            .trim('_')
    }

    fun selectKeptFile(
        files: List<FileRecord>,
        rule: KeepRule,
        preferredPrefix: String? = null,
        manualOverrideId: String? = null
    ): FileRecord {
        if (manualOverrideId != null) {
            files.firstOrNull { it.id == manualOverrideId }?.let { return it }
        }
        return when (rule) {
            KeepRule.OLDEST -> files.minWith(compareBy<FileRecord> { it.modifiedMs }.thenBy { it.path })
            KeepRule.NEWEST -> files.maxWith(compareBy<FileRecord> { it.modifiedMs }.thenBy { -it.path.length })
            KeepRule.PREFERRED_PATH -> {
                val pref = preferredPrefix?.trim()?.lowercase(Locale.US).orEmpty()
                if (pref.isEmpty()) {
                    files.minWith(compareBy<FileRecord> { it.modifiedMs }.thenBy { it.path })
                } else {
                    files.minWith(
                        compareBy<FileRecord> {
                            if (it.path.lowercase(Locale.US).startsWith(pref)) 0 else 1
                        }.thenBy { it.modifiedMs }.thenBy { it.path.length }
                    )
                }
            }
            KeepRule.SHORTEST_PATH -> files.minWith(compareBy<FileRecord> { it.path.length }.thenBy { it.modifiedMs })
        }
    }

    fun findDuplicates(
        records: List<FileRecord>,
        keepRule: KeepRule = KeepRule.OLDEST,
        preferredPrefix: String? = null,
        manualOverrides: Map<String, String> = emptyMap()
    ): List<DuplicateGroup> {
        val sizeBuckets = records.filter { it.sizeBytes > 0L }.groupBy { it.sizeBytes }

        val partialBuckets = mutableMapOf<Pair<Long, String>, MutableList<FileRecord>>()
        for ((size, bucket) in sizeBuckets) {
            if (bucket.size < 2) continue
            for (rec in bucket) {
                val f = File(rec.path)
                if (!f.exists()) continue
                val partial = rec.partialHash ?: runCatching { computePartialHash(f) }.getOrNull() ?: continue
                rec.partialHash = partial
                partialBuckets.getOrPut(size to partial) { mutableListOf() }.add(rec)
            }
        }

        val fullBuckets = mutableMapOf<String, MutableList<FileRecord>>()
        for (bucket in partialBuckets.values) {
            if (bucket.size < 2) continue
            for (rec in bucket) {
                val f = File(rec.path)
                if (!f.exists()) continue
                val full = rec.sha256 ?: runCatching { computeFullSha256(f) }.getOrNull() ?: continue
                rec.sha256 = full
                fullBuckets.getOrPut(full) { mutableListOf() }.add(rec)
            }
        }

        return fullBuckets.entries
            .filter { it.value.size >= 2 }
            .map { (sha, matched) ->
                val kept = selectKeptFile(matched, keepRule, preferredPrefix, manualOverrides[sha])
                val candidates = matched.filter { it.id != kept.id }
                DuplicateGroup(
                    sha256 = sha,
                    sizeBytes = kept.sizeBytes,
                    keptFile = kept,
                    candidates = candidates,
                    matchKind = DuplicateMatchKind.EXACT_SHA256,
                    similarityPercent = 100
                )
            }
            .sortedByDescending { it.sizeBytes * it.candidates.size }
    }

    fun findSimilarGroups(
        records: List<FileRecord>,
        excludeExactFileIds: Set<String>,
        keepRule: KeepRule = KeepRule.OLDEST,
        preferredPrefix: String? = null,
        manualOverrides: Map<String, String> = emptyMap(),
        maxHammingDistance: Int = 6
    ): List<DuplicateGroup> {
        val remaining = records.filter { it.id !in excludeExactFileIds }
        val groups = mutableListOf<DuplicateGroup>()
        val usedIds = mutableSetOf<String>()

        // 1. Visual similarity (dHash) for images
        val imageHashes = remaining
            .filter { it.category == FileCategory.IMAGES }
            .take(150)
            .mapNotNull { rec ->
                val h = computeImageDHash(File(rec.path)) ?: return@mapNotNull null
                rec to h
            }

        for (i in imageHashes.indices) {
            val (anchorRec, anchorHash) = imageHashes[i]
            if (anchorRec.id in usedIds) continue
            val cluster = mutableListOf(anchorRec)
            var worstDist = 0
            for (j in i + 1 until imageHashes.size) {
                val (candRec, candHash) = imageHashes[j]
                if (candRec.id in usedIds) continue
                val dist = hammingDistance(anchorHash, candHash)
                if (dist <= maxHammingDistance) {
                    cluster.add(candRec)
                    if (dist > worstDist) worstDist = dist
                }
            }
            if (cluster.size >= 2) {
                cluster.forEach { usedIds.add(it.id) }
                val key = "sim-img-${anchorHash.toString(16)}"
                val kept = selectKeptFile(cluster, keepRule, preferredPrefix, manualOverrides[key])
                val simPct = (((64 - worstDist) / 64.0) * 100.0).toInt().coerceIn(80, 99)
                groups.add(
                    DuplicateGroup(
                        sha256 = key,
                        sizeBytes = kept.sizeBytes,
                        keptFile = kept,
                        candidates = cluster.filter { it.id != kept.id },
                        matchKind = DuplicateMatchKind.SIMILAR_VISUAL,
                        similarityPercent = simPct
                    )
                )
            }
        }

        // 2. Normalized filename similarity across videos, documents, and remaining files
        val nameBuckets = remaining
            .filter { it.id !in usedIds }
            .groupBy { it.category to normalizeSimilarStem(it.name) }

        for ((pair, bucket) in nameBuckets) {
            val (_, stem) = pair
            if (stem.length < 3 || bucket.size < 2) continue
            val key = "sim-name-${pair.first.name}-$stem"
            val kept = selectKeptFile(bucket, keepRule, preferredPrefix, manualOverrides[key])
            groups.add(
                DuplicateGroup(
                    sha256 = key,
                    sizeBytes = kept.sizeBytes,
                    keptFile = kept,
                    candidates = bucket.filter { it.id != kept.id },
                    matchKind = DuplicateMatchKind.SIMILAR_NAME,
                    similarityPercent = 88
                )
            )
        }

        return groups.sortedByDescending { it.candidates.sumOf { c -> c.sizeBytes } }
    }
}
