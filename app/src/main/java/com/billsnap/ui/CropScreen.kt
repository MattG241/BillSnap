package com.billsnap.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropScreen(
    imagePath: String,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bitmap = remember(imagePath) { loadOrientedBitmap(imagePath) }

    if (bitmap == null) {
        LaunchedEffect(Unit) { onCancel() }
        return
    }

    var crop by remember { mutableStateOf(Rect(0.05f, 0.08f, 0.95f, 0.92f)) }
    var saving by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Adjust crop") },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, "Cancel")
                    }
                }
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onConfirm(imagePath) },
                    modifier = Modifier.weight(1f)
                ) { Text("Use full") }
                Button(
                    enabled = !saving,
                    onClick = {
                        saving = true
                        scope.launch {
                            val cropped = withContext(Dispatchers.IO) {
                                cropToFile(context.filesDir, bitmap, crop)
                            }
                            onConfirm(cropped.absolutePath)
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    if (saving) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = Color.White)
                    else Text("Crop & use")
                }
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black)
        ) {
            CropCanvas(
                bitmap = bitmap,
                crop = crop,
                onCropChange = { crop = it }
            )
        }
    }
}

@Composable
private fun CropCanvas(
    bitmap: Bitmap,
    crop: Rect,
    onCropChange: (Rect) -> Unit
) {
    val density = LocalDensity.current
    val handleSize = 28.dp
    val handlePx = with(density) { handleSize.toPx() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val imgAspect = bitmap.width.toFloat() / bitmap.height.toFloat()
        val conAspect = wPx / hPx

        val displayW: Float
        val displayH: Float
        if (imgAspect > conAspect) {
            displayW = wPx
            displayH = wPx / imgAspect
        } else {
            displayH = hPx
            displayW = hPx * imgAspect
        }
        val offX = (wPx - displayW) / 2f
        val offY = (hPx - displayH) / 2f

        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        val rectL = offX + crop.left * displayW
        val rectT = offY + crop.top * displayH
        val rectR = offX + crop.right * displayW
        val rectB = offY + crop.bottom * displayH

        Canvas(Modifier.fillMaxSize()) {
            val dim = Color.Black.copy(alpha = 0.55f)
            drawRect(dim, Offset(0f, 0f), Size(size.width, rectT))
            drawRect(dim, Offset(0f, rectB), Size(size.width, size.height - rectB))
            drawRect(dim, Offset(0f, rectT), Size(rectL, rectB - rectT))
            drawRect(dim, Offset(rectR, rectT), Size(size.width - rectR, rectB - rectT))
            drawRect(
                Color.White,
                topLeft = Offset(rectL, rectT),
                size = Size(rectR - rectL, rectB - rectT),
                style = Stroke(width = 4f)
            )
        }

        val minSpan = 0.1f

        Box(
            Modifier
                .offset { androidx.compose.ui.unit.IntOffset(rectL.toInt(), rectT.toInt()) }
                .size(with(density) { (rectR - rectL).toDp() }, with(density) { (rectB - rectT).toDp() })
                .pointerInput(displayW, displayH) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        val dx = drag.x / displayW
                        val dy = drag.y / displayH
                        val newL = (crop.left + dx).coerceIn(0f, 1f - (crop.right - crop.left))
                        val newT = (crop.top + dy).coerceIn(0f, 1f - (crop.bottom - crop.top))
                        onCropChange(Rect(newL, newT, newL + (crop.right - crop.left), newT + (crop.bottom - crop.top)))
                    }
                }
        )

        CornerHandle(
            x = rectL, y = rectT, size = handlePx,
            onDrag = { dx, dy ->
                val nx = (crop.left + dx / displayW).coerceIn(0f, crop.right - minSpan)
                val ny = (crop.top + dy / displayH).coerceIn(0f, crop.bottom - minSpan)
                onCropChange(crop.copy(left = nx, top = ny))
            }
        )
        CornerHandle(
            x = rectR, y = rectT, size = handlePx,
            onDrag = { dx, dy ->
                val nx = (crop.right + dx / displayW).coerceIn(crop.left + minSpan, 1f)
                val ny = (crop.top + dy / displayH).coerceIn(0f, crop.bottom - minSpan)
                onCropChange(crop.copy(right = nx, top = ny))
            }
        )
        CornerHandle(
            x = rectL, y = rectB, size = handlePx,
            onDrag = { dx, dy ->
                val nx = (crop.left + dx / displayW).coerceIn(0f, crop.right - minSpan)
                val ny = (crop.bottom + dy / displayH).coerceIn(crop.top + minSpan, 1f)
                onCropChange(crop.copy(left = nx, bottom = ny))
            }
        )
        CornerHandle(
            x = rectR, y = rectB, size = handlePx,
            onDrag = { dx, dy ->
                val nx = (crop.right + dx / displayW).coerceIn(crop.left + minSpan, 1f)
                val ny = (crop.bottom + dy / displayH).coerceIn(crop.top + minSpan, 1f)
                onCropChange(crop.copy(right = nx, bottom = ny))
            }
        )
    }
}

@Composable
private fun CornerHandle(
    x: Float, y: Float, size: Float,
    onDrag: (dx: Float, dy: Float) -> Unit
) {
    val density = LocalDensity.current
    Box(
        Modifier
            .offset { androidx.compose.ui.unit.IntOffset((x - size / 2).toInt(), (y - size / 2).toInt()) }
            .size(with(density) { size.toDp() })
            .background(Color.White, CircleShape)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    onDrag(drag.x, drag.y)
                }
            }
    ) {
        Box(
            Modifier
                .size(with(density) { (size / 2).toDp() })
                .align(Alignment.Center)
                .background(Color(0xFF1F6FEB), CircleShape)
        )
    }
}

private fun loadOrientedBitmap(path: String): Bitmap? {
    val raw = BitmapFactory.decodeFile(path) ?: return null
    return try {
        val exif = ExifInterface(path)
        val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
        }
        if (!m.isIdentity) Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true) else raw
    } catch (_: Throwable) {
        raw
    }
}

private fun cropToFile(filesDir: File, bitmap: Bitmap, crop: Rect): File {
    val left = (crop.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
    val top = (crop.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
    val right = (crop.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
    val bottom = (crop.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
    val cropped = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    val dir = File(filesDir, "bills").apply { mkdirs() }
    val out = File(dir, "bill_${UUID.randomUUID()}.jpg")
    FileOutputStream(out).use { cropped.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    return out
}
