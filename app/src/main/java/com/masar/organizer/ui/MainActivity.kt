package com.masar.organizer.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.masar.organizer.core.Classifier
import com.masar.organizer.core.DuplicateMatchKind
import com.masar.organizer.core.FileCategory
import com.masar.organizer.core.FileRecord
import com.masar.organizer.core.KeepRule
import com.masar.organizer.core.VideoCompressionPreset
import com.masar.organizer.core.VideoCompressor
import com.masar.organizer.core.VideoQueueStatus
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: OrganizerViewModel = viewModel()
            MasarAndroidApp(vm)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MasarAndroidApp(vm: OrganizerViewModel) {
    val lang by vm.language.collectAsState()
    val darkTheme by vm.darkTheme.collectAsState()
    val isLocked by vm.isLocked.collectAsState()
    val hasPin by vm.hasPin.collectAsState()

    val strings = if (lang == AppLanguage.AR) Translations.ar else Translations.en
    val layoutDir = if (lang == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr

    // Launch directly into Video Compressor (the core purpose) with 3 simple tabs
    var selectedTab by remember { mutableIntStateOf(0) }

    MasarTheme(darkTheme = darkTheme) {
        CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
            if (isLocked && hasPin) {
                LockGateScreen(vm, strings)
            } else {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = strings.appTitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            actions = {
                                if (hasPin) {
                                    IconButton(onClick = { vm.lockNow() }) {
                                        Icon(Icons.Default.Lock, contentDescription = "Lock")
                                    }
                                }
                                IconButton(onClick = { vm.toggleLanguage() }) {
                                    Icon(Icons.Default.Language, contentDescription = "Language")
                                }
                                IconButton(onClick = { vm.toggleTheme() }) {
                                    Icon(
                                        if (darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                        contentDescription = "Theme"
                                    )
                                }
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                icon = { Icon(Icons.Default.Movie, contentDescription = null) },
                                label = { Text(strings.tabCompress, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                icon = { Icon(Icons.Default.CheckCircle, contentDescription = null) },
                                label = { Text(strings.tabClean, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                icon = { Icon(Icons.Default.Lock, contentDescription = null) },
                                label = { Text(strings.tabLock, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .background(MaterialTheme.colorScheme.background)
                    ) {
                        when (selectedTab) {
                            0 -> VideoCompressorScreen(vm, strings)
                            1 -> CleanSortScreen(
                                vm = vm,
                                s = strings,
                                onCompressVideo = { rec ->
                                    vm.addScannedVideoToQueue(rec)
                                    selectedTab = 0
                                }
                            )
                            else -> AppLockVaultScreen(vm, strings)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LockGateScreen(vm: OrganizerViewModel, s: AppStrings) {
    var pinInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf(false) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text(s.lockScreenTitle, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = pinInput,
                onValueChange = {
                    pinInput = it.filter { ch -> ch.isDigit() }.take(8)
                    errorMsg = false
                },
                label = { Text(s.enterPinHint) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth()
            )
            if (errorMsg) {
                Spacer(Modifier.height(8.dp))
                Text(s.wrongPinError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    if (!vm.unlockWithPin(pinInput)) {
                        errorMsg = true
                        pinInput = ""
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.LockOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(s.unlockBtn)
            }
        }
    }
}

@Composable
private fun StoragePermissionBanner(s: AppStrings, onGrantedAction: (() -> Unit)? = null) {
    val context = LocalContext.current

    fun hasAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    var granted by remember { mutableStateOf(hasAccess()) }
    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = hasAccess()
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        granted = hasAccess()
        onGrantedAction?.invoke()
    }

    if (granted) return

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(s.grantPermissionTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(s.grantPermissionDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val appIntent = Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        runCatching { context.startActivity(appIntent) }
                            .onFailure {
                                runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                            }
                    } else {
                        mediaPermLauncher.launch(
                            arrayOf(
                                Manifest.permission.READ_EXTERNAL_STORAGE,
                                Manifest.permission.WRITE_EXTERNAL_STORAGE
                            )
                        )
                    }
                }) {
                    Text(s.grantPermissionBtn, maxLines = 1)
                }
                OutlinedButton(onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaPermLauncher.launch(
                            arrayOf(
                                Manifest.permission.READ_MEDIA_IMAGES,
                                Manifest.permission.READ_MEDIA_VIDEO
                            )
                        )
                    } else {
                        mediaPermLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
                    }
                }) {
                    Text(s.grantMediaBtn, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun MediaThumbnailBox(
    file: FileRecord?,
    uriKey: String?,
    videoThumbnails: Map<String, Bitmap>,
    sizeDp: Dp = 64.dp
) {
    val resolvedUriKey = uriKey ?: file?.let { Uri.fromFile(File(it.path)).toString() }
    val vidBmp = resolvedUriKey?.let { videoThumbnails[it] }
    val imgBmp = remember(file?.path, file?.category) {
        if (file != null && file.category == FileCategory.IMAGES) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 6 }
                BitmapFactory.decodeFile(file.path, opts)
            }.getOrNull()
        } else null
    }

    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape),
        contentAlignment = Alignment.Center
    ) {
        when {
            vidBmp != null -> {
                Image(
                    bitmap = vidBmp.asImageBitmap(),
                    contentDescription = file?.name ?: "Video",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            imgBmp != null -> {
                Image(
                    bitmap = imgBmp.asImageBitmap(),
                    contentDescription = file?.name ?: "Image",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                val icon = when (file?.category) {
                    FileCategory.VIDEOS -> Icons.Default.Movie
                    FileCategory.IMAGES -> Icons.Default.Image
                    FileCategory.AUDIO -> Icons.Default.MusicNote
                    FileCategory.DOCUMENTS -> Icons.Default.Description
                    else -> Icons.Default.Folder
                }
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

@Composable
private fun VideoCompressorScreen(vm: OrganizerViewModel, s: AppStrings) {
    val context = LocalContext.current
    val lang by vm.language.collectAsState()
    val files by vm.files.collectAsState()
    val scanState by vm.scanState.collectAsState()
    val queue by vm.videoQueue.collectAsState()
    val videoThumbs by vm.videoThumbnails.collectAsState()
    val preset by vm.compressionPreset.collectAsState()
    val keepOriginalAudio by vm.keepOriginalAudio.collectAsState()
    val maxConcurrent by vm.maxConcurrentCompressions.collectAsState()
    val isBatchCompressing by vm.isBatchCompressing.collectAsState()

    val scannedVideos = remember(files) { files.filter { it.category == FileCategory.VIDEOS } }
    val scannedVideoFolders = remember(scannedVideos) {
        scannedVideos.groupBy { File(it.path).parent ?: "/" }
            .entries
            .sortedByDescending { it.value.size }
    }

    val multiVideoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            vm.addVideoUrisToQueue(uris)
        }
    }

    val folderVideoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            vm.addFolderTreeToQueue(treeUri, autoStart = false)
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        vm.startBatchCompression()
    }

    fun launchBackgroundCompression() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotif = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasNotif) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        vm.startBatchCompression()
    }

    val completedCount = queue.count { it.status == VideoQueueStatus.COMPLETED }
    val queuedOrActiveCount = queue.count { it.status == VideoQueueStatus.QUEUED || it.status == VideoQueueStatus.COMPRESSING }
    val totalOrigBytes = queue.sumOf { it.originalBytes }
    val totalCompBytes = queue.sumOf { it.result?.compressedBytes ?: 0L }
    val completedOrigBytes = queue.filter { it.result != null }.sumOf { it.originalBytes }
    val totalSavedPct = if (completedOrigBytes > 0L) {
        (((completedOrigBytes - totalCompBytes).toDouble() / completedOrigBytes.toDouble()) * 100.0).toInt().coerceIn(0, 99)
    } else 0

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            StoragePermissionBanner(s)
        }

        // Direct Pickers: Multiple Videos or Entire Folder
        item {
            Text(s.compressTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { multiVideoPicker.launch("video/*") },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s.pickVideoBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { runCatching { folderVideoPicker.launch(null) } },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s.pickFolderBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Compact Settings Card
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s.presetLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(VideoCompressionPreset.entries) { p ->
                            FilterChip(
                                selected = preset == p,
                                onClick = { if (!isBatchCompressing) vm.setCompressionPreset(p) },
                                label = { Text(if (lang == AppLanguage.AR) p.labelAr else p.labelEn) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.keepAudioLabel, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(
                            checked = keepOriginalAudio,
                            onCheckedChange = { if (!isBatchCompressing) vm.setKeepOriginalAudio(it) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.concurrencyLabel, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1, 2, 3).forEach { workers ->
                                FilterChip(
                                    selected = maxConcurrent == workers,
                                    onClick = { vm.setMaxConcurrentCompressions(workers) },
                                    label = { Text("$workers ${s.concurrentWorkersHint}") }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Background Status Banner when active
        if (isBatchCompressing) {
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = s.backgroundActiveBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Primary Action & Queue Summary
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${s.batchQueueTitle} (${queue.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (completedCount > 0) {
                            Text(
                                text = "$completedCount/${queue.size} · ${s.savedLabel} $totalSavedPct%",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (queue.isNotEmpty()) {
                        Text(
                            text = "${s.originalSizeLabel}: ${Classifier.formatBytes(totalOrigBytes)}" +
                                if (totalCompBytes > 0L) " → ${s.compressedSizeLabel}: ${Classifier.formatBytes(totalCompBytes)}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = s.backgroundNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (isBatchCompressing) {
                            OutlinedButton(
                                onClick = { vm.stopAllCompressions() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(s.stopAllBtn)
                            }
                        } else {
                            Button(
                                onClick = { launchBackgroundCompression() },
                                enabled = queue.isNotEmpty(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("${s.startCompressBtn} (${if (queuedOrActiveCount > 0) queuedOrActiveCount else queue.size})")
                            }
                        }
                        if (queue.any { it.status == VideoQueueStatus.COMPLETED || it.status == VideoQueueStatus.FAILED || it.status == VideoQueueStatus.CANCELLED }) {
                            OutlinedButton(onClick = { vm.clearCompletedQueue() }) {
                                Text(s.clearCompletedBtn)
                            }
                        }
                    }
                }
            }
        }

        if (queue.isEmpty()) {
            item {
                Text(
                    text = s.emptyCompressQueueHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(queue, key = { it.id }) { item ->
                val statusLabel = when (item.status) {
                    VideoQueueStatus.QUEUED -> s.queuedLabel
                    VideoQueueStatus.COMPRESSING -> "${s.compressingLabel} ${item.progressPct}%"
                    VideoQueueStatus.COMPLETED -> if (item.result?.noGain == true) {
                        s.alreadyOptimizedNote
                    } else {
                        "${s.completedLabel} · -${item.result?.savedPercent ?: 0}%"
                    }
                    VideoQueueStatus.FAILED -> "${s.failedLabel}: ${item.errorMessage.orEmpty()}"
                    VideoQueueStatus.CANCELLED -> s.cancelledLabel
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (item.status == VideoQueueStatus.COMPLETED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            RoundedCornerShape(12.dp)
                        )
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MediaThumbnailBox(
                                file = null,
                                uriKey = item.uri.toString(),
                                videoThumbnails = videoThumbs,
                                sizeDp = 68.dp
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val metaLine = buildString {
                                    append(Classifier.formatBytes(item.originalBytes))
                                    if (item.durationMs > 0L) append(" · ${VideoCompressor.formatDuration(item.durationMs)}")
                                    if (item.width > 0 && item.height > 0) append(" · ${item.width}x${item.height}")
                                }
                                Text(metaLine, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                                val folderTag = item.folderName?.let { "$it · " } ?: ""
                                val audioTag = if (keepOriginalAudio) s.audioPreservedBadge else ""
                                if (folderTag.isNotEmpty() || audioTag.isNotEmpty()) {
                                    Text(
                                        text = "$folderTag$audioTag",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (item.status) {
                                        VideoQueueStatus.COMPLETED, VideoQueueStatus.COMPRESSING -> MaterialTheme.colorScheme.primary
                                        VideoQueueStatus.FAILED -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            IconButton(onClick = { vm.removeQueueItem(item.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove")
                            }
                        }

                        if (item.status == VideoQueueStatus.COMPRESSING) {
                            LinearProgressIndicator(
                                progress = { item.progressPct / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        item.result?.takeIf { !it.noGain }?.let { res ->
                            Text(
                                text = "${Classifier.formatBytes(res.originalBytes)} → ${Classifier.formatBytes(res.compressedBytes)} · ${s.outputSavedAt} ${res.outputPath}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // Quick Button to Discover Device Videos if not loaded yet
        if (scannedVideos.isEmpty()) {
            item {
                OutlinedButton(
                    onClick = { vm.startQuickScan() },
                    enabled = scanState != ScanState.SCANNING,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (scanState == ScanState.SCANNING) s.scanningNow else s.discoverPhoneVideosBtn)
                }
            }
        }

        if (scannedVideoFolders.isNotEmpty()) {
            item {
                Text(s.scannedFoldersWithVideos, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            items(scannedVideoFolders, key = { it.key }) { entry ->
                val folderPath = entry.key
                val folderVideos = entry.value
                val folderSize = folderVideos.sumOf { it.sizeBytes }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(File(folderPath).name.ifEmpty { folderPath }, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${folderVideos.size} · ${Classifier.formatBytes(folderSize)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { vm.addScannedFolderVideosToQueue(folderPath, folderVideos, autoStart = false) }) {
                            Text(s.compressFolderAction)
                        }
                    }
                }
            }
        }

        if (scannedVideos.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(s.selectFromScanned, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { vm.addScannedVideosBatch(scannedVideos) }) {
                        Text("${s.addAllScannedBtn} (${scannedVideos.size})")
                    }
                }
            }
            items(scannedVideos, key = { it.id }) { vid ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                        .clickable { vm.addScannedVideoToQueue(vid) }
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MediaThumbnailBox(file = vid, uriKey = null, videoThumbnails = videoThumbs, sizeDp = 54.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vid.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(vid.path, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            text = Classifier.formatBytes(vid.sizeBytes),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

private enum class DupFilterType { ALL, EXACT, SIMILAR, IMAGES, VIDEOS }
private enum class DupSortOrder { SAVINGS, LARGEST, SIMILARITY }
private enum class QualityMediaFilter { ALL, IMAGES, VIDEOS }
private enum class QualitySortOrder { WEAKEST, LOWEST_RES, SMALLEST, LARGEST }

@Composable
private fun CleanSortScreen(
    vm: OrganizerViewModel,
    s: AppStrings,
    onCompressVideo: (FileRecord) -> Unit
) {
    val scanState by vm.scanState.collectAsState()
    val files by vm.files.collectAsState()
    val duplicates by vm.duplicates.collectAsState()
    val qualityReports by vm.qualityReports.collectAsState()
    val statusMsg by vm.statusMessage.collectAsState()
    val lockOnDelete by vm.lockOnDelete.collectAsState()

    var subTab by remember { mutableIntStateOf(0) }
    var pendingDeleteRecords by remember { mutableStateOf<List<FileRecord>>(emptyList()) }
    var confirmPin by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    val reclaimableBytes = remember(duplicates, qualityReports) {
        duplicates.sumOf { g -> g.candidates.sumOf { it.sizeBytes } } +
            qualityReports.filter { it.isFlagged }.sumOf { it.file.sizeBytes }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StoragePermissionBanner(s, onGrantedAction = { vm.startQuickScan() })

        // Quick Scan Action Header
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.startQuickScan() },
                    enabled = scanState != ScanState.SCANNING,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (scanState == ScanState.SCANNING) s.scanningNow else s.quickScanBtn)
                }

                if (scanState == ScanState.SCANNING) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (files.isNotEmpty()) {
                    Text(
                        text = "${s.scanSummaryPrefix}: ${files.size} · ${s.reclaimableLabel}: ${Classifier.formatBytes(reclaimableBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        if (statusMsg != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = statusMsg.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { vm.clearStatusMessage() }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // 2 Sub-tabs: Duplicates/Similar vs Low Quality
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                label = { Text("${s.subDuplicates} (${duplicates.size})") }
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                label = { Text("${s.subQuality} (${qualityReports.count { it.isFlagged }})") }
            )
        }

        if (files.isEmpty() && scanState == ScanState.IDLE) {
            Text(
                text = s.runQuickScanHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (subTab == 0) {
                    DuplicatesPane(
                        vm = vm,
                        s = s,
                        onRequestTrash = { records ->
                            confirmPin = ""
                            pinError = false
                            pendingDeleteRecords = records
                        }
                    )
                } else {
                    QualityPane(
                        vm = vm,
                        s = s,
                        onCompressVideo = onCompressVideo,
                        onRequestTrash = { records ->
                            confirmPin = ""
                            pinError = false
                            pendingDeleteRecords = records
                        }
                    )
                }
            }
        }
    }

    if (pendingDeleteRecords.isNotEmpty()) {
        val totalSize = pendingDeleteRecords.sumOf { it.sizeBytes }
        AlertDialog(
            onDismissRequest = { pendingDeleteRecords = emptyList() },
            icon = { Icon(Icons.Default.Warning, contentDescription = null) },
            title = { Text(s.confirmDeleteTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${s.confirmDeleteMsg}\n${pendingDeleteRecords.size} · ${Classifier.formatBytes(totalSize)}")
                    if (lockOnDelete) {
                        OutlinedTextField(
                            value = confirmPin,
                            onValueChange = {
                                confirmPin = it.filter { ch -> ch.isDigit() }.take(8)
                                pinError = false
                            },
                            label = { Text(s.enterPinHint) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (pinError) {
                            Text(s.wrongPinError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (lockOnDelete && !vm.verifyActionPin(confirmPin)) {
                            pinError = true
                            return@Button
                        }
                        val target = pendingDeleteRecords
                        pendingDeleteRecords = emptyList()
                        vm.moveFilesToTrash(target)
                    }
                ) {
                    Text(s.confirmBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRecords = emptyList() }) {
                    Text(s.cancelBtn)
                }
            }
        )
    }
}

@Composable
private fun ColumnScope.DuplicatesPane(
    vm: OrganizerViewModel,
    s: AppStrings,
    onRequestTrash: (List<FileRecord>) -> Unit
) {
    val groups by vm.duplicates.collectAsState()
    val keepRule by vm.keepRule.collectAsState()
    val videoThumbs by vm.videoThumbnails.collectAsState()

    var filterType by remember { mutableStateOf(DupFilterType.ALL) }
    var sortOrder by remember { mutableStateOf(DupSortOrder.SAVINGS) }

    val filteredSorted = remember(groups, filterType, sortOrder) {
        val filtered = groups.filter { grp ->
            when (filterType) {
                DupFilterType.ALL -> true
                DupFilterType.EXACT -> grp.matchKind == DuplicateMatchKind.EXACT_SHA256
                DupFilterType.SIMILAR -> grp.matchKind != DuplicateMatchKind.EXACT_SHA256
                DupFilterType.IMAGES -> grp.keptFile.category == FileCategory.IMAGES
                DupFilterType.VIDEOS -> grp.keptFile.category == FileCategory.VIDEOS
            }
        }
        when (sortOrder) {
            DupSortOrder.SAVINGS -> filtered.sortedByDescending { g -> g.candidates.sumOf { it.sizeBytes } }
            DupSortOrder.LARGEST -> filtered.sortedByDescending { it.sizeBytes }
            DupSortOrder.SIMILARITY -> filtered.sortedByDescending { it.similarityPercent }
        }
    }

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterChip(
                selected = filterType == DupFilterType.ALL,
                onClick = { filterType = DupFilterType.ALL },
                label = { Text("${s.filterAll} (${groups.size})") }
            )
        }
        item {
            FilterChip(
                selected = filterType == DupFilterType.EXACT,
                onClick = { filterType = DupFilterType.EXACT },
                label = { Text("${s.filterExactOnly} (${groups.count { it.matchKind == DuplicateMatchKind.EXACT_SHA256 }})") }
            )
        }
        item {
            FilterChip(
                selected = filterType == DupFilterType.SIMILAR,
                onClick = { filterType = DupFilterType.SIMILAR },
                label = { Text("${s.filterSimilarOnly} (${groups.count { it.matchKind != DuplicateMatchKind.EXACT_SHA256 }})") }
            )
        }
        item {
            FilterChip(
                selected = filterType == DupFilterType.IMAGES,
                onClick = { filterType = DupFilterType.IMAGES },
                label = { Text(s.filterImagesOnly) }
            )
        }
        item {
            FilterChip(
                selected = filterType == DupFilterType.VIDEOS,
                onClick = { filterType = DupFilterType.VIDEOS },
                label = { Text(s.filterVideosOnly) }
            )
        }
    }

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterChip(
                selected = sortOrder == DupSortOrder.SAVINGS,
                onClick = { sortOrder = DupSortOrder.SAVINGS },
                label = { Text(s.sortMostSavings) }
            )
        }
        item {
            FilterChip(
                selected = sortOrder == DupSortOrder.LARGEST,
                onClick = { sortOrder = DupSortOrder.LARGEST },
                label = { Text(s.sortLargest) }
            )
        }
        item {
            FilterChip(
                selected = sortOrder == DupSortOrder.SIMILARITY,
                onClick = { sortOrder = DupSortOrder.SIMILARITY },
                label = { Text(s.sortHighestSim) }
            )
        }
        items(KeepRule.entries) { rule ->
            FilterChip(
                selected = keepRule == rule,
                onClick = { vm.setKeepRule(rule) },
                label = { Text(rule.name) }
            )
        }
    }

    if (filteredSorted.isEmpty()) {
        Text(s.emptyDuplicatesHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }

    LazyColumn(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(filteredSorted, key = { it.sha256 }) { grp ->
            val badgeText = if (grp.matchKind == DuplicateMatchKind.EXACT_SHA256) {
                "${s.exactMatchBadge} · ${grp.similarityPercent}%"
            } else {
                "${s.similarityBadge} · ${grp.similarityPercent}%"
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TextButton(onClick = { onRequestTrash(grp.candidates) }) {
                            Text("${s.cleanAllDupsBtn} (${Classifier.formatBytes(grp.candidates.sumOf { it.sizeBytes })})")
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MediaThumbnailBox(file = grp.keptFile, uriKey = null, videoThumbnails = videoThumbs, sizeDp = 56.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${s.masterCopy}: ${grp.keptFile.name}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${Classifier.formatBytes(grp.keptFile.sizeBytes)} · ${grp.keptFile.path}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider()

                    grp.candidates.forEach { cand ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MediaThumbnailBox(file = cand, uriKey = null, videoThumbnails = videoThumbs, sizeDp = 52.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${s.duplicateCandidate}: ${cand.name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${Classifier.formatBytes(cand.sizeBytes)} · ${cand.path}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                TextButton(onClick = { vm.overrideDuplicateMaster(grp.sha256, cand.id) }) {
                                    Text(s.keepThisCopy, maxLines = 1)
                                }
                                TextButton(onClick = { onRequestTrash(listOf(cand)) }) {
                                    Text(s.moveToTrashBtn, maxLines = 1, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.QualityPane(
    vm: OrganizerViewModel,
    s: AppStrings,
    onCompressVideo: (FileRecord) -> Unit,
    onRequestTrash: (List<FileRecord>) -> Unit
) {
    val reports by vm.qualityReports.collectAsState()
    val videoThumbs by vm.videoThumbnails.collectAsState()
    var flaggedOnly by remember { mutableStateOf(true) }
    var mediaFilter by remember { mutableStateOf(QualityMediaFilter.ALL) }
    var sortOrder by remember { mutableStateOf(QualitySortOrder.WEAKEST) }

    val visible = remember(reports, flaggedOnly, mediaFilter, sortOrder) {
        val filtered = reports.filter { rep ->
            val passFlag = if (flaggedOnly) rep.isFlagged else true
            val passType = when (mediaFilter) {
                QualityMediaFilter.ALL -> true
                QualityMediaFilter.IMAGES -> rep.mediaType == FileCategory.IMAGES
                QualityMediaFilter.VIDEOS -> rep.mediaType == FileCategory.VIDEOS
            }
            passFlag && passType
        }
        when (sortOrder) {
            QualitySortOrder.WEAKEST -> filtered.sortedBy { it.sharpnessScore }
            QualitySortOrder.LOWEST_RES -> filtered.sortedBy { it.width.toLong() * it.height.toLong() }
            QualitySortOrder.SMALLEST -> filtered.sortedBy { it.file.sizeBytes }
            QualitySortOrder.LARGEST -> filtered.sortedByDescending { it.file.sizeBytes }
        }
    }

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterChip(
                selected = flaggedOnly,
                onClick = { flaggedOnly = true },
                label = { Text("${s.flaggedOnly} (${reports.count { it.isFlagged }})") }
            )
        }
        item {
            FilterChip(
                selected = !flaggedOnly,
                onClick = { flaggedOnly = false },
                label = { Text("${s.allMedia} (${reports.size})") }
            )
        }
        item {
            FilterChip(
                selected = mediaFilter == QualityMediaFilter.ALL,
                onClick = { mediaFilter = QualityMediaFilter.ALL },
                label = { Text(s.filterAll) }
            )
        }
        item {
            FilterChip(
                selected = mediaFilter == QualityMediaFilter.IMAGES,
                onClick = { mediaFilter = QualityMediaFilter.IMAGES },
                label = { Text("${s.filterImagesOnly} (${reports.count { it.mediaType == FileCategory.IMAGES }})") }
            )
        }
        item {
            FilterChip(
                selected = mediaFilter == QualityMediaFilter.VIDEOS,
                onClick = { mediaFilter = QualityMediaFilter.VIDEOS },
                label = { Text("${s.filterVideosOnly} (${reports.count { it.mediaType == FileCategory.VIDEOS }})") }
            )
        }
    }

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterChip(
                selected = sortOrder == QualitySortOrder.WEAKEST,
                onClick = { sortOrder = QualitySortOrder.WEAKEST },
                label = { Text(s.sortWeakest) }
            )
        }
        item {
            FilterChip(
                selected = sortOrder == QualitySortOrder.LOWEST_RES,
                onClick = { sortOrder = QualitySortOrder.LOWEST_RES },
                label = { Text(s.sortLowestRes) }
            )
        }
        item {
            FilterChip(
                selected = sortOrder == QualitySortOrder.SMALLEST,
                onClick = { sortOrder = QualitySortOrder.SMALLEST },
                label = { Text(s.sortSmallest) }
            )
        }
        item {
            FilterChip(
                selected = sortOrder == QualitySortOrder.LARGEST,
                onClick = { sortOrder = QualitySortOrder.LARGEST },
                label = { Text(s.sortLargest) }
            )
        }
    }

    if (visible.isEmpty()) {
        Text(s.emptyQualityHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }

    LazyColumn(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(visible, key = { it.file.id }) { rep ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            ) {
                Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MediaThumbnailBox(file = rep.file, uriKey = null, videoThumbnails = videoThumbs, sizeDp = 72.dp)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(rep.file.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val extraVideo = if (rep.mediaType == FileCategory.VIDEOS) {
                            " · ${rep.bitrateKbps} kbps · ${VideoCompressor.formatDuration(rep.durationMs)}"
                        } else ""
                        Text(
                            text = "${rep.width}x${rep.height} · ${s.sharpnessLabel}: ${rep.sharpnessScore} · ${Classifier.formatBytes(rep.file.sizeBytes)}$extraVideo",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace
                        )
                        if (rep.reasons.isNotEmpty()) {
                            Text(
                                text = rep.reasons.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (rep.mediaType == FileCategory.VIDEOS) {
                                TextButton(onClick = { onCompressVideo(rep.file) }) {
                                    Text(s.tabCompress)
                                }
                            }
                            TextButton(onClick = { vm.moveFileToVault(rep.file) }) {
                                Text(s.moveToVaultBtn)
                            }
                            TextButton(onClick = { onRequestTrash(listOf(rep.file)) }) {
                                Text(s.moveToTrashBtn, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppLockVaultScreen(vm: OrganizerViewModel, s: AppStrings) {
    val hasPin by vm.hasPin.collectAsState()
    val lockOnLaunch by vm.lockOnLaunch.collectAsState()
    val lockOnDelete by vm.lockOnDelete.collectAsState()
    val vaultFiles by vm.vaultFiles.collectAsState()

    var pinDraft by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s.setPinTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = pinDraft,
                        onValueChange = { pinDraft = it.filter { ch -> ch.isDigit() }.take(8) },
                        label = { Text(s.newPinHint) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (vm.savePin(pinDraft)) pinDraft = ""
                            },
                            enabled = pinDraft.length >= 4
                        ) {
                            Text(s.savePinBtn)
                        }
                        if (hasPin) {
                            OutlinedButton(onClick = { vm.disablePin() }) {
                                Text(s.disablePinBtn)
                            }
                            OutlinedButton(onClick = { vm.lockNow() }) {
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(s.lockNowBtn)
                            }
                        }
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.lockOnLaunchLabel, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(
                            checked = lockOnLaunch,
                            enabled = hasPin,
                            onCheckedChange = { vm.toggleLockOnLaunch(it) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.lockOnDeleteLabel, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(
                            checked = lockOnDelete,
                            enabled = hasPin,
                            onCheckedChange = { vm.toggleLockOnDelete(it) }
                        )
                    }
                }
            }
        }

        item {
            Text(s.vaultTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(s.vaultDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (vaultFiles.isEmpty()) {
            item {
                Text(s.emptyVaultHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(vaultFiles, key = { it.path }) { vFile ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vFile.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(Classifier.formatBytes(vFile.length()), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                        }
                        TextButton(onClick = { vm.restoreFromVault(vFile) }) {
                            Text(s.restoreBtn)
                        }
                    }
                }
            }
        }
    }
}
