package io.github.ridgebackattack.oakpass

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import com.google.zxing.PlanarYUVLuminanceSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun ScanScreen(nav: NavHostController, fill: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    val done = remember { AtomicBoolean(false) }

    var linkLoading by remember { mutableStateOf(false) }
    var linkScan by remember { mutableStateOf<Barcodes.Scan?>(null) }

    // Sanifair-Bons: gleich ablegen und weiterscannen
    var bonCount by remember { mutableStateOf(0) }
    val lastBon = remember { LastBon() }

    /** Legt einen Bon ab; false, wenn es keiner ist. Derselbe Code im Bild zählt nur einmal. */
    fun takeBon(s: Barcodes.Scan): Boolean {
        if (fill || Sanifair.parse(s.text) == null) return false
        val seenJustNow = s.text == lastBon.text && now() - lastBon.at < 4000
        lastBon.text = s.text
        lastBon.at = now()
        if (seenJustNow) return true
        val added = Sanifair.add(s) ?: return false
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (added.isNew) bonCount++
        snackbar.currentSnackbarData?.dismiss()
        scope.launch { snackbar.showSnackbar(added.message) }
        return true
    }

    /** Link aus einem QR-Code abrufen (z. B. „Mitgliedskarte zur Wallet hinzufügen“ am PC) und als Wallet-Karte übernehmen. */
    fun loadLink(s: Barcodes.Scan) {
        linkLoading = true
        scope.launch {
            val r = WalletLinks.load(ctx, s.text.trim())
            linkLoading = false
            nav.popBackStack()
            if (r is Importer.Outcome.Failed) {
                // Seite braucht Zustimmung, Anmeldung oder JavaScript: im eingebauten Browser öffnen
                Drafts.linkFallback = s
                nav.navigate("browser?url=" + android.net.Uri.encode(s.text.trim()))
            } else showOutcome(nav, r)
        }
    }

    fun openForm(s: Barcodes.Scan) {
        Drafts.pending = Draft(number = s.text, format = s.format, encoding = s.encoding, category = guessCategory(s))
        nav.popBackStack()
        nav.navigate("edit/new")
    }

    fun finish(s: Barcodes.Scan) {
        if (done.get() || takeBon(s)) return
        if (!done.compareAndSet(false, true)) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        // Links nie ungefragt abrufen: das kann z. B. einen Gutschein auslösen
        if (!fill && WalletLinks.isLink(s.text) && !Sanifair.isLink(s.text)) {
            linkScan = s
            return
        }
        if (fill) {
            Drafts.scanned = s
            nav.popBackStack()
        } else openForm(s)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val scans = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    Importer.decodeBitmap(bytes, 2400)?.let { Barcodes.decode(it) } ?: emptyList()
                }.getOrDefault(emptyList())
            }
            if (scans.isEmpty()) snackbar.showSnackbar(str(R.string.scan_none_in_image))
            else if (scans.count { takeBon(it) } == 0) finish(scans.first())
        }
    }

    val previewView = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(granted) {
        if (!granted) return@DisposableEffect onDispose { }
        val executor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(ctx)
        var frame = 0
        future.addListener({
            val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    ).build()
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { img ->
                try {
                    if (!done.get()) {
                        // Abwechselnd aufrecht und quer lesen: Strichcodes gehen nur waagerecht
                        val scan = decodeFrame(img, upright = frame++ % 2 == 0)
                        if (scan != null) ContextCompat.getMainExecutor(ctx).execute { finish(scan) }
                    }
                } catch (e: Exception) {
                    DebugLog.error("Scanner", e)
                } finally {
                    img.close()
                }
            }
            runCatching {
                provider.unbindAll()
                camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }.onFailure { DebugLog.error("Kamera nicht verfügbar", it) }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose {
            runCatching { future.get().unbindAll() }
            executor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            // Sucher
            Box(
                Modifier.align(Alignment.Center).width(280.dp).height(200.dp)
                    .border(3.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(20.dp)),
            )
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(str(R.string.camera_needed), color = Color.White, textAlign = TextAlign.Center)
                Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) { Text(str(R.string.camera_allow)) }
            }
        }
        Row(Modifier.statusBarsPadding().padding(8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str(R.string.back), tint = Color.White)
            }
            Text(str(R.string.scan_title), color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (camera?.cameraInfo?.hasFlashUnit() == true) IconButton(onClick = {
                torch = !torch
                camera?.cameraControl?.enableTorch(torch)
            }) {
                Icon(if (torch) Icons.Default.FlashlightOff else Icons.Default.FlashlightOn, contentDescription = str(R.string.torch), tint = Color.White)
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(str(if (bonCount > 0) R.string.bon_scan_next else R.string.scan_hint), color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str(R.string.scan_from_image))
                }
                if (bonCount > 0) Button(onClick = {
                    nav.popBackStack()
                    Sanifair.bons().firstOrNull()?.let { nav.navigate("card/${it.id}") }
                }) { Text(plural(R.plurals.pl_bon_done, bonCount)) }
                else if (!fill) FilledTonalButton(onClick = {
                    Drafts.pending = null
                    nav.popBackStack()
                    nav.navigate("edit/new")
                }) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str(R.string.add_manual))
                }
            }
        }
        linkScan?.let { s ->
            LinkQuestion(
                s.text.trim(),
                onLoad = { linkScan = null; loadLink(s) },
                onSaveOnly = { linkScan = null; openForm(s) },
                onDismiss = { linkScan = null; done.set(false) },
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp))
        if (linkLoading) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                androidx.compose.material3.CircularProgressIndicator(color = Color.White)
                Text(str(R.string.link_loading), color = Color.White, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** Rückfrage bei einem Code mit Link: abrufen oder nur den Code speichern. */
@Composable
private fun LinkQuestion(url: String, onLoad: () -> Unit, onSaveOnly: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.link_question)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(android.net.Uri.parse(url).host ?: url, style = MaterialTheme.typography.titleMedium)
                Text(str(R.string.link_question_info))
                Button(onClick = onLoad, modifier = Modifier.fillMaxWidth()) { Text(str(R.string.link_load_pass)) }
                FilledTonalButton(onClick = onSaveOnly, modifier = Modifier.fillMaxWidth()) { Text(str(R.string.link_save_only)) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) } },
    )
}

/** Zuletzt gelesener Bon (die Kamera liefert denselben Code viele Male). */
private class LastBon(var text: String = "", var at: Long = 0L)

/** Helligkeitswerte (Y-Ebene) eines Kamerabilds lesen und ggf. aufrecht drehen. */
private fun decodeFrame(img: ImageProxy, upright: Boolean): Barcodes.Scan? {
    val plane = img.planes[0]
    val w = img.width
    val h = img.height
    val buf = plane.buffer
    val rowStride = plane.rowStride
    val data = ByteArray(w * h)
    if (rowStride == w) {
        buf.rewind()
        buf.get(data, 0, minOf(data.size, buf.remaining()))
    } else {
        for (y in 0 until h) {
            buf.position(y * rowStride)
            buf.get(data, y * w, w)
        }
    }
    val rot = img.imageInfo.rotationDegrees
    if (!upright || rot % 180 == 0) {
        return Barcodes.decodeFast(PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false))
    }
    // Um 90° drehen, damit das Bild so liegt, wie man es sieht
    val r = ByteArray(w * h)
    for (y in 0 until h) {
        val row = y * w
        for (x in 0 until w) r[x * h + (h - 1 - y)] = data[row + x]
    }
    return Barcodes.decodeFast(PlanarYUVLuminanceSource(r, h, w, 0, 0, h, w, false))
}

/** Erste Vermutung für die Kategorie anhand des Codes. */
private fun guessCategory(s: Barcodes.Scan): String = when (s.format) {
    "AZTEC", "PDF_417" -> Categories.TICKET
    else -> Categories.LOYALTY
}
