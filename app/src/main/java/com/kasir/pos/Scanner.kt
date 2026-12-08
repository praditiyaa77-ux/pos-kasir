package com.kasir.pos

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage

@Composable
fun Scanner(onCode: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    var found by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(12.dp)) {
                if (granted) {
                    AndroidView(modifier = Modifier.fillMaxWidth().height(320.dp), factory = { c ->
                        val pv = PreviewView(c)
                        val fut = ProcessCameraProvider.getInstance(c)
                        fut.addListener({
                            val prov = fut.get()
                            val prev = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                            val scanner = BarcodeScanning.getClient()
                            val an = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                            an.setAnalyzer(ContextCompat.getMainExecutor(c)) { px ->
                                val m = px.image
                                if (m == null) { px.close(); return@setAnalyzer }
                                scanner.process(InputImage.fromMediaImage(m, px.imageInfo.rotationDegrees))
                                    .addOnSuccessListener { r ->
                                        val v = r.firstOrNull()?.rawValue
                                        if (v != null && !found) { found = true; onCode(v) }
                                    }
                                    .addOnCompleteListener { px.close() }
                            }
                            prov.unbindAll()
                            prov.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, prev, an)
                        }, ContextCompat.getMainExecutor(c))
                        pv
                    })
                } else Text("Izin kamera diperlukan untuk scan barcode.")
                TextButton(onClose) { Text("Tutup") }
            }
        }
    }
}
