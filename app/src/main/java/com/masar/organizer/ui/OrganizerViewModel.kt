package com.masar.organizer.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.masar.organizer.core.ActionExecutor
import com.masar.organizer.core.ActionType
import com.masar.organizer.core.AppLockManager
import com.masar.organizer.core.Deduplicator
import com.masar.organizer.core.DefaultAndroidExclusions
import com.masar.organizer.core.DeletionMode
import com.masar.organizer.core.DuplicateGroup
import com.masar.organizer.core.FileCategory
import com.masar.organizer.core.FileRecord
import com.masar.organizer.core.FileScanner
import com.masar.organizer.core.ImageQualityAnalyzer
import com.masar.organizer.core.ImageQualityReport
import com.masar.organizer.core.KeepRule
import com.masar.organizer.core.MediaStoreScanner
import com.masar.organizer.core.PlannedAction
import com.masar.organizer.core.ScanProgress
import com.masar.organizer.core.VideoBatchManager
import com.masar.organizer.core.VideoCompressionPreset
import com.masar.organizer.core.VideoQueueItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class ScanState { IDLE, SCANNING, COMPLETED, CANCELLED }

class OrganizerViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    @Suppress("DEPRECATION")
    private val externalRoot: File = Environment.getExternalStorageDirectory()
    private val trashFolder: File = File(externalRoot, ".MasarTrash")

    private val _language = MutableStateFlow(AppLanguage.AR)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _darkTheme = MutableStateFlow(true)
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _keepRule = MutableStateFlow(KeepRule.OLDEST)
    val keepRule: StateFlow<KeepRule> = _keepRule.asStateFlow()

    private val _scanState = MutableStateFlow(ScanState.IDLE)
    val scanState: StateFlow<ScanState> = _scanState.asStateFlow()

    private val _scanProgress = MutableStateFlow(ScanProgress())
    val scanProgress: StateFlow<ScanProgress> = _scanProgress.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _files = MutableStateFlow<List<FileRecord>>(emptyList())
    val files: StateFlow<List<FileRecord>> = _files.asStateFlow()

    private val _duplicates = MutableStateFlow<List<DuplicateGroup>>(emptyList())
    val duplicates: StateFlow<List<DuplicateGroup>> = _duplicates.asStateFlow()

    private val _qualityReports = MutableStateFlow<List<ImageQualityReport>>(emptyList())
    val qualityReports: StateFlow<List<ImageQualityReport>> = _qualityReports.asStateFlow()

    // Shared process-wide background compression flows
    val videoQueue: StateFlow<List<VideoQueueItem>> = VideoBatchManager.queue
    val videoThumbnails: StateFlow<Map<String, Bitmap>> = VideoBatchManager.thumbnails
    val compressionPreset: StateFlow<VideoCompressionPreset> = VideoBatchManager.preset
    val keepOriginalAudio: StateFlow<Boolean> = VideoBatchManager.keepOriginalAudio
    val maxConcurrentCompressions: StateFlow<Int> = VideoBatchManager.maxConcurrent
    val isBatchCompressing: StateFlow<Boolean> = VideoBatchManager.isCompressing

    // PIN App Lock & Private Vault state
    private val _hasPin = MutableStateFlow(AppLockManager.hasPin(appContext))
    val hasPin: StateFlow<Boolean> = _hasPin.asStateFlow()

    private val _isLocked = MutableStateFlow(AppLockManager.isLockOnLaunch(appContext))
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private val _lockOnLaunch = MutableStateFlow(AppLockManager.isLockOnLaunch(appContext))
    val lockOnLaunch: StateFlow<Boolean> = _lockOnLaunch.asStateFlow()

    private val _lockOnDelete = MutableStateFlow(AppLockManager.isLockOnDelete(appContext))
    val lockOnDelete: StateFlow<Boolean> = _lockOnDelete.asStateFlow()

    private val _vaultFiles = MutableStateFlow<List<File>>(AppLockManager.listVaultFiles(appContext))
    val vaultFiles: StateFlow<List<File>> = _vaultFiles.asStateFlow()

    private val _manualOverrides = MutableStateFlow<Map<String, String>>(emptyMap())

    private var scanner: FileScanner? = null

    init {
        VideoBatchManager.isArabic = (_language.value == AppLanguage.AR)
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun toggleLanguage() {
        val next = if (_language.value == AppLanguage.AR) AppLanguage.EN else AppLanguage.AR
        _language.value = next
        VideoBatchManager.isArabic = (next == AppLanguage.AR)
    }

    fun toggleTheme() {
        _darkTheme.value = !_darkTheme.value
    }

    fun setKeepRule(rule: KeepRule) {
        _keepRule.value = rule
        recomputeDuplicates()
    }

    fun overrideDuplicateMaster(sha256: String, fileId: String) {
        _manualOverrides.value = _manualOverrides.value + (sha256 to fileId)
        recomputeDuplicates()
    }

    fun startQuickScan() {
        if (_scanState.value == ScanState.SCANNING) return
        val defaultRoots = listOf(
            File(externalRoot, "DCIM"),
            File(externalRoot, "Pictures"),
            File(externalRoot, "Movies"),
            File(externalRoot, "Download"),
            File(externalRoot, "Documents")
        )
        val exclusions = DefaultAndroidExclusions.items
        val engine = FileScanner(exclusions)
        scanner = engine
        _scanState.value = ScanState.SCANNING
        _statusMessage.value = null

        viewModelScope.launch {
            val exclSet = exclusions.map { it.lowercase() }.toSet()
            val directFiles = withContext(Dispatchers.IO) {
                engine.scan(defaultRoots) { progress ->
                    _scanProgress.value = progress
                }
            }

            if (_scanState.value == ScanState.CANCELLED) return@launch

            val mediaFiles = withContext(Dispatchers.IO) {
                MediaStoreScanner.queryMediaFiles(appContext, exclSet)
            }

            val mergedMap = LinkedHashMap<String, FileRecord>()
            directFiles.forEach { mergedMap[it.path] = it }
            mediaFiles.forEach { mergedMap.putIfAbsent(it.path, it) }
            val found = mergedMap.values.filter {
                it.category == FileCategory.IMAGES || it.category == FileCategory.VIDEOS
            }

            _scanProgress.value = _scanProgress.value.copy(
                scannedFiles = found.size,
                totalBytes = found.sumOf { it.sizeBytes },
                currentPath = ""
            )

            _files.value = found
            val dups = withContext(Dispatchers.IO) {
                val exact = Deduplicator.findDuplicates(found, _keepRule.value, null, _manualOverrides.value)
                val exactIds = exact.flatMap { listOf(it.keptFile.id) + it.candidates.map { c -> c.id } }.toSet()
                val similar = Deduplicator.findSimilarGroups(found, exactIds, _keepRule.value, null, _manualOverrides.value)
                exact + similar
            }
            _duplicates.value = dups

            val qReports = withContext(Dispatchers.IO) {
                val imgReports = found.filter { it.category == FileCategory.IMAGES }
                    .take(160)
                    .mapNotNull { ImageQualityAnalyzer.inspectAndroidImage(it) }
                val vidReports = found.filter { it.category == FileCategory.VIDEOS }
                    .take(90)
                    .mapNotNull { ImageQualityAnalyzer.inspectAndroidVideo(it) }
                imgReports + vidReports
            }
            _qualityReports.value = qReports
            _scanState.value = ScanState.COMPLETED

            // Preload video thumbnails cleanly
            VideoBatchManager.preloadThumbnails(
                appContext,
                found.filter { it.category == FileCategory.VIDEOS }.take(90)
            )

            if (found.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
                _statusMessage.value = if (_language.value == AppLanguage.AR) {
                    "لم يتم العثور على وسائط. فعّل صلاحية الملفات بالأعلى أولاً."
                } else {
                    "No media found. Grant storage access above first."
                }
            }
        }
    }

    private fun recomputeDuplicates() {
        val currentFiles = _files.value
        if (currentFiles.isEmpty()) return
        viewModelScope.launch {
            val dups = withContext(Dispatchers.IO) {
                val exact = Deduplicator.findDuplicates(currentFiles, _keepRule.value, null, _manualOverrides.value)
                val exactIds = exact.flatMap { listOf(it.keptFile.id) + it.candidates.map { c -> c.id } }.toSet()
                val similar = Deduplicator.findSimilarGroups(currentFiles, exactIds, _keepRule.value, null, _manualOverrides.value)
                exact + similar
            }
            _duplicates.value = dups
        }
    }

    fun moveFilesToTrash(records: List<FileRecord>) {
        if (records.isEmpty()) return
        viewModelScope.launch {
            val actions = records.map { rec ->
                PlannedAction(
                    id = "trash-${rec.id}",
                    actionType = ActionType.DELETE_DUPLICATE,
                    sourcePath = rec.path,
                    targetPath = null,
                    sizeBytes = rec.sizeBytes,
                    reason = "User cleanup",
                    deletionMode = DeletionMode.TRASH_BIN,
                    approved = true
                )
            }
            val logs = withContext(Dispatchers.IO) {
                ActionExecutor.execute(actions, trashFolder, dryRun = false)
            }
            val movedPaths = logs.filter { !it.status.startsWith("Failed") }.map { it.sourcePath }.toSet()
            if (movedPaths.isNotEmpty()) {
                _files.value = _files.value.filterNot { it.path in movedPaths }
                _qualityReports.value = _qualityReports.value.filterNot { it.file.path in movedPaths }
                _duplicates.value = _duplicates.value.mapNotNull { grp ->
                    val kept = grp.keptFile
                    if (kept.path in movedPaths) return@mapNotNull null
                    val remainingCands = grp.candidates.filterNot { it.path in movedPaths }
                    if (remainingCands.isEmpty()) null else grp.copy(candidates = remainingCands)
                }
                _statusMessage.value = if (_language.value == AppLanguage.AR) {
                    "تم نقل ${movedPaths.size} ملف إلى .MasarTrash"
                } else {
                    "Moved ${movedPaths.size} file(s) to .MasarTrash"
                }
            }
        }
    }

    // --- Batch Multi-Video & Folder Compression (backed by Foreground Service) ---

    fun setCompressionPreset(preset: VideoCompressionPreset) {
        VideoBatchManager.setPreset(preset)
    }

    fun setKeepOriginalAudio(keep: Boolean) {
        VideoBatchManager.setKeepOriginalAudio(keep)
    }

    fun setMaxConcurrentCompressions(count: Int) {
        VideoBatchManager.setMaxConcurrent(count)
    }

    fun addVideoUrisToQueue(uris: List<Uri>, folderName: String? = null) {
        VideoBatchManager.enqueueUris(appContext, uris, folderName)
    }

    fun addFolderTreeToQueue(treeUri: Uri, autoStart: Boolean = false) {
        VideoBatchManager.enqueueFolderTree(appContext, treeUri, autoStart)
    }

    fun addScannedVideoToQueue(record: FileRecord) {
        VideoBatchManager.enqueueFileRecords(
            appContext,
            listOf(record),
            folderName = File(record.path).parentFile?.name
        )
    }

    fun addScannedFolderVideosToQueue(folderPath: String, records: List<FileRecord>, autoStart: Boolean = false) {
        val folderName = File(folderPath).name.ifBlank { null }
        VideoBatchManager.enqueueFileRecords(appContext, records, folderName = folderName, autoStart = autoStart)
    }

    fun addScannedVideosBatch(
        records: List<FileRecord>,
        folderName: String? = null,
        autoStart: Boolean = false
    ) {
        VideoBatchManager.enqueueFileRecords(appContext, records, folderName = folderName, autoStart = autoStart)
    }

    fun removeQueueItem(itemId: String) {
        VideoBatchManager.removeQueueItem(itemId)
    }

    fun clearCompletedQueue() {
        VideoBatchManager.clearCompleted()
    }

    fun startBatchCompression() {
        VideoBatchManager.isArabic = (_language.value == AppLanguage.AR)
        VideoBatchManager.startCompressionService(appContext)
    }

    fun stopAllCompressions() {
        VideoBatchManager.stopAllFromUi(appContext)
    }

    // --- App PIN Lock & Private Vault ---

    fun savePin(pin: String): Boolean {
        val ok = AppLockManager.setPin(appContext, pin)
        _hasPin.value = AppLockManager.hasPin(appContext)
        return ok
    }

    fun disablePin() {
        AppLockManager.clearPin(appContext)
        _hasPin.value = false
        _lockOnLaunch.value = false
        _lockOnDelete.value = false
        _isLocked.value = false
    }

    fun unlockWithPin(pin: String): Boolean {
        val ok = AppLockManager.verifyPin(appContext, pin)
        if (ok) _isLocked.value = false
        return ok
    }

    fun verifyActionPin(pin: String): Boolean = AppLockManager.verifyPin(appContext, pin)

    fun lockNow() {
        if (_hasPin.value) _isLocked.value = true
    }

    fun toggleLockOnLaunch(enabled: Boolean) {
        AppLockManager.setLockOnLaunch(appContext, enabled)
        _lockOnLaunch.value = enabled
    }

    fun toggleLockOnDelete(enabled: Boolean) {
        AppLockManager.setLockOnDelete(appContext, enabled)
        _lockOnDelete.value = enabled
    }

    fun moveFileToVault(record: FileRecord): Boolean {
        val moved = AppLockManager.moveToVault(appContext, record.path) ?: return false
        _files.value = _files.value.filterNot { it.id == record.id }
        _qualityReports.value = _qualityReports.value.filterNot { it.file.id == record.id }
        _vaultFiles.value = AppLockManager.listVaultFiles(appContext)
        return moved.exists()
    }

    fun restoreFromVault(vaultFile: File) {
        val restoreDir = File(externalRoot, "Download/MasarRestored")
        val restored = AppLockManager.restoreFromVault(vaultFile, restoreDir)
        if (restored != null) {
            _vaultFiles.value = AppLockManager.listVaultFiles(appContext)
        }
    }
}
