package io.github.realkhfan.vigore.ui

import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.realkhfan.vigore.data.AiItem
import io.github.realkhfan.vigore.data.AiPhoto
import io.github.realkhfan.vigore.data.Backup
import io.github.realkhfan.vigore.data.Bridge
import io.github.realkhfan.vigore.data.BridgeSettings
import io.github.realkhfan.vigore.data.FoodItem
import io.github.realkhfan.vigore.data.Macros
import io.github.realkhfan.vigore.data.Pairing
import io.github.realkhfan.vigore.data.Photos
import io.github.realkhfan.vigore.data.Store
import io.github.realkhfan.vigore.data.TrayItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Longest side of a photo sent to the AI, as planned: enough to tell foods apart, about 150–300 KB. */
private const val AI_SIDE = 1280

/** Shrunk and re-encoded, which also leaves out all EXIF data (location, device). */
private fun aiJpeg(picture: Bitmap): ByteArray {
    val scale = AI_SIDE.toFloat() / maxOf(picture.width, picture.height)
    val b = if (scale < 1) Bitmap.createScaledBitmap(picture, (picture.width * scale).toInt(), (picture.height * scale).toInt(), true) else picture
    return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}

/** When a picked photo was taken, from its EXIF, if it says. */
private fun takenAt(bytes: ByteArray): LocalDateTime? = try {
    ExifInterface(bytes.inputStream()).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
        ?.let { LocalDateTime.parse(it, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")) }
} catch (e: Exception) { // no or odd EXIF: the add screen's time is used
    null
}

/** A photo ready to send, with the time it's for. */
private class Pending(val jpeg: ByteArray, val preview: Bitmap, val day: Int, val minute: Int)

/** A fingerprint in four lines of eight pairs, easier to compare with the bridge's log. */
private fun grouped(fingerprint: String) = fingerprint.split(':').chunked(8).joinToString("\n") { it.joinToString(":") }

/** "2 waiting · 1 ready to review", or null with nothing queued. */
fun queueText(queue: List<AiPhoto>): String? {
    if (queue.isEmpty()) return null
    val ready = queue.count { it.items != null }
    val failed = queue.count { it.failed }
    val waiting = queue.size - ready - failed
    return listOfNotNull(
        "$ready ready to review".takeIf { ready > 0 }, "$waiting waiting".takeIf { waiting > 0 }, "$failed failed".takeIf { failed > 0 },
    ).joinToString(" · ")
}

/**
 * The add screen's AI tab: take or pick a food photo, add a note, send it to your own AI through the bridge. The
 * answer opens for review; while the AI computer is off the photo waits on the phone.
 */
@Composable
fun AiTab(store: Store, day: Int, minute: Int, onBridge: () -> Unit, onReview: (Long) -> Unit, onQueue: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ai = store.ai
    val queue by produceState(emptyList<AiPhoto>()) { store.log.aiQueue().collect { value = it } }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var sent by rememberSaveable { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    // The photo just sent opens for review as soon as its answer is in.
    LaunchedEffect(queue, sent) { queue.find { it.id == sent && it.items != null }?.let { sent = null; onReview(it.id) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            pending = withContext(Dispatchers.IO) {
                try {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { Backup.readLimited(it, 40 * 1024 * 1024) } ?: return@withContext null
                    val picture = Photos.decode(bytes) ?: return@withContext null
                    val at = takenAt(bytes)?.takeIf { it.toLocalDate().toEpochDay() <= day }
                    Pending(aiJpeg(picture), picture, at?.toLocalDate()?.toEpochDay()?.toInt() ?: day, at?.let { it.hour * 60 + it.minute } ?: minute)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) { // a file the picker offered but that can't be read
                    null
                }
            }
            busy = false
            if (pending == null) Toast.makeText(context, "Vigore couldn't read that picture.", Toast.LENGTH_LONG).show()
        }
    }
    if (ai.settings.pairing == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Log a meal from a photo", style = MaterialTheme.typography.titleMedium)
            MutedText(
                "Your own AI on your computer at home names the foods and estimates grams; Vigore takes the nutrients from " +
                    "BLS, USDA and your foods. Photos go to your Pi's bridge and on to that computer, never to a cloud AI.",
            )
            Button(onClick = onBridge) { Text("Set up the AI bridge") }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CameraPermission("Vigore needs the camera for food photos. They're shrunk, without location data, and sent only to your own bridge.") {
                val controller = rememberCapture(torch = false)
                AndroidView(
                    factory = { PreviewView(it).apply { this.controller = controller; scaleType = PreviewView.ScaleType.FILL_CENTER } },
                    modifier = Modifier.fillMaxSize(),
                )
                CameraHint("The whole plate, from above, with something for scale", Modifier.align(Alignment.TopCenter))
                if (!busy) Button(
                    onClick = {
                        busy = true
                        scope.launch {
                            pending = try {
                                val picture = controller.photo()
                                withContext(Dispatchers.Default) { Pending(aiJpeg(picture), picture, day, minute) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) { // camera error
                                Toast.makeText(context, "Couldn't take the photo. Try again.", Toast.LENGTH_LONG).show()
                                null
                            }
                            busy = false
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp),
                ) { Text("Take photo") }
            }
            if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        if (ai.busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                Text("Choose a photo")
            }
            Box(Modifier.weight(1f))
            val ready = queue.count { it.items != null }
            val text = if (ai.busy != null) "Analysing…" else listOfNotNull("$ready to review".takeIf { ready > 0 }, "${queue.size - ready} waiting".takeIf { queue.size > ready })
                .joinToString(" · ").ifEmpty { null }
            if (text != null) TextButton(onClick = onQueue) { Text(text, maxLines = 1) }
        }
    }
    pending?.let { p ->
        SendDialog(p, onDismiss = { pending = null }) { note ->
            pending = null
            scope.launch {
                sent = ai.add(p.jpeg, p.day, p.minute, note)
                ai.send()
            }
        }
    }
}

@Composable
private fun SendDialog(p: Pending, onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("Send to your AI") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val image = remember(p) { p.preview.asImageBitmap() }
                Image(image, "The photo", Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                OutlinedTextField(
                    note, { if (it.length <= 500) note = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") },
                    placeholder = { Text("ate half, 200 g on the scale, extra oil…") }, maxLines = 3,
                )
                MutedText("For ${dayText(p.day, LocalDateTime.now().toLocalDate().toEpochDay().toInt())} at ${"%02d:%02d".format(p.minute / 60, p.minute % 60)}. You check every food before it's logged.")
            }
        },
        confirmButton = { TextButton(onClick = { onSend(note) }) { Text("Send") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Every queued photo with what it waits for; ready ones open for review. */
@Composable
fun AiQueueScreen(store: Store, today: Int, onReview: (Long) -> Unit, onBridge: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ai = store.ai
    val queue by produceState(emptyList<AiPhoto>()) { store.log.aiQueue().collect { value = it } }
    var discarding by remember { mutableStateOf<AiPhoto?>(null) }
    StatScreen("AI photos", onClose) {
        if (ai.settings.pairing == null) OutlinedButton(onClick = onBridge) { Text("Set up the AI bridge") }
        else if (queue.any { it.items == null && !it.failed }) Button(onClick = ai::send, enabled = ai.busy == null) {
            Text(if (ai.busy != null) "Analysing…" else "Send waiting photos now")
        }
        if (queue.isEmpty()) MutedText("No photos waiting. Take one in the add screen's AI tab.")
        queue.reversed().forEach { photo ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PhotoImage(ai.file(photo.id), 300, "Food photo", Modifier.size(88.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${dayText(photo.day, today)} · ${"%02d:%02d".format(photo.minute / 60, photo.minute % 60)}", style = MaterialTheme.typography.titleSmall)
                        if (photo.note.isNotEmpty()) MutedText("“${photo.note}”")
                        val items = photo.items?.let { AiItem.parse(it) }
                        when {
                            ai.busy == photo.id -> Text("Analysing…", style = MaterialTheme.typography.bodyMedium)
                            items != null -> Button(onClick = { onReview(photo.id) }) { Text(if (items.isEmpty()) "No food found: look" else "Review ${items.size} ${if (items.size == 1) "food" else "foods"}") }
                            photo.failed -> {
                                Text(photo.problem ?: "Failed.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                                OutlinedButton(onClick = { scope.launch { ai.retry(photo.id) } }) { Text("Try again") }
                            }
                            else -> MutedText(photo.problem ?: "Waiting to be sent.")
                        }
                    }
                    IconButton(onClick = { discarding = photo }) { Icon(Icons.Outlined.Close, contentDescription = "Discard this photo") }
                }
            }
        }
        MutedText("Photos stay on the phone until you log or discard what the AI saw, then they're deleted.")
    }
    discarding?.let { photo ->
        AlertDialog(
            onDismissRequest = { discarding = null },
            title = { Text("Discard this photo?") },
            text = { Text("Nothing from it is logged.") },
            confirmButton = {
                TextButton(onClick = { discarding = null; scope.launch { ai.remove(photo.id) } }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { discarding = null }) { Text("Cancel") } },
        )
    }
}

/** One thing the AI saw and the food it became, with the amount to log. */
private data class Found(val ai: AiItem, val options: List<FoodItem>, val food: FoodItem?, val grams: String)

/**
 * What the AI saw, matched to foods: change an amount, swap a food, remove one, then log them all at the photo's
 * time. The AI only gives names and grams; every nutrient comes from the matched food.
 */
@Composable
fun AiReviewScreen(store: Store, id: Long, today: Int, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val photo by produceState<AiPhoto?>(null, id) { value = store.log.aiPhoto(id) }
    var found by remember { mutableStateOf<List<Found>?>(null) }
    var minute by remember { mutableStateOf<Int?>(null) }
    var picking by remember { mutableStateOf(false) }
    var swapping by remember { mutableStateOf<Int?>(null) }
    var logging by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<TrayItem?>(null) } // the saved meal, logged in place of its foods
    LaunchedEffect(photo) {
        val p = photo ?: return@LaunchedEffect
        minute = p.minute
        found = AiItem.parse(p.items ?: return@LaunchedEffect).map { item ->
            val options = store.match(item)
            Found(item, options, options.firstOrNull(), item.grams.toString())
        }
    }
    val day = photo?.day ?: today
    val rows = found.orEmpty()
    val ready = rows.mapNotNull { r -> r.food?.let { f -> parseNumber(r.grams, 1.0..5000.0)?.let { TrayItem(f, it) } } }
    StatScreen("Review photo", onClose) {
        val p = photo
        if (p == null || found == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@StatScreen
        }
        PhotoImage(store.ai.file(id), 900, "Food photo", Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${dayText(day, today)} at", style = MaterialTheme.typography.bodyLarge)
            TextButton(onClick = { picking = true }) { Text("%02d:%02d".format(minute!! / 60, minute!! % 60), fontWeight = FontWeight.Medium) }
        }
        if (p.note.isNotEmpty()) MutedText("Your note: “${p.note}”")
        if (rows.isEmpty()) MutedText("The AI found no food in this photo.")
        rows.forEachIndexed { i, r ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 12.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MutedText(
                            "AI: ${listOf(r.ai.nameDe, r.ai.nameEn).filter { it.isNotEmpty() }.distinct().joinToString(" · ")}" +
                                (if (r.ai.preparation != "other") ", ${r.ai.preparation}" else "") + (r.ai.confidence?.let { ", ${whole(it * 100)} % sure" } ?: ""),
                            Modifier.weight(1f),
                        )
                        IconButton(onClick = { found = rows.filterIndexed { j, _ -> j != i } }, enabled = saved == null) { Icon(Icons.Outlined.Close, contentDescription = "Remove ${r.food?.name ?: r.ai.nameEn}") }
                    }
                    Row(Modifier.fillMaxWidth().clickable(enabled = saved == null) { swapping = i }.heightIn(min = 48.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.food?.name ?: "No food found: choose one", style = MaterialTheme.typography.bodyLarge, color = if (r.food == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            r.food?.let { MutedText(it.source.label) }
                        }
                        Text("Change", color = if (saved == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    }
                    Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val unit = r.food?.unit ?: "g"
                        NumberField(r.grams, { g -> found = rows.mapIndexed { j, x -> if (j == i) x.copy(grams = g) else x } }, "Amount", Modifier.weight(1f), unit, error = parseNumber(r.grams, 1.0..5000.0) == null, enabled = saved == null)
                        val g = parseNumber(r.grams, 1.0..5000.0)
                        if (r.food != null && g != null) Macros.of(r.food.per100.times(g / 100)).let { m ->
                            Text("${whole(m.kcal)} kcal\nP ${whole(m.protein)} · F ${whole(m.fat)} · C ${whole(m.carbs)}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (ready.isNotEmpty()) {
            val total = ready.sumOf { it.item.macros.kcal * it.grams / 100 }
            Text("Together ${whole(total)} kcal", style = MaterialTheme.typography.titleMedium)
        }
        val meal = saved
        meal?.let { MutedText("Saved as “${it.item.name}”. Find it in Library and search next time; you can rename or change it there. “Log meal” logs ${if (it.portion != null) "one serving" else "it"} as one entry.") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { logging = true; scope.launch { store.log(meal?.let(::listOf) ?: ready, day, minute!!); store.ai.remove(id); onClose() } },
                enabled = (meal != null || ready.isNotEmpty()) && !logging,
            ) { Text(if (meal != null) "Log meal" else "Log ${ready.size} ${if (ready.size == 1) "food" else "foods"}") }
            if (meal == null) TextButton(onClick = { naming = true }, enabled = ready.isNotEmpty() && !logging) { Text("Save as meal") }
            TextButton(onClick = { scope.launch { store.ai.remove(id); onClose() } }) { Text("Discard photo") }
        }
        if (ready.size < rows.size) MutedText("Foods without a match or a valid amount aren't logged${if (meal == null) " or saved" else ""}.")
        MutedText("The AI's grams are estimates; a scale or the package beats them. The photo is deleted once you log or discard; a saved meal stays.")
    }
    if (picking) minute?.let { m -> TimeDialog(m, onDismiss = { picking = false }) { picking = false; minute = it } }
    if (naming) RecipeNameDialog(
        ready.size, 0, { naming = false }, title = "Save as meal",
        initial = rows.filter { it.food != null }.map { it.ai.nameEn.ifEmpty { it.ai.nameDe } }.filter { it.isNotEmpty() }.distinct().joinToString(", ").replaceFirstChar { it.uppercase() },
        hint = "Photographed the whole batch? Enter how many servings it makes.",
    ) { name, servings ->
        naming = false
        scope.launch { saved = store.saveRecipe(name, servings, ready) }
    }
    swapping?.let { i ->
        val r = rows.getOrNull(i) ?: return@let
        SwapDialog(store, r.options, listOf(r.ai.nameDe, r.ai.nameEn).firstOrNull { it.isNotEmpty() } ?: "", onDismiss = { swapping = null }) { f ->
            swapping = null
            found = rows.mapIndexed { j, x -> if (j == i) x.copy(food = f) else x }
        }
    }
}

/** The other matches, or a search of your own. */
@Composable
private fun SwapDialog(store: Store, options: List<FoodItem>, start: String, onDismiss: () -> Unit, onPick: (FoodItem) -> Unit) {
    var query by remember { mutableStateOf(start) }
    val results by produceState(options, query) {
        if (query.isBlank() || query == start) { value = options; return@produceState }
        delay(250)
        value = store.search(query).take(20)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose the food") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true)
                Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                    if (results.isEmpty()) MutedText("Nothing found. Try another word, German or English.")
                    results.forEach { f ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(f) }.heightIn(min = 48.dp).padding(vertical = 6.dp)) {
                            Text(f.name, style = MaterialTheme.typography.bodyLarge)
                            MutedText("${f.source.label} · ${whole(f.macros.kcal)} kcal per 100 ${f.unit}")
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Pairing with vigore-bridge: the address, the token from its log, and the certificate's fingerprint, compared by
 * you before the token is ever sent. The token stays on this phone, out of the backup.
 */
@Composable
fun BridgeScreen(settings: BridgeSettings, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val paired = settings.pairing
    var host by rememberSaveable { mutableStateOf(paired?.host ?: BridgeSettings.HOST) }
    var port by rememberSaveable { mutableStateOf((paired?.port ?: BridgeSettings.PORT).toString()) }
    var token by remember { mutableStateOf("") }
    var seen by remember { mutableStateOf<String?>(null) } // the fingerprint to compare
    var message by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(paired == null) }
    val portNumber = port.toIntOrNull()?.takeIf { it in 1..65535 }
    val hostOk = host.isNotBlank() && host.all { it.isLetterOrDigit() || it in ".-:" }

    fun test(p: Pairing) = scope.launch {
        working = true
        message = withContext(Dispatchers.IO) { Bridge.status(p) }.fold(
            { "Connected: vigore-bridge ${it.version}, ${it.provider} ${it.model}. " + if (it.aiReachable) "Your AI computer is on." else "Your AI computer is off or unreachable right now." },
            { it.message },
        )
        working = false
    }

    StatScreen("AI bridge", onClose, secure = true) {
        MutedText(
            "Vigore sends food photos to vigore-bridge on your Pi, which asks the AI on your computer. The bridge's log " +
                "shows the pairing token and its certificate's SHA-256.",
        )
        if (paired != null && !editing) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Paired with ${paired.host}:${paired.port}", style = MaterialTheme.typography.titleMedium)
                    Text(grouped(paired.fingerprint), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { test(paired) }, enabled = !working) { Text("Test connection") }
                        OutlinedButton(onClick = { editing = true; message = null }) { Text("Pair again") }
                        TextButton(onClick = { settings.save(null); editing = true; message = null }) { Text("Forget") }
                    }
                }
            }
        } else {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(host, { host = it.trim(); seen = null }, Modifier.fillMaxWidth(), label = { Text("Address") }, singleLine = true, isError = !hostOk)
                    OutlinedTextField(
                        port, { port = it.filter(Char::isDigit).take(5); seen = null }, Modifier.fillMaxWidth(), label = { Text("Port") }, singleLine = true,
                        isError = portNumber == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        token, { token = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Pairing token") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    val fp = seen
                    if (fp == null) {
                        Button(
                            onClick = {
                                working = true
                                message = null
                                scope.launch {
                                    seen = withContext(Dispatchers.IO) { Bridge.fingerprintAt(host, portNumber!!) }
                                    if (seen == null) message = "Nothing answered at $host:$port. Is the bridge running, and is the phone on your network or VPN?"
                                    working = false
                                }
                            },
                            enabled = hostOk && portNumber != null && token.length >= 32 && !working,
                        ) { Text("Connect") }
                    } else {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Compare this with \"certificate SHA-256\" in the bridge's log:", style = MaterialTheme.typography.bodyMedium)
                                Text(grouped(fp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = {
                                        val p = Pairing(host, portNumber!!, token, fp)
                                        settings.save(p)
                                        editing = false
                                        seen = null
                                        token = ""
                                        test(p)
                                    }) { Text("It matches") }
                                    TextButton(onClick = {
                                        seen = null
                                        message = "Not paired. If the bridge's log shows another fingerprint, something else answered at that address."
                                    }) { Text("It doesn't") }
                                }
                            }
                        }
                    }
                    if (token.isNotEmpty() && token.length < 32) MutedText("The token is 43 characters long; copy all of it.")
                }
            }
        }
        if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}
