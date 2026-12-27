package com.example.autopartsstore

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors

fun extractVin(rawText: String): String? {
    val cleaned = rawText.uppercase().replace(" ", "").replace("-", "")
    val vinRegex = Regex("[A-HJ-NPR-Z0-9]{17}")
    return vinRegex.find(cleaned)?.value
}

@Composable
fun CameraScannerDialog(
    onResultFound: (code: String, isVin: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isDetected by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    val barcodeScanner = BarcodeScanning.getClient()
                    val executor = Executors.newSingleThreadExecutor()

                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    analysis.setAnalyzer(executor) { imageProxy ->
                        if (!isDetected) {
                            processFrame(imageProxy, textRecognizer, barcodeScanner) { code, isVin ->
                                if (!isDetected) {
                                    isDetected = true
                                    ContextCompat.getMainExecutor(ctx).execute {
                                        onResultFound(code, isVin)
                                    }
                                }
                            }
                        } else {
                            imageProxy.close()
                        }
                    }

                    try {
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                    } catch (_: Exception) {}
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "Наведите на VIN в СТС или штрихкод коробки",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .width(300.dp)
                    .height(110.dp)
                    .border(2.dp, Color(0xFF4CAF50), RoundedCornerShape(12.dp))
            )
        }

        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
        ) {
            Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = Color.White)
        }
    }
}
@SuppressLint("UnsafeOptInUsageError")
private fun processFrame(
    imageProxy: ImageProxy,
    textRecognizer: com.google.mlkit.vision.text.TextRecognizer,
    barcodeScanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    onFound: (String, Boolean) -> Unit
) {
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
        imageProxy.close()
        return
    }
    val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)

    barcodeScanner.process(image)
        .addOnSuccessListener { barcodes ->
            val rawBarcode = barcodes.firstOrNull()?.rawValue?.trim()
            if (!rawBarcode.isNullOrEmpty() && rawBarcode.length >= 6) {
                imageProxy.close()
                onFound(rawBarcode, false)
                return@addOnSuccessListener
            }

            textRecognizer.process(image)
                .addOnSuccessListener { visionText ->
                    for (block in visionText.textBlocks) {
                        for (line in block.lines) {
                            val vin = extractVin(line.text)
                            if (vin != null) {
                                imageProxy.close()
                                onFound(vin, true)
                                return@addOnSuccessListener
                            }
                        }
                    }
                    imageProxy.close()
                }
                .addOnFailureListener { imageProxy.close() }
        }
        .addOnFailureListener { imageProxy.close() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VinCatalogDialog(
    vin: String,
    onArticleCopied: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var selectedCatalog by remember { mutableStateOf(0) }
    val urls = listOf(
        "https://exist.ru",
        "https://parts66.ru"
    )

    LaunchedEffect(Unit) {
        var lastClip = clipboard.getText()?.text ?: ""
        while (true) {
            kotlinx.coroutines.delay(800)
            val currentClip = clipboard.getText()?.text?.trim() ?: ""
            if (currentClip.isNotEmpty() && currentClip != lastClip && currentClip != vin && currentClip.length in 3..25) {
                lastClip = currentClip
                onArticleCopied(currentClip)
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("VIN: $vin", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть")
                    }
                },
                actions = {
                    TextButton(onClick = { selectedCatalog = if (selectedCatalog == 0) 1 else 0 }) {
                        Text(if (selectedCatalog == 0) "Exist -> Parts66" else "Parts66 -> Exist")
                    }
                }
            )
            Text(
                "Скопируйте любой артикул или номер Mann в каталоге — он сразу проверится по вашим полкам",
                fontSize = 11.sp,
                color = Color(0xFF1565C0),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFE3F2FD))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = WebViewClient()
                        loadUrl(urls[selectedCatalog])
                    }
                },
                update = { webView ->
                    if (webView.url != urls[selectedCatalog]) {
                        webView.loadUrl(urls[selectedCatalog])
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
