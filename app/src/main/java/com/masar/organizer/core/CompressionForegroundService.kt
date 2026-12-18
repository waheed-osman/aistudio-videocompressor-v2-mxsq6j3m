package com.masar.organizer.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.masar.organizer.R
import com.masar.organizer.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-wide singleton managing video batch compression, thumbnails, and settings
 * independently of Activity/ViewModel lifecycles so compression survives minimizing
 * the app or locking the phone screen.
 */
object VideoBatchManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val activeCancelFns = ConcurrentHashMap<String, () -> Unit>()

    private val _queue = MutableStateFlow<List<VideoQueueItem>>(emptyList())
    val queue: StateFlow<List<VideoQueueItem>> = _queue.asStateFlow()

    private val _thumbnails = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val thumbnails: StateFlow<Map<String, Bitmap>> = _thumbnails.asStateFlow()

    private val _preset = MutableStateFlow(VideoCompressionPreset.MEDIUM)
    val preset: StateFlow<VideoCompressionPreset> = _preset.asStateFlow()

    private val _keepOriginalAudio = MutableStateFlow(true)
    val keepOriginalAudio: StateFlow<Boolean> = _keepOriginalAudio.asStateFlow()

    private val _maxConcurrent = MutableStateFlow(2)
    val maxConcurrent: StateFlow<Int> = _maxConcurrent.asStateFlow()

    private val _isCompressing = MutableStateFlow(false)
    val isCompressing: StateFlow<Boolean> = _isCompressing.asStateFlow()

    @Volatile
    var isArabic: Boolean = true

    fun setPreset(value: VideoCompressionPreset) {
        _preset.value = value
    }

    fun setKeepOriginalAudio(keep: Boolean) {
        _keepOriginalAudio.value = keep
    }

    fun setMaxConcurrent(count: Int) {
        _maxConcurrent.value = count.coerceIn(1, 3)
    }

    fun cacheThumbnail(uriKey: String, bitmap: Bitmap) {
        if (!_thumbnails.value.containsKey(uriKey)) {
            _thumbnails.value = _thumbnails.value + (uriKey to bitmap)
        }
    }

    fun preloadThumbnails(context: Context, videos: List<FileRecord>) {
        if (videos.isEmpty()) return
        scope.launch {
            for (rec in videos) {
                val uri = Uri.fromFile(File(rec.path))
                val key = uri.toString()
                if (_thumbnails.value.containsKey(key)) continue
                val bmp = VideoCompressor.extractThumbnail(context, uri) ?: continue
                cacheThumbnail(key, bmp)
            }
        }
    }

    private fun extractThumbnailsForItems(context: Context, items: List<VideoQueueItem>) {
        if (items.isEmpty()) return
        scope.launch {
            for (item in items) {
                val key = item.uri.toString()
                if (_thumbnails.value.containsKey(key)) continue
                val bmp = VideoCompressor.extractThumbnail(context, item.uri) ?: continue
                cacheThumbnail(key, bmp)
            }
        }
    }

    fun enqueueUris(context: Context, uris: List<Uri>, folderName: String? = null) {
        if (uris.isEmpty()) return
        val appCtx = context.applicationContext
        scope.launch {
            val existing = _queue.value.map { it.uri.toString() }.toMutableSet()
            val added = uris.mapNotNull { uri ->
                if (!existing.add(uri.toString())) return@mapNotNull null
                val name = VideoCompressor.extractDisplayName(appCtx, uri)
                val probe = VideoCompressor.probeVideoMetadata(appCtx, uri)
                VideoQueueItem(
                    id = UUID.randomUUID().toString(),
                    uri = uri,
                    name = name,
                    folderName = folderName,
                    originalBytes = probe.sizeBytes,
                    durationMs = probe.durationMs,
                    width = probe.width,
                    height = probe.height
                )
            }
            if (added.isNotEmpty()) {
                _queue.value = _queue.value + added
                extractThumbnailsForItems(appCtx, added)
            }
        }
    }

    fun enqueueFolderTree(context: Context, treeUri: Uri, autoStart: Boolean = false) {
        val appCtx = context.applicationContext
        scope.launch {
            val (folderName, foundPairs) = VideoCompressor.scanFolderTreeVideos(appCtx, treeUri)
            if (foundPairs.isEmpty()) return@launch
            val existing = _queue.value.map { it.uri.toString() }.toMutableSet()
            val added = foundPairs.mapNotNull { (uri, name) ->
                if (!existing.add(uri.toString())) return@mapNotNull null
                val probe = VideoCompressor.probeVideoMetadata(appCtx, uri)
                VideoQueueItem(
                    id = UUID.randomUUID().toString(),
                    uri = uri,
                    name = name,
                    folderName = folderName,
                    originalBytes = probe.sizeBytes,
                    durationMs = probe.durationMs,
                    width = probe.width,
                    height = probe.height
                )
            }
            if (added.isNotEmpty()) {
                _queue.value = _queue.value + added
                extractThumbnailsForItems(appCtx, added)
                if (autoStart && !_isCompressing.value) {
                    withContext(Dispatchers.Main) {
                        startCompressionService(appCtx)
                    }
                }
            }
        }
    }

    fun enqueueFileRecords(
        context: Context,
        records: List<FileRecord>,
        folderName: String? = null,
        autoStart: Boolean = false
    ) {
        if (records.isEmpty()) return
        val appCtx = context.applicationContext
        scope.launch {
            val existing = _queue.value.map { it.uri.toString() }.toMutableSet()
            val added = records.mapNotNull { rec ->
                val uri = Uri.fromFile(File(rec.path))
                if (!existing.add(uri.toString())) return@mapNotNull null
                val probe = VideoCompressor.probeVideoMetadata(appCtx, uri)
                VideoQueueItem(
                    id = UUID.randomUUID().toString(),
                    uri = uri,
                    name = rec.name,
                    folderName = folderName ?: File(rec.path).parentFile?.name,
                    originalBytes = if (probe.sizeBytes > 0L) probe.sizeBytes else rec.sizeBytes,
                    durationMs = probe.durationMs,
                    width = probe.width,
                    height = probe.height
                )
            }
            if (added.isNotEmpty()) {
                _queue.value = _queue.value + added
                extractThumbnailsForItems(appCtx, added)
                if (autoStart && !_isCompressing.value) {
                    withContext(Dispatchers.Main) {
                        startCompressionService(appCtx)
                    }
                }
            }
        }
    }

    fun removeQueueItem(itemId: String) {
        activeCancelFns.remove(itemId)?.invoke()
        _queue.value = _queue.value.filterNot { it.id == itemId }
        if (activeCancelFns.isEmpty() && _queue.value.none { it.status == VideoQueueStatus.QUEUED }) {
            _isCompressing.value = false
        }
    }

    fun clearCompleted() {
        _queue.value = _queue.value.filterNot {
            it.status == VideoQueueStatus.COMPLETED ||
                it.status == VideoQueueStatus.FAILED ||
                it.status == VideoQueueStatus.CANCELLED
        }
    }

    fun prepareQueueForStart(): Boolean {
        _queue.value = _queue.value.map { item ->
            if (item.status == VideoQueueStatus.FAILED || item.status == VideoQueueStatus.CANCELLED) {
                item.copy(status = VideoQueueStatus.QUEUED, progressPct = 0, errorMessage = null)
            } else {
                item
            }
        }
        return _queue.value.any {
            it.status == VideoQueueStatus.QUEUED || it.status == VideoQueueStatus.COMPRESSING
        }
    }

    fun startCompressionService(context: Context) {
        if (!prepareQueueForStart()) return
        val appCtx = context.applicationContext
        val intent = Intent(appCtx, CompressionForegroundService::class.java).apply {
            action = CompressionForegroundService.ACTION_START
        }
        ContextCompat.startForegroundService(appCtx, intent)
    }

    fun stopAllFromUi(context: Context) {
        stopAllInternal()
        val appCtx = context.applicationContext
        val stopIntent = Intent(appCtx, CompressionForegroundService::class.java).apply {
            action = CompressionForegroundService.ACTION_STOP
        }
        runCatching { appCtx.startService(stopIntent) }
    }

    internal fun beginQueueExecution(context: Context) {
        if (!prepareQueueForStart()) {
            _isCompressing.value = false
            return
        }
        _isCompressing.value = true
        val appCtx = context.applicationContext
        mainHandler.post { pumpQueue(appCtx) }
    }

    internal fun stopAllInternal() {
        val cancels = activeCancelFns.values.toList()
        activeCancelFns.clear()
        cancels.forEach { it.invoke() }
        _queue.value = _queue.value.map {
            if (it.status == VideoQueueStatus.COMPRESSING || it.status == VideoQueueStatus.QUEUED) {
                it.copy(status = VideoQueueStatus.CANCELLED)
            } else {
                it
            }
        }
        _isCompressing.value = false
    }

    private fun pumpQueue(appCtx: Context) {
        val limit = _maxConcurrent.value.coerceIn(1, 3)
        while (activeCancelFns.size < limit) {
            val next = _queue.value.firstOrNull { it.status == VideoQueueStatus.QUEUED } ?: break
            updateQueueItem(next.id) {
                it.copy(status = VideoQueueStatus.COMPRESSING, progressPct = 0, errorMessage = null)
            }

            val cancelFn = VideoCompressor.compress(
                context = appCtx,
                inputUri = next.uri,
                inputName = next.name,
                folderName = next.folderName,
                preset = _preset.value,
                keepOriginalAudio = _keepOriginalAudio.value,
                onProgress = { pct ->
                    updateQueueItem(next.id) { item ->
                        if (item.status == VideoQueueStatus.COMPRESSING) item.copy(progressPct = pct) else item
                    }
                },
                onSuccess = { res ->
                    activeCancelFns.remove(next.id)
                    updateQueueItem(next.id) { item ->
                        item.copy(
                            status = VideoQueueStatus.COMPLETED,
                            progressPct = 100,
                            result = res
                        )
                    }
                    mainHandler.post { pumpQueue(appCtx) }
                },
                onError = { err ->
                    activeCancelFns.remove(next.id)
                    updateQueueItem(next.id) { item ->
                        item.copy(
                            status = VideoQueueStatus.FAILED,
                            errorMessage = err
                        )
                    }
                    mainHandler.post { pumpQueue(appCtx) }
                }
            )
            activeCancelFns[next.id] = cancelFn
        }

        val stillPendingOrRunning = activeCancelFns.isNotEmpty() ||
            _queue.value.any {
                it.status == VideoQueueStatus.QUEUED || it.status == VideoQueueStatus.COMPRESSING
            }
        if (!stillPendingOrRunning) {
            _isCompressing.value = false
        }
    }

    private fun updateQueueItem(id: String, transform: (VideoQueueItem) -> VideoQueueItem) {
        _queue.value = _queue.value.map { if (it.id == id) transform(it) else it }
    }
}

class CompressionForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.masar.organizer.action.START_COMPRESSION"
        const val ACTION_STOP = "com.masar.organizer.action.STOP_COMPRESSION"

        private const val CHANNEL_PROGRESS_ID = "masar_compress_progress"
        private const val CHANNEL_DONE_ID = "masar_compress_done"
        private const val NOTIF_ID_PROGRESS = 2001
        private const val NOTIF_ID_DONE = 2002
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var hasPostedStart = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            monitorJob?.cancel()
            VideoBatchManager.stopAllInternal()
            releaseWakeLock()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        promoteToForeground(buildProgressNotification())
        acquireWakeLock()

        if (!hasPostedStart) {
            hasPostedStart = true
            VideoBatchManager.beginQueueExecution(applicationContext)
        } else if (!VideoBatchManager.isCompressing.value) {
            VideoBatchManager.beginQueueExecution(applicationContext)
        }

        startProgressObserver()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(notification: Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID_PROGRESS, notification, fgsType)
    }

    private fun startProgressObserver() {
        if (monitorJob?.isActive == true) return
        monitorJob = serviceScope.launch {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            while (true) {
                delay(450)
                val running = VideoBatchManager.isCompressing.value
                if (running) {
                    nm.notify(NOTIF_ID_PROGRESS, buildProgressNotification())
                } else {
                    postCompletionNotification(nm)
                    releaseWakeLock()
                    ServiceCompat.stopForeground(
                        this@CompressionForegroundService,
                        ServiceCompat.STOP_FOREGROUND_REMOVE
                    )
                    stopSelf()
                    break
                }
            }
        }
    }

    private fun buildProgressNotification(): Notification {
        val q = VideoBatchManager.queue.value
        val active = q.filter { it.status == VideoQueueStatus.COMPRESSING }
        val completed = q.count { it.status == VideoQueueStatus.COMPLETED }
        val total = q.size.coerceAtLeast(1)
        val avgPct = if (active.isNotEmpty()) {
            val activeSum = active.sumOf { it.progressPct }
            (((completed * 100) + activeSum).toFloat() / total.toFloat()).toInt().coerceIn(0, 99)
        } else {
            ((completed * 100) / total).coerceIn(0, 100)
        }

        val ar = VideoBatchManager.isArabic
        val title = if (ar) {
            "مسار · ضغط الفيديو في الخلفية ($completed/$total)"
        } else {
            "Masar · Background Compression ($completed/$total)"
        }

        val body = when {
            active.isEmpty() && ar -> "جارٍ تجهيز قائمة الضغط..."
            active.isEmpty() -> "Preparing compression queue..."
            active.size == 1 -> "${active[0].name} · ${active[0].progressPct}%"
            ar -> "${active.size} فيديوهات معاً · ${active.joinToString(", ") { "${it.name} (${it.progressPct}%)" }}"
            else -> "${active.size} parallel · ${active.joinToString(", ") { "${it.name} (${it.progressPct}%)" }}"
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CompressionForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_stat_compress)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setProgress(100, avgPct, active.isEmpty())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, if (ar) "إيقاف" else "Stop", stopIntent)
            .build()
    }

    private fun postCompletionNotification(nm: NotificationManager) {
        val q = VideoBatchManager.queue.value
        val doneCount = q.count { it.status == VideoQueueStatus.COMPLETED }
        if (doneCount == 0) return

        val origSum = q.filter { it.result != null }.sumOf { it.originalBytes }
        val compSum = q.sumOf { it.result?.compressedBytes ?: 0L }
        val savedPct = if (origSum > 0L) {
            (((origSum - compSum).toDouble() / origSum.toDouble()) * 100.0).toInt().coerceIn(0, 99)
        } else 0

        val ar = VideoBatchManager.isArabic
        val title = if (ar) "اكتمل ضغط $doneCount فيديو" else "Compressed $doneCount video(s)"
        val body = if (ar) {
            "تم توفير $savedPct% من الحجم مع الاحتفاظ بالصوت الأصلي"
        } else {
            "Saved $savedPct% space with original audio preserved"
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, CHANNEL_DONE_ID)
            .setSmallIcon(R.drawable.ic_stat_compress)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        nm.notify(NOTIF_ID_DONE, notif)
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "masar:VideoCompressionWakeLock").apply {
            setReferenceCounted(false)
            acquire(60 * 60 * 1000L) // Safety 60-min ceiling; released automatically on finish/stop
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS_ID,
                "Video Compression Progress",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            val doneChannel = NotificationChannel(
                CHANNEL_DONE_ID,
                "Compression Completed",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannel(progressChannel)
            nm.createNotificationChannel(doneChannel)
        }
    }
}
