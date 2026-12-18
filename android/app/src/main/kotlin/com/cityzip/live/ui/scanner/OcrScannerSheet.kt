package com.cityzip.live.ui.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cityzip.live.R
import com.cityzip.live.model.MetroSchematicStationDto
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

enum class OcrScanMode {
    BUS_ROUTE,
    METRO_STATION,
}

private sealed interface ScannerPhase {
    data class Scanning(val leadingCandidate: String? = null) : ScannerPhase
    data object ProcessingCapture : ScannerPhase
    data class Locked(val candidates: List<String>) : ScannerPhase
    data object NoMatch : ScannerPhase
}

internal data class StabilityDecision(
    val leadingCandidate: String?,
    val lockedCandidates: List<String>?,
)

/**
 * Tracks OCR candidates across consecutive frames so noisy single-frame reads
 * never rearrange the UI, and auto-locks once a candidate reaches consensus.
 */
internal class OcrStabilityTracker(
    private val windowSize: Int = 5,
    private val lockThreshold: Int = 3,
    private val maxEmptyFramesBeforeReset: Int = 5,
) {
    private val recentFrames = ArrayDeque<List<String>>()
    private var consecutiveEmptyFrames = 0

    fun recordFrame(candidates: List<String>): StabilityDecision {
        val distinct = candidates.distinct()
        if (distinct.isEmpty()) {
            consecutiveEmptyFrames++
            if (consecutiveEmptyFrames >= maxEmptyFramesBeforeReset) {
                recentFrames.clear()
                return StabilityDecision(leadingCandidate = null, lockedCandidates = null)
            }
            return StabilityDecision(leadingCandidate = currentLeader(), lockedCandidates = null)
        }

        consecutiveEmptyFrames = 0
        recentFrames.addLast(distinct)
        if (recentFrames.size > windowSize) {
            recentFrames.removeFirst()
        }

        val hitCounts = linkedMapOf<String, Int>()
        val weightedScores = linkedMapOf<String, Int>()
        for (frame in recentFrames) {
            frame.forEachIndexed { index, candidate ->
                hitCounts[candidate] = (hitCounts[candidate] ?: 0) + 1
                val rankBonus = if (index == 0) 2 else 1
                weightedScores[candidate] = (weightedScores[candidate] ?: 0) + rankBonus
            }
        }

        val ranked = hitCounts.keys.sortedWith(
            compareByDescending<String> { hitCounts[it] ?: 0 }
                .thenByDescending { weightedScores[it] ?: 0 }
        )

        val top = ranked.firstOrNull()
        val topHits = if (top != null) (hitCounts[top] ?: 0) else 0
        return if (top != null && topHits >= lockThreshold) {
            StabilityDecision(
                leadingCandidate = top,
                lockedCandidates = ranked.take(4),
            )
        } else {
            StabilityDecision(
                leadingCandidate = top,
                lockedCandidates = null,
            )
        }
    }

    fun reset() {
        recentFrames.clear()
        consecutiveEmptyFrames = 0
    }

    private fun currentLeader(): String? {
        if (recentFrames.isEmpty()) return null
        val counts = linkedMapOf<String, Int>()
        for (frame in recentFrames) {
            for (candidate in frame) {
                counts[candidate] = (counts[candidate] ?: 0) + 1
            }
        }
        return counts.maxByOrNull { it.value }?.key
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun OcrScannerDialog(
    mode: OcrScanMode,
    metroStations: List<MetroSchematicStationDto> = emptyList(),
    onResultSelected: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val stabilityTracker = remember(mode) {
        OcrStabilityTracker(
            windowSize = 5,
            lockThreshold = if (mode == OcrScanMode.METRO_STATION) 2 else 3,
        )
    }
    var phase by remember(mode) { mutableStateOf<ScannerPhase>(ScannerPhase.Scanning()) }
    var frozenBitmap by remember(mode) { mutableStateOf<Bitmap?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var previewBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var reticleBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }

    val latinRecognizer = remember {
        runCatching { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }.getOrNull()
    }
    val devanagariRecognizer = remember {
        runCatching { TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()) }.getOrNull()
    }
    DisposableEffect(Unit) {
        onDispose {
            latinRecognizer?.close()
            devanagariRecognizer?.close()
        }
    }

    fun resetToScanning() {
        stabilityTracker.reset()
        frozenBitmap = null
        phase = ScannerPhase.Scanning()
    }

    fun captureAndScan() {
        val pv = previewViewRef ?: return
        val fullBitmap = pv.bitmap ?: return
        frozenBitmap = fullBitmap
        phase = ScannerPhase.ProcessingCapture

        val cropped = cropBitmapToReticle(
            bitmap = fullBitmap,
            previewBounds = previewBounds,
            reticleBounds = reticleBounds,
        )
        val inputImage = InputImage.fromBitmap(cropped, 0)
        val latinTask = latinRecognizer?.process(inputImage)
        val devanagariTask = devanagariRecognizer?.process(inputImage)
        val tasks = listOfNotNull(latinTask, devanagariTask)
        if (tasks.isEmpty()) {
            phase = ScannerPhase.NoMatch
            return
        }

        Tasks.whenAllComplete(tasks)
            .addOnCompleteListener {
                val latinText = if (latinTask != null && latinTask.isSuccessful) latinTask.result.text else ""
                val devText = if (devanagariTask != null && devanagariTask.isSuccessful) devanagariTask.result.text else ""
                val combined = listOf(latinText, devText)
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                val matches = if (combined.isNotBlank()) {
                    extractOcrCandidates(
                        mode = mode,
                        rawText = combined,
                        metroStations = metroStations,
                        allowTextFallback = mode == OcrScanMode.METRO_STATION,
                    )
                } else {
                    emptyList()
                }
                ContextCompat.getMainExecutor(context).execute {
                    phase = if (matches.isNotEmpty()) {
                        ScannerPhase.Locked(matches)
                    } else {
                        ScannerPhase.NoMatch
                    }
                }
            }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black,
        ) {
            if (!hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(24.dp),
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.align(Alignment.TopEnd),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close),
                            tint = Color.White,
                        )
                    }
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp),
                        )
                        Text(
                            text = stringResource(R.string.scan_camera_permission_msg),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                        )
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text(stringResource(R.string.scan_grant_camera))
                        }
                    }
                }
            } else {
                val isAnalysisPaused = phase !is ScannerPhase.Scanning

                Box(modifier = Modifier.fillMaxSize()) {
                    OcrCameraPreview(
                        mode = mode,
                        metroStations = metroStations,
                        torchEnabled = torchEnabled,
                        isPaused = isAnalysisPaused,
                        latinRecognizer = latinRecognizer,
                        devanagariRecognizer = devanagariRecognizer,
                        onPreviewViewReady = { pv -> previewViewRef = pv },
                        onPreviewBoundsChanged = { bounds -> previewBounds = bounds },
                        onMatchesFound = { frameMatches ->
                            if (phase !is ScannerPhase.Scanning) return@OcrCameraPreview
                            val decision = stabilityTracker.recordFrame(frameMatches)
                            val locked = decision.lockedCandidates
                            if (locked != null) {
                                // Freeze the frame visually as soon as auto-lock triggers
                                frozenBitmap = previewViewRef?.bitmap
                                phase = ScannerPhase.Locked(locked)
                            } else {
                                phase = ScannerPhase.Scanning(decision.leadingCandidate)
                            }
                        },
                    )

                    // Frozen frame overlay when captured or auto-locked
                    frozenBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // Top bar with close + torch toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .safeDrawingPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f),
                        ) {
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.cd_close),
                                    tint = Color.White,
                                )
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f),
                        ) {
                            IconButton(onClick = { torchEnabled = !torchEnabled }) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                    contentDescription = stringResource(R.string.cd_toggle_flash),
                                    tint = if (torchEnabled) Color.Yellow else Color.White,
                                )
                            }
                        }
                    }

                    // Centered reticle + 1-line prompt
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.Black.copy(alpha = 0.65f),
                        ) {
                            Text(
                                text = stringResource(
                                    if (mode == OcrScanMode.BUS_ROUTE) {
                                        R.string.scan_prompt_bus_board
                                    } else {
                                        R.string.scan_prompt_metro_sign
                                    }
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(170.dp)
                                .onGloballyPositioned { coords ->
                                    reticleBounds = coords.boundsInWindow()
                                }
                                .clip(RoundedCornerShape(18.dp))
                                .border(
                                    width = 2.dp,
                                    color = if (phase is ScannerPhase.Locked) {
                                        Color(0xFF4CAF50)
                                    } else {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                )
                                .background(Color.White.copy(alpha = 0.04f)),
                        )
                    }

                    // Bottom card (completely static once locked or captured)
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(),
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .safeDrawingPadding()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            when (val current = phase) {
                                is ScannerPhase.Scanning -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = if (current.leadingCandidate != null) {
                                                    stringResource(
                                                        R.string.scan_hold_steady_candidate,
                                                        current.leadingCandidate,
                                                    )
                                                } else {
                                                    stringResource(R.string.scan_scanning_hint)
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        // Manual shutter button for instant point-and-shoot
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary,
                                            border = BorderStroke(3.dp, MaterialTheme.colorScheme.primaryContainer),
                                            modifier = Modifier
                                                .size(58.dp)
                                                .clip(CircleShape)
                                                .clickable { captureAndScan() },
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Filled.CameraAlt,
                                                    contentDescription = stringResource(R.string.cd_capture_scan),
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(26.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                ScannerPhase.ProcessingCapture -> {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            strokeWidth = 2.5.dp,
                                        )
                                        Text(
                                            text = stringResource(R.string.scan_processing_capture),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }

                                is ScannerPhase.Locked -> {
                                    val bestMatch = current.candidates.first()
                                    val runnersUp = current.candidates.drop(1).take(3)

                                    Text(
                                        text = stringResource(R.string.scan_best_match),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )

                                    Surface(
                                        onClick = { onResultSelected(bestMatch) },
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        border = BorderStroke(
                                            1.5.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = bestMatch,
                                                    style = MaterialTheme.typography.headlineSmall,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = stringResource(
                                                        if (mode == OcrScanMode.BUS_ROUTE) {
                                                            R.string.scan_tap_for_route_info
                                                        } else {
                                                            R.string.scan_tap_for_station
                                                        }
                                                    ),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }

                                    if (runnersUp.isNotEmpty()) {
                                        Text(
                                            text = stringResource(R.string.scan_other_matches),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            runnersUp.forEach { match ->
                                                Surface(
                                                    onClick = { onResultSelected(match) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                                ) {
                                                    Text(
                                                        text = match,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = { resetToScanning() },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.scan_retake))
                                    }
                                }

                                ScannerPhase.NoMatch -> {
                                    Text(
                                        text = stringResource(
                                            if (mode == OcrScanMode.BUS_ROUTE) {
                                                R.string.scan_no_route_found
                                            } else {
                                                R.string.scan_no_station_found
                                            }
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    OutlinedButton(
                                        onClick = { resetToScanning() },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(R.string.scan_retake))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun OcrCameraPreview(
    mode: OcrScanMode,
    metroStations: List<MetroSchematicStationDto>,
    torchEnabled: Boolean,
    isPaused: Boolean,
    latinRecognizer: com.google.mlkit.vision.text.TextRecognizer?,
    devanagariRecognizer: com.google.mlkit.vision.text.TextRecognizer?,
    onPreviewViewReady: (PreviewView) -> Unit,
    onPreviewBoundsChanged: (androidx.compose.ui.geometry.Rect) -> Unit,
    onMatchesFound: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val pausedState by rememberUpdatedState(isPaused)
    val onMatchesFoundState by rememberUpdatedState(onMatchesFound)

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    LaunchedEffect(previewView) {
        onPreviewViewReady(previewView)
    }

    LaunchedEffect(torchEnabled, boundCamera) {
        boundCamera?.cameraControl?.enableTorch(torchEnabled)
    }

    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var cameraProvider: ProcessCameraProvider? = null
        var lastAnalyzedMs = 0L

        val listener = Runnable {
            cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                val now = System.currentTimeMillis()
                val mediaImage = imageProxy.image
                if (pausedState || mediaImage == null || now - lastAnalyzedMs < 350L) {
                    imageProxy.close()
                    return@setAnalyzer
                }
                lastAnalyzedMs = now

                val rotation = imageProxy.imageInfo.rotationDegrees
                val uprightWidth = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
                val uprightHeight = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height

                val inputImage = InputImage.fromMediaImage(mediaImage, rotation)

                val latinTask = latinRecognizer?.process(inputImage)
                val devanagariTask = if (mode == OcrScanMode.METRO_STATION) {
                    devanagariRecognizer?.process(inputImage)
                } else {
                    null
                }

                val tasks = listOfNotNull(latinTask, devanagariTask)
                if (tasks.isEmpty()) {
                    imageProxy.close()
                    return@setAnalyzer
                }
                Tasks.whenAllComplete(tasks)
                    .addOnCompleteListener {
                        try {
                            if (pausedState) return@addOnCompleteListener
                            val latinText = if (latinTask != null && latinTask.isSuccessful) {
                                extractReticleText(latinTask.result, uprightWidth, uprightHeight)
                            } else {
                                ""
                            }
                            val devText = if (devanagariTask != null && devanagariTask.isSuccessful) {
                                extractReticleText(devanagariTask.result, uprightWidth, uprightHeight)
                            } else {
                                ""
                            }
                            val combined = listOf(latinText, devText)
                                .filter { it.isNotBlank() }
                                .joinToString("\n")
                            val matches = if (combined.isNotBlank()) {
                                extractOcrCandidates(
                                    mode = mode,
                                    rawText = combined,
                                    metroStations = metroStations,
                                    allowTextFallback = false,
                                )
                            } else {
                                emptyList()
                            }
                            ContextCompat.getMainExecutor(context).execute {
                                onMatchesFoundState(matches)
                            }
                        } finally {
                            imageProxy.close()
                        }
                    }
            }

            try {
                cameraProvider?.unbindAll()
                boundCamera = cameraProvider?.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis,
                )
            } catch (_: Exception) {
                // Camera binding failed (e.g. emulator without camera)
            }
        }

        cameraProviderFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            cameraProvider?.unbindAll()
            analysisExecutor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                onPreviewBoundsChanged(coords.boundsInWindow())
            },
    )
}

private fun extractReticleText(
    visionText: Text,
    uprightWidth: Int,
    uprightHeight: Int,
): String {
    if (uprightWidth <= 0 || uprightHeight <= 0) return visionText.text
    val minX = (uprightWidth * 0.08f).roundToInt()
    val maxX = (uprightWidth * 0.92f).roundToInt()
    val minY = (uprightHeight * 0.28f).roundToInt()
    val maxY = (uprightHeight * 0.72f).roundToInt()

    val reticleRect = Rect(minX, minY, maxX, maxY)
    val lines = visionText.textBlocks.flatMap { block ->
        block.lines.filter { line ->
            val box = line.boundingBox ?: return@filter true
            reticleRect.contains(box.centerX(), box.centerY())
        }.map { it.text }
    }
    return if (lines.isNotEmpty()) lines.joinToString("\n") else ""
}

private fun cropBitmapToReticle(
    bitmap: Bitmap,
    previewBounds: androidx.compose.ui.geometry.Rect?,
    reticleBounds: androidx.compose.ui.geometry.Rect?,
): Bitmap {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return bitmap

    val (leftFrac, topFrac, rightFrac, bottomFrac) = if (
        previewBounds != null &&
        reticleBounds != null &&
        previewBounds.width > 0f &&
        previewBounds.height > 0f
    ) {
        val l = ((reticleBounds.left - previewBounds.left) / previewBounds.width).coerceIn(0f, 0.9f)
        val t = ((reticleBounds.top - previewBounds.top) / previewBounds.height).coerceIn(0f, 0.9f)
        val r = ((reticleBounds.right - previewBounds.left) / previewBounds.width).coerceIn(l + 0.05f, 1f)
        val b = ((reticleBounds.bottom - previewBounds.top) / previewBounds.height).coerceIn(t + 0.05f, 1f)
        floatArrayOf(l, t, r, b)
    } else {
        floatArrayOf(0.08f, 0.30f, 0.92f, 0.70f)
    }

    val x = (leftFrac * w).roundToInt().coerceIn(0, w - 1)
    val y = (topFrac * h).roundToInt().coerceIn(0, h - 1)
    val cropW = ((rightFrac - leftFrac) * w).roundToInt().coerceIn(1, w - x)
    val cropH = ((bottomFrac - topFrac) * h).roundToInt().coerceIn(1, h - y)

    return Bitmap.createBitmap(bitmap, x, y, cropW, cropH)
}

private val BUS_ROUTE_REGEX = Regex(
    """\b(?:GL-?\d+[A-Z]{0,3}|OMS[+-]?|AC-?\d+[A-Z]{0,3}|RL-?\d+[A-Z]{0,3}|CBD-?\d+[A-Z]{0,2}|DW-?\d+[A-Z]{0,2}|TMS[+-]?|MC-?\d+[A-Z]{0,2}|STL-?\d+[A-Z]{0,2}|E-?\d+[A-Z]{0,2}|\d{1,3}[A-Z]{0,3})\b"""
)
private val PREFIXED_ROUTE_REGEX = Regex("""^(?:GL|OMS|AC|RL|CBD|DW|TMS|MC|STL|E-).*""")
private val UNIT_SUFFIX_REGEX = Regex("""^\d+(?:KM|MM|CM|KG|ML|HR|MIN|SEC|KV|KW)$""")

internal fun extractOcrCandidates(
    mode: OcrScanMode,
    rawText: String,
    metroStations: List<MetroSchematicStationDto>,
    allowTextFallback: Boolean = false,
): List<String> {
    val lines = rawText.lines()
        .map { it.trim() }
        .filter { it.length >= 2 }

    return when (mode) {
        OcrScanMode.BUS_ROUTE -> {
            val upper = rawText.uppercase(Locale.ROOT)
            val routeHits = BUS_ROUTE_REGEX.findAll(upper)
                .map { it.value }
                .filter { token ->
                    if (UNIT_SUFFIX_REGEX.matches(token)) return@filter false
                    val hasLetter = token.any { it.isLetter() }
                    val digitsOnly = token.all { it.isDigit() }
                    hasLetter || (digitsOnly && token.length in 2..3)
                }
                .distinct()
                .sortedByDescending { token -> scoreBusRouteCandidate(token) }
                .toList()
            if (routeHits.isNotEmpty()) {
                routeHits.take(4)
            } else if (allowTextFallback) {
                lines.filter { it.length in 4..28 }.distinct().take(2)
            } else {
                emptyList()
            }
        }

        OcrScanMode.METRO_STATION -> {
            val normalizedLines = lines.map { it.lowercase(Locale.ROOT) }
            val matchedStations = metroStations.filter { st ->
                val stName = st.name.lowercase(Locale.ROOT)
                val stCode = st.stationCode.lowercase(Locale.ROOT)
                normalizedLines.any { line ->
                    line.contains(stName) ||
                        (stName.length >= 5 && stName.contains(line) && line.length >= 5) ||
                        (stCode.isNotBlank() && line == stCode)
                }
            }.map { it.name }.distinct()

            if (matchedStations.isNotEmpty()) {
                matchedStations.take(4)
            } else if (allowTextFallback) {
                lines.filter { it.length in 4..28 }.distinct().take(2)
            } else {
                emptyList()
            }
        }
    }
}

private fun scoreBusRouteCandidate(token: String): Int {
    if (PREFIXED_ROUTE_REGEX.matches(token)) return 100
    val digits = token.takeWhile { it.isDigit() }
    val suffix = token.drop(digits.length)
    return when {
        digits.length == 3 && suffix.length <= 1 -> 80
        digits.length == 2 && suffix.length <= 1 -> 70
        digits.length in 2..3 && suffix.length == 2 -> 50
        else -> 30
    }
}
