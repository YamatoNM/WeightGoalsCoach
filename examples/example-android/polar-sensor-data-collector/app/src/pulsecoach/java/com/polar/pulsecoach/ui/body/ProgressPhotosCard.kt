package com.polar.pulsecoach.ui.body

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Icon
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polar.pulsecoach.body.BodyStats
import com.polar.pulsecoach.body.PhotoAngle
import com.polar.pulsecoach.body.PhotoCheckIn
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ProgressPhotosCard(state: BodyUiState, vm: BodyViewModel) {
    var chooserFor by rememberSaveable { mutableStateOf<PhotoAngle?>(null) }
    var galleryAngle by rememberSaveable { mutableStateOf<PhotoAngle?>(null) }
    var comparing by remember { mutableStateOf(false) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> vm.onCaptureResult(ok) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        galleryAngle?.let { vm.onPicked(it, uri) }
        galleryAngle = null
    }

    Section {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text("Progress photos", style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
            Text(state.nextPhotos, style = PulseText.Small, color = PulseColors.Yellow)
        }

        Row(
            Modifier
                .fillMaxWidth()
                .background(PulseColors.Background, RoundedCornerShape(22.dp))
                .border(1.dp, PulseColors.Border, RoundedCornerShape(22.dp))
                .padding(4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            BodyStats.PHOTO_WEEK_OPTIONS.forEach { weeks ->
                val on = weeks == state.photoWeeks
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (on) PulseColors.Text else PulseColors.Background)
                        .selectable(selected = on, role = Role.RadioButton, onClick = { vm.setPhotoWeeks(weeks) }),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Every $weeks wk", style = PulseText.Body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = if (on) PulseColors.Background else PulseColors.TextSecondary)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhotoAngle.values().forEach { angle ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PhotoSlot(
                        path = state.currentPhotos[angle],
                        description = "${angle.label} photo",
                        onClick = { chooserFor = angle }
                    )
                    Text(angle.label, style = PulseText.Small, color = PulseColors.TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    // Fill the next empty angle of the current check-in.
                    chooserFor = PhotoAngle.values().firstOrNull { it !in state.currentPhotos } ?: PhotoAngle.FRONT
                },
                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                shape = RoundedCornerShape(22.dp),
                elevation = null,
                colors = ButtonDefaults.buttonColors(backgroundColor = PulseColors.Text, contentColor = PulseColors.Background)
            ) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Add photos", style = PulseText.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
            }
            OutlinedButton(
                onClick = { comparing = true },
                enabled = state.checkIns.size >= 2,
                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, PulseColors.BorderStrong),
                colors = ButtonDefaults.outlinedButtonColors(backgroundColor = PulseColors.Surface, contentColor = PulseColors.Text)
            ) {
                Text("Compare · ${state.checkIns.size} check-in${if (state.checkIns.size == 1) "" else "s"}", style = PulseText.Body.copy(fontSize = 14.sp))
            }
        }
        Text("Photos stay on this phone unless you share them with Coach.", style = PulseText.Small, color = PulseColors.TextMuted)
    }

    chooserFor?.let { angle ->
        AlertDialog(
            onDismissRequest = { chooserFor = null },
            backgroundColor = PulseColors.Surface,
            title = { Text("${angle.label} photo", color = PulseColors.Text) },
            text = { Text("Stand in the same spot and light each time so check-ins compare well.", color = PulseColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    chooserFor = null
                    vm.startCapture(angle)?.let { camera.launch(it) }
                }) { Text("Take photo", color = PulseColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = {
                    chooserFor = null
                    galleryAngle = angle
                    gallery.launch("image/*")
                }) { Text("Choose from gallery", color = PulseColors.Text) }
            }
        )
    }

    if (comparing) CompareDialog(state.checkIns, onDismiss = { comparing = false })
}

@Composable
private fun PhotoSlot(path: String?, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(14.dp))
            .background(PulseColors.Background)
            .border(1.dp, PulseColors.BorderStrong, RoundedCornerShape(14.dp))
            .clickable(onClickLabel = if (path == null) "Add $description" else "Replace $description", onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (path == null) {
            Icon(Icons.Outlined.PhotoCamera, contentDescription = "Add $description", tint = PulseColors.TextMuted)
        } else {
            PhotoImage(path, description)
        }
    }
}

@Composable
private fun PhotoImage(path: String, description: String) {
    val bitmap by produceState<Bitmap?>(null, path) { value = withContext(Dispatchers.IO) { decodeSampled(path, 720) } }
    bitmap?.let {
        Image(it.asImageBitmap(), contentDescription = description, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f))
    }
}

/** Earliest vs latest check-in for one angle. */
@Composable
private fun CompareDialog(checkIns: List<PhotoCheckIn>, onDismiss: () -> Unit) {
    var angle by rememberSaveable { mutableStateOf(PhotoAngle.FRONT) }
    val withAngle = checkIns.filter { angle in it.photos }.sortedBy { it.timestamp }
    val first = withAngle.firstOrNull()
    val last = withAngle.lastOrNull()?.takeIf { it.id != first?.id }

    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = PulseColors.Surface,
        title = { Text("Compare check-ins", color = PulseColors.Text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.selectableGroup()) {
                    PhotoAngle.values().forEach { a ->
                        val on = a == angle
                        Box(
                            Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (on) PulseColors.Text else PulseColors.Background)
                                .selectable(selected = on, role = Role.RadioButton, onClick = { angle = a }),
                            contentAlignment = Alignment.Center
                        ) { Text(a.label, color = if (on) PulseColors.Background else PulseColors.TextSecondary, style = PulseText.Body.copy(fontSize = 13.sp)) }
                    }
                }
                if (first == null || last == null) {
                    Text("Take ${angle.label.lowercase()} photos in at least two check-ins to compare.", color = PulseColors.TextSecondary, style = PulseText.Body.copy(fontSize = 14.sp))
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(first, last).forEach { c ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.clip(RoundedCornerShape(12.dp))) { PhotoImage(c.photos.getValue(angle).path, "${angle.label} photo, ${BodyViewModel.date(c.timestamp)}") }
                                Text(BodyViewModel.date(c.timestamp), style = PulseText.Small, color = PulseColors.TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = PulseColors.Text) } }
    )
}

/** Decodes a JPEG at roughly [maxSide] px on its long side to keep memory low. */
private fun decodeSampled(path: String, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    // Camera JPEGs are often stored sideways with an EXIF rotation tag.
    val degrees = when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (degrees == 0f) return bitmap
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
}
