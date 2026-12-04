package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.domain.model.DocumentQualityMetrics
import com.example.domain.model.DocumentSourceType
import com.example.domain.model.PipelineStage
import com.example.domain.model.ProcessingProgress
import com.example.engine.enhancement.ImageEnhancementEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.math.roundToInt

@Composable
fun ScanDocumentScreen(
    progress: ProcessingProgress,
    onBitmapCaptured: (Bitmap, String) -> Unit,
    onGalleryFallback: () -> Unit,
    onCancelProcessing: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var flashEnabled by remember { mutableStateOf(false) }
    var captureError by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
    }

    val isBusy = progress.stage != PipelineStage.IDLE &&
        progress.stage != PipelineStage.COMPLETED &&
        progress.stage != PipelineStage.CANCELLED &&
        progress.stage != PipelineStage.ERROR

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Scan Document", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Align document inside the frame. Auto-deskew, shadow removal, and deblurring run automatically before OCR.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (isBusy) {
            PipelineProgressBanner(progress = progress, onCancel = onCancelProcessing)
        }

        if (!hasCameraPermission) {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("Camera Permission Needed", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Grant camera access to scan documents, handwritten notes, or book pages directly.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.testTag("grant_camera_permission_button")
                    ) {
                        Text("Allow Camera")
                    }
                    OutlinedButton(onClick = onGalleryFallback) {
                        Text("Pick Photo Instead")
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.Black)
            ) {
                val previewView = remember { PreviewView(context) }
                DisposableEffect(lifecycleOwner, flashEnabled) {
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                    val executor = ContextCompat.getMainExecutor(context)
                    var cameraProvider: ProcessCameraProvider? = null
                    cameraProviderFuture.addListener({
                        runCatching {
                            cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().apply {
                                surfaceProvider = previewView.surfaceProvider
                            }
                            imageCapture.flashMode = if (flashEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
                            cameraProvider?.unbindAll()
                            cameraProvider?.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                imageCapture
                            )
                        }.onFailure { err ->
                            captureError = err.localizedMessage
                        }
                    }, executor)

                    onDispose {
                        cameraProvider?.unbindAll()
                    }
                }

                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                // Viewfinder corner framing overlay
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                        .border(2.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                )

                IconButton(
                    onClick = { flashEnabled = !flashEnabled },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .testTag("toggle_flash_button")
                ) {
                    Icon(
                        if (flashEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                        contentDescription = "Toggle flash",
                        tint = Color.White
                    )
                }

                Button(
                    onClick = {
                        captureError = null
                        imageCapture.takePicture(
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    val bmp = imageProxyToBitmap(image)
                                    image.close()
                                    if (bmp != null) {
                                        onBitmapCaptured(bmp, "Scan_${System.currentTimeMillis() % 10000}")
                                    } else {
                                        captureError = "Could not decode captured frame."
                                    }
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    captureError = exception.localizedMessage
                                }
                            }
                        )
                    },
                    enabled = !isBusy,
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 20.dp)
                        .height(56.dp)
                        .testTag("capture_scan_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Capture & Run Smart OCR")
                }
            }
        }

        if (captureError != null) {
            Text(captureError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun ImportPdfScreen(
    progress: ProcessingProgress,
    onPdfSelected: (Uri, String) -> Unit,
    onCancelProcessing: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedPdfName by remember { mutableStateOf<String?>(null) }
    var selectedPdfUri by remember { mutableStateOf<Uri?>(null) }

    val pdfPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedPdfUri = uri
            selectedPdfName = queryFileName(context, uri) ?: "Imported_PDF"
        }
    }

    val isBusy = progress.stage != PipelineStage.IDLE &&
        progress.stage != PipelineStage.COMPLETED &&
        progress.stage != PipelineStage.CANCELLED &&
        progress.stage != PipelineStage.ERROR

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Import PDF", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Supports selectable-text PDFs, scanned image PDFs, multi-column layouts, and Hindi/English documents with page-by-page processing.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        ElevatedCard(
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = selectedPdfName ?: "No PDF selected yet",
                    style = MaterialTheme.typography.titleMedium
                )
                FilledTonalButton(
                    onClick = { pdfPicker.launch(arrayOf("application/pdf")) },
                    enabled = !isBusy,
                    modifier = Modifier.testTag("pick_pdf_button")
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Choose PDF File")
                }

                if (selectedPdfUri != null) {
                    Button(
                        onClick = {
                            onPdfSelected(selectedPdfUri!!, selectedPdfName ?: "PDF Document")
                        },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("start_pdf_pipeline_button")
                    ) {
                        Text("Analyze & Process PDF Page-by-Page")
                    }
                }
            }
        }

        if (progress.stage != PipelineStage.IDLE) {
            PipelineProgressBanner(progress = progress, onCancel = onCancelProcessing)
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("How PDF Hybrid Engine Works", style = MaterialTheme.typography.titleSmall)
                Text("1. Extracts selectable text & exact coordinates directly when available.", style = MaterialTheme.typography.bodySmall)
                Text("2. Automatically detects scanned pages and runs image enhancement + dual OCR.", style = MaterialTheme.typography.bodySmall)
                Text("3. Saves each page incrementally so you can cancel and resume anytime.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun ImageToTextScreen(
    progress: ProcessingProgress,
    onImageReadyForOcr: (Uri, String, DocumentSourceType) -> Unit,
    onBatchPhotosSelected: (List<Uri>, String) -> Unit,
    onCancelProcessing: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val enhancer = remember { ImageEnhancementEngine() }

    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var originalBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var enhancedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var metrics by remember { mutableStateOf<DocumentQualityMetrics?>(null) }
    var showEnhanced by remember { mutableStateOf(true) }
    var isPreviewEnhancing by remember { mutableStateOf(false) }

    val batchPhotoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onBatchPhotosSelected(uris, "Batch_Photos_${uris.size}_Pages")
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pickedUri = uri
            scope.launch {
                isPreviewEnhancing = true
                val bmp = withContext(Dispatchers.IO) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val src = ImageDecoder.createSource(context.contentResolver, uri)
                        ImageDecoder.decodeBitmap(src) { d, info, _ ->
                            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            d.isMutableRequired = true
                            val largest = kotlin.math.max(info.size.width, info.size.height)
                            if (largest > 1500 && largest > 0) {
                                val s = 1500f / largest
                                d.setTargetSize(
                                    (info.size.width * s).roundToInt().coerceAtLeast(1),
                                    (info.size.height * s).roundToInt().coerceAtLeast(1)
                                )
                            }
                        }
                    } else {
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    }
                }
                if (bmp != null) {
                    originalBitmap = bmp
                    val res = enhancer.analyzeAndEnhance(bmp)
                    enhancedBitmap = res.enhancedBitmap
                    metrics = res.metrics
                }
                isPreviewEnhancing = false
            }
        }
    }

    val isBusy = progress.stage != PipelineStage.IDLE &&
        progress.stage != PipelineStage.COMPLETED &&
        progress.stage != PipelineStage.CANCELLED &&
        progress.stage != PipelineStage.ERROR

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Image to Text & Enhancer", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Inspect image quality or batch-upload multiple photos at once. AI Fast-Path speeds up clean scans automatically.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = !isBusy,
                modifier = Modifier
                    .weight(1f)
                    .testTag("pick_image_button")
            ) {
                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("1 Photo")
            }
            OutlinedButton(
                onClick = { batchPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = !isBusy,
                modifier = Modifier
                    .weight(1f)
                    .testTag("batch_pick_images_button")
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Batch Photos")
            }
        }

        if (isPreviewEnhancing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("Analyzing sharpness, shadows, tilt & contrast...", style = MaterialTheme.typography.bodySmall)
        }

        val activeBmp = if (showEnhanced) enhancedBitmap else originalBitmap
        if (activeBmp != null) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !showEnhanced,
                    onClick = { showEnhanced = false },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("Original") }
                SegmentedButton(
                    selected = showEnhanced,
                    onClick = { showEnhanced = true },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("Enhanced") }
            }

            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Image(
                    bitmap = activeBmp.asImageBitmap(),
                    contentDescription = if (showEnhanced) "Enhanced document preview" else "Original document preview",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    contentScale = ContentScale.Fit
                )
            }
        }

        metrics?.let { m ->
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Quality Diagnostics: ${m.qualityVerdict}", style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        "Sharpness ${(m.sharpnessScore * 100).roundToInt()}% • Contrast ${(m.contrastScore * 100).roundToInt()}% • Skew ${String.format("%.1f", m.estimatedSkewDeg)}° • ${m.resolutionWidth}×${m.resolutionHeight}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (m.appliedEnhancements.isNotEmpty()) {
                        Text(
                            "Applied: ${m.appliedEnhancements.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        "Safety Note: Enhancement improves visibility but never guarantees missing ink recovery. Uncertain words will be flagged.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (pickedUri != null) {
            Button(
                onClick = {
                    val name = queryFileName(context, pickedUri!!) ?: "Image_${System.currentTimeMillis() % 10000}"
                    onImageReadyForOcr(pickedUri!!, name, DocumentSourceType.GALLERY_IMAGE)
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("run_image_ocr_button")
            ) {
                Icon(Icons.Default.Compare, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Run Multi-Stage OCR & Error Detection")
            }
        }

        if (progress.stage != PipelineStage.IDLE) {
            PipelineProgressBanner(progress = progress, onCancel = onCancelProcessing)
        }
    }
}

@Composable
fun PipelineProgressBanner(
    progress: ProcessingProgress,
    onCancel: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${progress.stage.title} (Page ${progress.currentPage}/${progress.totalPages.coerceAtLeast(1)})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (progress.stage != PipelineStage.COMPLETED && progress.stage != PipelineStage.CANCELLED && progress.stage != PipelineStage.ERROR) {
                    IconButton(onClick = onCancel, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Cancel, contentDescription = "Cancel processing")
                    }
                }
            }
            val frac = if (progress.stage.totalSteps > 0) {
                progress.stage.stepNumber.toFloat() / progress.stage.totalSteps
            } else 0f
            LinearProgressIndicator(
                progress = { frac.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
            if (progress.detailMessage.isNotBlank()) {
                Text(progress.detailMessage, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun imageProxyToBitmap(image: ImageProxy): Bitmap? {
    val buffer: ByteBuffer = image.planes[0].buffer
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val rot = image.imageInfo.rotationDegrees
    if (rot == 0) return raw
    val matrix = Matrix().apply { postRotate(rot.toFloat()) }
    val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    raw.recycle()
    return rotated
}

private fun queryFileName(context: android.content.Context, uri: Uri): String? {
    return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
    }?.substringBeforeLast('.')
}
