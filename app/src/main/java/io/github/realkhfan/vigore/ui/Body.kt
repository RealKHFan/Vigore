package io.github.realkhfan.vigore.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.realkhfan.vigore.data.Backup
import io.github.realkhfan.vigore.data.Measure
import io.github.realkhfan.vigore.data.Measurement
import io.github.realkhfan.vigore.data.Photo
import io.github.realkhfan.vigore.data.Photos
import io.github.realkhfan.vigore.data.Pose
import io.github.realkhfan.vigore.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** "84.5 cm" or "17.5 %". */
fun Measure.text(v: Double) = "${decimal(v)} $unit"

/** A saved photo, decoded off the main thread at about [side] px; grey while loading or if the file is gone. */
@Composable
fun PhotoImage(file: File, side: Int, description: String, modifier: Modifier = Modifier, crop: Boolean = true) {
    val stamp = file.lastModified()
    val bitmap by produceState<ImageBitmap?>(null, file, stamp) { value = withContext(Dispatchers.IO) { Photos.thumbnail(file, side)?.asImageBitmap() } }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        bitmap?.let { Image(it, description, Modifier.fillMaxSize(), contentScale = if (crop) ContentScale.Crop else ContentScale.Fit) }
    }
}

/** The latest value of each tracked measurement, for the dashboard. */
@Composable
fun BodyCard(measurements: List<Measurement>, tracked: Set<Measure>, photos: List<Photo>, today: Int, onOpen: () -> Unit) {
    StatSection("Body", onOpen = onOpen) {
        val latest = measurements.groupBy { it.kind }.mapValues { (_, list) -> list.maxBy { it.day } }
        val shown = tracked.sorted().mapNotNull { m -> latest[m.name]?.let { m to it } }
        if (shown.isEmpty()) MutedText("Track waist, body fat and more, and take progress photos that stay on your phone.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            shown.forEach { (m, v) ->
                Column {
                    MutedText(m.label)
                    Text(m.text(v.value), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        photos.maxOfOrNull { it.day }?.let { MutedText("Last photos ${dayText(it, today).replaceFirstChar { c -> c.lowercase() }}") }
    }
}

/**
 * Measurements (latest, change since the first, history) and progress photos by day, with comparing and adding.
 * Body data: blocked from screenshots.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BodyScreen(
    store: Store,
    measurements: List<Measurement>,
    tracked: Set<Measure>,
    today: Int,
    onTrack: (Set<Measure>) -> Unit,
    onCamera: () -> Unit,
    onCompare: (Int, Int) -> Unit,
    onPhoto: (Photo) -> Unit,
    onClose: () -> Unit,
) {
    Secure()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos = store.photos
    var editing by remember { mutableStateOf<Int?>(null) } // the day being entered
    var choosing by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked = it }
    val byDay = measurements.groupBy { it.day }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Body") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StatSection("Measurements") {
                if (tracked.isEmpty()) MutedText("Nothing tracked. Choose what you want to measure.")
                tracked.sorted().forEach { m ->
                    val list = measurements.filter { it.kind == m.name }
                    val last = list.maxByOrNull { it.day }
                    val start = list.minByOrNull { it.day }
                    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(last?.let { m.text(it.value) } ?: "–", style = MaterialTheme.typography.bodyLarge)
                            if (last != null && start != null && start.day != last.day) {
                                val d = last.value - start.value
                                MutedText("${if (d >= 0) "+" else "−"}${decimal(kotlin.math.abs(d))} since ${dayText(start.day, today)}")
                            }
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { editing = today }) { Text("Log measurements") }
                    OutlinedButton(onClick = { choosing = true }) { Text("Choose what to track") }
                }
                MutedText("Measure in the morning, before eating, at the same spots each time.")
            }
            StatSection("Progress photos") {
                MutedText("Kept in Vigore only, never in your gallery, and copied to your backup folder.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onCamera) { Text("Take photos") }
                    OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Add from photos") }
                }
                val days = photos.all.map { it.day }.distinct().sortedDescending()
                if (days.size >= 2) OutlinedButton(onClick = { onCompare(days.last(), days.first()) }) { Text("Compare first and latest") }
                days.forEach { day ->
                    Text(dayText(day, today), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pose.entries.forEach { pose ->
                            val photo = Photo(day, pose)
                            Box(Modifier.weight(1f).aspectRatio(0.75f).clip(RoundedCornerShape(8.dp))) {
                                if (photo in photos.all) {
                                    PhotoImage(photos.file(photo), 400, "${pose.label} photo, ${dayText(day, today)}", Modifier.fillMaxSize().clickable { onPhoto(photo) })
                                } else {
                                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) { MutedText(pose.label) }
                                }
                            }
                        }
                    }
                }
            }
            if (byDay.isNotEmpty()) StatSection("Measurement history") {
                byDay.keys.sortedDescending().forEach { day ->
                    Column(Modifier.fillMaxWidth().clickable { editing = day }.heightIn(min = 48.dp).padding(vertical = 4.dp)) {
                        Text(dayText(day, today), style = MaterialTheme.typography.bodyLarge)
                        MutedText(byDay.getValue(day).mapNotNull { v -> Measure.entries.find { it.name == v.kind }?.let { "${it.label} ${it.text(v.value)}" } }.joinToString(" · "))
                    }
                }
            }
        }
    }
    editing?.let { day ->
        MeasureDialog(day, today, tracked, { d -> byDay[d].orEmpty() }, onDismiss = { editing = null }) { d, values ->
            editing = null
            scope.launch {
                values.forEach { (m, v) ->
                    if (v == null) byDay[d]?.find { it.kind == m.name }?.let { store.log.delete(it) } else store.log.save(Measurement(d, m.name, v))
                }
            }
        }
    }
    if (choosing) TrackDialog(tracked, onDismiss = { choosing = false }) { choosing = false; onTrack(it) }
    picked?.let { uri ->
        PoseDialog(today, onDismiss = { picked = null }) { day, pose ->
            picked = null
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { Backup.readLimited(it, 40 * 1024 * 1024) }
                        bytes?.let { Photos.decode(it) }?.let { photos.save(Photo(day, pose), it); true } ?: false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) { // a file the picker offered but that can't be read: say so
                        false
                    }
                }
                if (!ok) Toast.makeText(context, "Vigore couldn't read that picture.", Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** Enter one day's measurements: one field per tracked measure (and any the day already has). Blank removes a value. */
@Composable
private fun MeasureDialog(day: Int, today: Int, tracked: Set<Measure>, valuesFor: (Int) -> List<Measurement>, onDismiss: () -> Unit, onSave: (Int, Map<Measure, Double?>) -> Unit) {
    var d by remember { mutableIntStateOf(day) }
    fun start(day: Int) = Measure.entries.associateWith { m -> valuesFor(day).find { it.kind == m.name }?.let { inputText(it.value) } ?: "" }
    var texts by remember { mutableStateOf(start(day)) }
    val shown = Measure.entries.filter { it in tracked || texts.getValue(it).isNotEmpty() }
    val values = shown.associateWith { m -> texts.getValue(m).let { t -> if (t.isBlank()) null else parseNumber(t, m.range) } }
    val ok = shown.all { m -> texts.getValue(m).isBlank() || values[m] != null }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("Measurements") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DayPick(d, today) { d = it; texts = start(it) }
                shown.forEach { m ->
                    val t = texts.getValue(m)
                    NumberField(t, { texts = texts + (m to it) }, m.label, Modifier.fillMaxWidth(), m.unit, error = t.isNotBlank() && values[m] == null)
                }
                if (shown.isEmpty()) Text("Choose what to track first.")
            }
        },
        confirmButton = { TextButton(onClick = { onSave(d, values) }, enabled = ok && shown.isNotEmpty()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TrackDialog(tracked: Set<Measure>, onDismiss: () -> Unit, onSave: (Set<Measure>) -> Unit) {
    var chosen by remember { mutableStateOf(tracked) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Track") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Measure.entries.forEach { m ->
                    val on = m in chosen
                    Row(Modifier.fillMaxWidth().clickable { chosen = if (on) chosen - m else chosen + m }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, onCheckedChange = null)
                        Text(m.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                    }
                }
                MutedText("Values you entered stay saved when you stop tracking something.")
            }
        },
        confirmButton = { TextButton(onClick = { onSave(chosen) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** For a picture from the photo picker: which day and pose it is. */
@Composable
private fun PoseDialog(today: Int, onDismiss: () -> Unit, onSave: (Int, Pose) -> Unit) {
    var d by remember { mutableIntStateOf(today) }
    var pose by remember { mutableStateOf(Pose.FRONT) }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("Add photo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DayPick(d, today) { d = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pose.entries.forEach { p -> FilterChip(selected = pose == p, onClick = { pose = p }, label = { Text(p.label) }) }
                }
                MutedText("Vigore keeps its own copy without location or camera data; the original stays where it is. A photo for the same day and pose is replaced.")
            }
        },
        confirmButton = { TextButton(onClick = { onSave(d, pose) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Takes today's front, side and back photos in a row with CameraX, front or back camera. The pictures are held in
 * memory, shrunk and saved in Vigore's own files; nothing goes to the gallery.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoCameraScreen(photos: Photos, today: Int, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Secure()
    val scope = rememberCoroutineScope()
    var pose by rememberSaveable { mutableStateOf(Pose.FRONT) }
    var front by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Progress photos") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close") } },
                actions = { IconButton(onClick = { front = !front }) { Icon(Icons.Outlined.Cameraswitch, contentDescription = if (front) "Use the back camera" else "Use the front camera") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            CameraPermission("Vigore needs the camera for progress photos. They're saved in Vigore only, never in your gallery.") {
                val controller = rememberCapture(torch = false, front = front)
                Box(Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { PreviewView(it).apply { this.controller = controller; scaleType = PreviewView.ScaleType.FIT_CENTER } },
                        modifier = Modifier.fillMaxSize(),
                    )
                    Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pose.entries.forEach { p ->
                                FilterChip(
                                    selected = pose == p, onClick = { pose = p },
                                    label = { Text(p.label + if (Photo(today, p) in photos.all) " ✓" else "") },
                                )
                            }
                        }
                        CameraHint(problem ?: "${pose.label}: stand in the same spot and light as last time")
                    }
                    if (busy) {
                        CircularProgressIndicator(Modifier.align(Alignment.BottomCenter).padding(24.dp).size(48.dp))
                    } else {
                        Button(
                            onClick = {
                                busy = true
                                scope.launch {
                                    val saved = try {
                                        val picture = controller.photo()
                                        withContext(Dispatchers.IO) { photos.save(Photo(today, pose), picture) }
                                        true
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Throwable) { // camera or storage error
                                        false
                                    }
                                    busy = false
                                    problem = if (saved) null else "Couldn't take or save the photo. Try again."
                                    if (saved) Pose.entries.getOrNull(pose.ordinal + 1)?.let { pose = it } ?: onClose()
                                }
                            },
                            modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
                        ) { Text("Take ${pose.label.lowercase()} photo") }
                    }
                }
            }
        }
    }
}

/** One photo full size, with delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoScreen(photos: Photos, photo: Photo, today: Int, onClose: () -> Unit) {
    Secure()
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${photo.pose.label} · ${dayText(photo.day, today)}") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { IconButton(onClick = { asking = true }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete photo") } },
            )
        },
    ) { padding ->
        PhotoImage(photos.file(photo), Photos.MAX_SIDE, "${photo.pose.label} photo", Modifier.padding(padding).fillMaxSize(), crop = false)
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Delete this photo?") },
        text = { Text("It's deleted from Vigore and from your backup folder.") },
        confirmButton = {
            TextButton(onClick = { asking = false; scope.launch { withContext(Dispatchers.IO) { photos.delete(photo) }; onClose() } }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
    )
}

/** Two days side by side for one pose; arrows step each side through the days with photos. */
@Composable
fun CompareScreen(photos: Photos, first: Int, second: Int, today: Int, onClose: () -> Unit) {
    var pose by rememberSaveable { mutableStateOf(Pose.FRONT) }
    var a by rememberSaveable { mutableIntStateOf(first) }
    var b by rememberSaveable { mutableIntStateOf(second) }
    val days = photos.all.map { it.day }.distinct().sorted()
    StatScreen("Compare", onClose) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pose.entries.forEach { p -> FilterChip(selected = pose == p, onClick = { pose = p }, label = { Text(p.label) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(a to { d: Int -> a = d }, b to { d: Int -> b = d }).forEach { (day, set) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val i = days.indexOf(day)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { set(days[i - 1]) }, enabled = i > 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Earlier day") }
                        Text(dayText(day, today), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                        IconButton(onClick = { set(days[i + 1]) }, enabled = i in 0 until days.size - 1) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Later day") }
                    }
                    val photo = Photo(day, pose)
                    Box(Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                        if (photo in photos.all) PhotoImage(photos.file(photo), 900, "${pose.label} photo, ${dayText(day, today)}", Modifier.fillMaxSize(), crop = false)
                        else MutedText("No ${pose.label.lowercase()} photo")
                    }
                }
            }
        }
        HorizontalDivider()
        MutedText("Same light, spot and time of day make changes easier to see.")
    }
}
