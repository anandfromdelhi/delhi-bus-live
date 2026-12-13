package com.cityzip.live.ui.scanner

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale
import java.util.concurrent.Executors

enum class OcrScanMode {
    BUS_ROUTE,
    METRO_STATION,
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

    val detectedMatches = remember(mode) { mutableStateListOf<String>() }
    var torchEnabled by remember { mutableStateOf(false) }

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
                Box(modifier = Modifier.fillMaxSize()) {
                    OcrCameraPreview(
                        mode = mode,
                        metroStations = metroStations,
                        torchEnabled = torchEnabled,
                        onMatchesFound = { newMatches ->
                            for (m in newMatches) {
                                if (!detectedMatches.contains(m)) {
                                    detectedMatches.add(0, m)
                                    if (detectedMatches.size > 6) {
                                        detectedMatches.removeAt(detectedMatches.lastIndex)
                                    }
                                }
                            }
                        },
                    )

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
                                .clip(RoundedCornerShape(18.dp))
                                .border(
                                    width = 2.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                                    shape = RoundedCornerShape(18.dp),
                                )
                                .background(Color.White.copy(alpha = 0.04f)),
                        )
                    }

                    // Bottom match chips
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
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (detectedMatches.isEmpty()) {
                                    stringResource(R.string.scan_scanning_hint)
                                } else {
                                    stringResource(R.string.scan_detected_matches)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            if (detectedMatches.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    detectedMatches.forEach { match ->
                                        Surface(
                                            onClick = { onResultSelected(match) },
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            border = BorderStroke(
                                                1.dp,
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                            ),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.DocumentScanner,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = match,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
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
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun OcrCameraPreview(
    mode: OcrScanMode,
    metroStations: List<MetroSchematicStationDto>,
    torchEnabled: Boolean,
    onMatchesFound: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    val latinRecognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val devanagariRecognizer = remember {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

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
                if (mediaImage == null || now - lastAnalyzedMs < 350L) {
                    imageProxy.close()
                    return@setAnalyzer
                }
                lastAnalyzedMs = now

                val inputImage = InputImage.fromMediaImage(
                    mediaImage,
                    imageProxy.imageInfo.rotationDegrees,
                )

                val latinTask = latinRecognizer.process(inputImage)
                val devanagariTask = devanagariRecognizer.process(inputImage)

                Tasks.whenAllComplete(latinTask, devanagariTask)
                    .addOnCompleteListener {
                        try {
                            val latinText = if (latinTask.isSuccessful) latinTask.result.text else ""
                            val devText = if (devanagariTask.isSuccessful) devanagariTask.result.text else ""
                            val combined = listOf(latinText, devText)
                                .filter { it.isNotBlank() }
                                .joinToString("\n")
                            if (combined.isNotBlank()) {
                                val matches = extractOcrCandidates(mode, combined, metroStations)
                                if (matches.isNotEmpty()) {
                                    ContextCompat.getMainExecutor(context).execute {
                                        onMatchesFound(matches)
                                    }
                                }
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
            latinRecognizer.close()
            devanagariRecognizer.close()
            analysisExecutor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize(),
    )
}

private val BUS_ROUTE_REGEX = Regex("""\b(?:GL-?\d+[A-Z]{0,3}|OMS[+-]?|AC-?\d+[A-Z]{0,3}|RL-?\d+[A-Z]{0,3}|\d{1,3}[A-Z]{0,5})\b""")

internal fun extractOcrCandidates(
    mode: OcrScanMode,
    rawText: String,
    metroStations: List<MetroSchematicStationDto>,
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
                    // Ignore pure years or 1-digit noise unless it has letters
                    val hasLetter = token.any { it.isLetter() }
                    val digitsOnly = token.all { it.isDigit() }
                    hasLetter || (digitsOnly && token.length in 2..3)
                }
                .distinct()
                .toList()
            if (routeHits.isNotEmpty()) {
                routeHits.take(5)
            } else {
                // Fallback: short stop-board lines (Latin or Devanagari)
                lines.filter { it.length in 4..28 }.distinct().take(3)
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
            } else {
                lines.filter { it.length in 4..28 }.distinct().take(2)
            }
        }
    }
}
