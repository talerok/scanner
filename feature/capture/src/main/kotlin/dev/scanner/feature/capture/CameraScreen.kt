package dev.scanner.feature.capture

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.scanner.core.Draft
import dev.scanner.ui.*
import dev.scanner.ui.R
import java.io.File
import java.util.concurrent.Executors

@Composable
fun CameraScreen(
    draft: Draft,
    preview: Bitmap?,
    back: () -> Unit,
    resume: () -> Unit,
    gallery: () -> Unit,
    message: (Int) -> Unit,
    captured: (File) -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
        }
    }
    var ready by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var taking by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var quality by remember { mutableStateOf(FrameQuality(Guidance.FRAME)) }
    var auto by remember { mutableStateOf(false) }
    DisposableEffect(controller, owner) {
        val executor = Executors.newSingleThreadExecutor()
        controller.setImageAnalysisAnalyzer(
            executor,
            FrameAnalyzer { result ->
                context.mainExecutor.execute { if (active) quality = result }
            },
        )
        active = true
        try {
            controller.bindToLifecycle(owner)
            val future = controller.initializationFuture
            future.addListener(
                {
                    if (active) {
                        try {
                            future.get()
                            hasFlash = controller.cameraInfo?.hasFlashUnit() == true
                            ready = true
                        } catch (_: Exception) {
                            failed = true
                        }
                    }
                },
                context.mainExecutor,
            )
        } catch (_: IllegalStateException) {
            failed = true
        }
        onDispose {
            active = false
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            executor.shutdown()
        }
    }
    fun take() {
        if (!ready || taking || !active) return
        auto = false
        taking = true
        val file = File(context.cacheDir, "capture-${System.nanoTime()}.jpg")
        val output = ImageCapture.OutputFileOptions.Builder(file).build()
        controller.takePicture(
            output,
            context.mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    taking = false
                    if (active) captured(file) else file.delete()
                }

                override fun onError(exception: ImageCaptureException) {
                    file.delete()
                    taking = false
                    if (active) message(R.string.capture_error)
                }
            },
        )
    }

    LaunchedEffect(quality.guidance, ready, auto) {
        if (auto && ready && quality.guidance == Guidance.READY) take()
    }
    BackHandler { if (!taking) back() }
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxSize().background(Dark)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(60.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Action(R.drawable.ic_close, stringResource(R.string.close), !taking, back)
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.auto), fontSize = 16.sp)
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = auto,
                        onCheckedChange = { auto = it },
                        enabled = ready && !taking,
                    )
                }
                IconButton(
                    {
                        flash = !flash
                        controller.imageCaptureFlashMode =
                            if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
                    },
                    enabled = hasFlash && !taking,
                ) {
                    Symbol(
                        R.drawable.ic_flash,
                        if (flash) stringResource(R.string.flash_off)
                        else stringResource(R.string.flash_on),
                        if (!hasFlash) Color.Gray else if (flash) Mint else Color.White,
                    )
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                AndroidView(
                    factory = { viewContext ->
                        PreviewView(viewContext).also {
                            it.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            it.controller = controller
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                val outline = quality.outline
                if (ready && outline != null)
                    Canvas(Modifier.fillMaxSize()) {
                        val path = Path()
                        outline.corners.forEachIndexed { index, p ->
                            val x = p.x * size.width
                            val y = p.y * size.height
                            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        path.close()
                        drawPath(path, Mint.copy(.08f))
                        drawPath(path, Mint, style = Stroke(2.dp.toPx()))
                    }
                else if (ready)
                    Canvas(Modifier.fillMaxSize().padding(24.dp, 38.dp)) {
                        val arm = 28.dp.toPx()
                        for (x in listOf(0f, size.width)) for (y in listOf(0f, size.height)) {
                            val origin = Offset(x, y)
                            drawLine(
                                Mint,
                                origin,
                                origin + Offset(if (x == 0f) arm else -arm, 0f),
                                4.dp.toPx(),
                                StrokeCap.Round,
                            )
                            drawLine(
                                Mint,
                                origin,
                                origin + Offset(0f, if (y == 0f) arm else -arm),
                                4.dp.toPx(),
                                StrokeCap.Round,
                            )
                        }
                    }
                Text(
                    when {
                        failed -> stringResource(R.string.camera_unavailable)
                        taking -> stringResource(R.string.hold_still)
                        !ready -> stringResource(R.string.opening_camera)
                        else ->
                            when (quality.guidance) {
                                Guidance.DARK -> stringResource(R.string.dark)
                                Guidance.GLARE -> stringResource(R.string.glare)
                                Guidance.FRAME -> stringResource(R.string.frame)
                                Guidance.FOCUS -> stringResource(R.string.focus)
                                Guidance.HOLD -> stringResource(R.string.hold)
                                Guidance.READY -> stringResource(R.string.ready)
                            }
                    },
                    Modifier.align(Alignment.BottomCenter)
                        .padding(10.dp)
                        .background(Dark.copy(.88f), CircleShape)
                        .padding(16.dp, 9.dp),
                    fontSize = 14.sp,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 22.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = gallery,
                    enabled = !taking,
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF282B31),
                    contentColor = Color.White,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Symbol(R.drawable.ic_photo, stringResource(R.string.gallery))
                    }
                }
                val shutter = stringResource(R.string.shutter)
                Box(
                    Modifier.size(82.dp)
                        .border(3.dp, Color.White, CircleShape)
                        .padding(7.dp)
                        .clip(CircleShape)
                        .background(if (ready && !taking) Color.White else Color.Gray)
                        .semantics { contentDescription = shutter }
                        .clickable(enabled = ready && !taking, role = Role.Button) { take() }
                )
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    draft.current?.let {
                        Box(
                            Modifier.size(40.dp, 50.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color.White)
                                .clickable(enabled = !taking, onClick = resume),
                            contentAlignment = Alignment.Center,
                        ) {
                            preview?.let {
                                Image(
                                    it.asImageBitmap(),
                                    stringResource(R.string.open_draft),
                                    Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Text(
                            draft.pages.size.toString(),
                            Modifier.align(Alignment.TopEnd)
                                .background(Blue, CircleShape)
                                .padding(horizontal = 6.dp),
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}
