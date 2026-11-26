package io.github.realkhfan.vigore.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/** Everything Vigore keeps: what a backup holds. */
data class Snapshot(
    val entries: List<Entry> = emptyList(),
    val foods: List<CustomFood> = emptyList(),
    val weighIns: List<WeighIn> = emptyList(),
    val coach: CoachData = CoachData(),
    val favourites: List<Favourite> = emptyList(),
    val portions: List<Portion> = emptyList(),
    val recipes: List<Recipe> = emptyList(),
    val ingredients: List<Ingredient> = emptyList(),
    val incompleteDays: List<IncompleteDay> = emptyList(),
    val measurements: List<Measurement> = emptyList(),
    val water: List<WaterDay> = emptyList(),
    val steps: List<StepDay> = emptyList(),
    val workouts: List<Workout> = emptyList(),
    val sets: List<WorkoutSet> = emptyList(),
    val customExercises: List<CustomExercise> = emptyList(),
) {
    val isEmpty get() = entries.isEmpty() && foods.isEmpty() && weighIns.isEmpty() && coach.profile == null && recipes.isEmpty()
}

/** A backup found in a folder, and when it was written. */
data class Found(val data: Snapshot, val savedAt: Long, val folderName: String)

/**
 * The backup file: plain JSON, so it can be read without Vigore. Format 6 (0.8) reads formats 1 (0.1), 2 (0.2, 0.3),
 * 3 (0.4), 4 (0.5) and 5 (0.6, 0.7) too. Progress photos are files beside it, in a "photos" folder.
 */
object BackupFormat {
    private const val FORMAT = 8

    fun encode(s: Snapshot): String = JSONObject()
        .put("app", "vigore").put("format", FORMAT)
        .put("coach", CoachFormat.encode(s.coach))
        .put("entries", JSONArray(s.entries.map {
            JSONArray(listOf(it.id, it.day, it.minute, it.name, it.food, it.grams, it.unit, it.per100.encode(), it.portion ?: NULL, it.portionGrams ?: NULL, it.parts ?: NULL, it.meal ?: NULL))
        }))
        .put("foods", JSONArray(s.foods.map { JSONArray(listOf(it.id, it.name, it.unit, it.serving ?: NULL, it.per100.encode(), it.barcode ?: NULL)) }))
        .put("weighIns", JSONArray(s.weighIns.map { JSONArray(listOf(it.day, it.kg)) }))
        .put("favourites", JSONArray(s.favourites.map { it.food }))
        .put("portions", JSONArray(s.portions.map { JSONArray(listOf(it.food, it.name, it.grams)) }))
        .put("recipes", JSONArray(s.recipes.map { JSONArray(listOf(it.id, it.name, it.servings ?: NULL, it.cookedGrams ?: NULL, it.notes)) }))
        .put("ingredients", JSONArray(s.ingredients.map { i -> JSONArray(listOf(i.recipe, i.pos)).also { a -> Recipes.row(i).let { r -> for (k in 0 until r.length()) a.put(r.get(k)) } } }))
        .put("incompleteDays", JSONArray(s.incompleteDays.map { it.day }))
        .put("measurements", JSONArray(s.measurements.map { JSONArray(listOf(it.day, it.kind, it.value)) }))
        .put("water", JSONArray(s.water.map { JSONArray(listOf(it.day, it.ml)) }))
        .put("steps", JSONArray(s.steps.map { JSONArray(listOf(it.day, it.steps)) }))
        .put("workouts", JSONArray(s.workouts.map { JSONArray(listOf(it.id, it.day, it.start, it.end ?: NULL, it.notes, it.planDay ?: NULL)) }))
        .put("sets", JSONArray(s.sets.map { JSONArray(listOf(it.id, it.workout, it.exercise, it.name, it.pos, it.n, it.kg ?: NULL, it.reps ?: NULL, it.rir ?: NULL, it.warmup, it.done)) }))
        .put("customExercises", JSONArray(s.customExercises.map { JSONArray(listOf(it.id, it.name, it.equipment, it.muscle)) }))
        .toString(1)

    /** The data in a backup file, or null if it isn't one or anything in it is out of range. */
    fun decode(bytes: ByteArray?): Snapshot? = try {
        val o = JSONObject(bytes!!.toString(Charsets.UTF_8))
        val format = o.getInt("format")
        require(o.getString("app") == "vigore" && format in 1..FORMAT)
        fun rows(key: String) = (o.optJSONArray(key) ?: JSONArray().also { require(format == 1) }).let { a -> List(a.length()) { a.getJSONArray(it) } }
        fun list(key: String) = (o.optJSONArray(key) ?: JSONArray().also { require(format == 1) }).let { a -> List(a.length()) { a.get(it) } }
        fun strings(key: String) = o.optJSONObject(key)?.let { j -> j.keys().asSequence().associateWith { j.getString(it) } }
        // Not optString/optDouble: JSONArray's own would win and give "" and NaN for missing values.
        fun JSONArray.stringOrNull(i: Int) = if (length() <= i || isNull(i)) null else getString(i)
        fun JSONArray.doubleOrNull(i: Int) = if (length() <= i || isNull(i)) null else getDouble(i)
        val coach = if (format >= 3) CoachFormat.decode(o.getJSONObject("coach"), DAYS) else CoachFormat.fromOld(
            strings("profile")?.let { requireNotNull(Profile.from(it)) }, strings("targets")?.let { requireNotNull(Targets.from(it)) },
        )
        val entries = rows("entries").map { r ->
            // The meal name came in format 8.
            Entry(r.getLong(0), r.getInt(1), r.getInt(2), r.getString(3), r.getString(4), r.getDouble(5), r.getString(6), nutrients(r.getString(7)), r.stringOrNull(8), r.doubleOrNull(9), r.stringOrNull(10), if (format < 8) null else r.stringOrNull(11))
                .also {
                    require(it.meal == null || it.meal.length in 1..MEAL)
                    require(it.id > 0 && it.day in DAYS && it.minute in 0..1439 && it.name.length in 1..NAME && it.food.length in 1..NAME && it.grams > 0 && it.grams <= Nutrients.MAX && it.unit in UNITS)
                    require(Recipes.checkPortion(it.portion, it.portionGrams) && (it.parts == null || Recipes.decodeParts(it.parts) != null))
                }
        }
        val foods = rows("foods").map { r ->
            CustomFood(r.getLong(0), r.getString(1), r.getString(2), if (r.isNull(3)) null else r.getDouble(3), nutrients(r.getString(4)), r.stringOrNull(5))
                .also { f -> require(f.id > 0 && f.name.length in 1..NAME && f.unit in UNITS && f.serving.let { it == null || it > 0 && it <= Nutrients.MAX } && f.barcode.let { it == null || OpenFoodFacts.isBarcode(it) }) }
        }
        val weighIns = rows("weighIns").map { r -> WeighIn(r.getInt(0), r.getDouble(1)).also { require(it.day in DAYS && it.kg in 20.0..400.0) } }
        val favourites = list("favourites").map { Favourite((it as String).also { f -> require(f.length in 1..NAME) }) }
        val portions = rows("portions").map { r -> Portion(r.getString(0), r.getString(1), r.getDouble(2)).also { require(it.food.length in 1..NAME && Recipes.checkPortion(it.name, it.grams)) } }
        val recipes = rows("recipes").map { r ->
            Recipe(r.getLong(0), r.getString(1), r.doubleOrNull(2), r.doubleOrNull(3), r.getString(4)).also {
                require(it.id > 0 && it.name.length in 1..NAME && it.notes.length <= ShareFormat.NOTES)
                require(listOfNotNull(it.servings, it.cookedGrams).all { v -> v > 0 && v <= Nutrients.MAX })
            }
        }
        val recipeIds = recipes.map { it.id }.toSet()
        val ingredients = rows("ingredients").map { r ->
            val rest = JSONArray().also { a -> for (k in 2 until r.length()) a.put(r.get(k)) }
            Recipes.ingredient(rest, r.getLong(0), r.getInt(1)).also { require(it.recipe in recipeIds && it.pos >= 0) }
        }
        val incomplete = list("incompleteDays").map { IncompleteDay((it as Number).toInt().also { d -> require(d in DAYS) }) }
        val measurements = if (format < 4) emptyList() else rows("measurements").map { r ->
            Measurement(r.getInt(0), r.getString(1), r.getDouble(2)).also { m -> require(m.day in DAYS && Measure.entries.any { it.name == m.kind && m.value in it.range }) }
        }
        require(measurements.distinctBy { it.day to it.kind }.size == measurements.size)
        val water = if (format < 5) emptyList() else rows("water").map { r -> WaterDay(r.getInt(0), r.getInt(1)).also { require(it.day in DAYS && it.ml in 0..WATER_MAX) } }
        val steps = if (format < 5) emptyList() else rows("steps").map { r -> StepDay(r.getInt(0), r.getInt(1)).also { require(it.day in DAYS && it.steps in 0..STEPS_MAX) } }
        require(water.distinctBy { it.day }.size == water.size && steps.distinctBy { it.day }.size == steps.size)
        fun JSONArray.unlessNull(i: Int) = if (isNull(i)) null else this
        val workouts = if (format < 6) emptyList() else rows("workouts").map { r ->
            // The plan day came in format 7.
            Workout(r.getLong(0), r.getInt(1), r.getLong(2), r.unlessNull(3)?.getLong(3), r.getString(4).take(NOTES), if (format < 7) null else r.unlessNull(5)?.getInt(5))
                .also { require(it.day in DAYS && (it.end ?: it.start) >= it.start) }
        }
        val sets = if (format < 6) emptyList() else rows("sets").map { r ->
            WorkoutSet(
                r.getLong(0), r.getLong(1), r.getString(2), r.getString(3).take(NAME), r.getInt(4), r.getInt(5), r.unlessNull(6)?.getDouble(6), r.unlessNull(7)?.getInt(7),
                r.unlessNull(8)?.getInt(8), r.getBoolean(9), r.getBoolean(10),
            ).also { require((it.kg ?: 0.0) in 0.0..KG_MAX && (it.reps ?: 0) in 0..REPS_MAX && (it.rir ?: 0) in 0..10) }
        }
        val customExercises = if (format < 6) emptyList() else rows("customExercises").map { r ->
            CustomExercise(r.getLong(0), r.getString(1).take(NAME), r.getString(2), r.getString(3)).also { require(it.name.isNotBlank() && it.equipment in Exercises.EQUIPMENT && it.muscle in Exercises.MUSCLES) }
        }
        val workoutIds = workouts.map { it.id }.toSet()
        require(workoutIds.size == workouts.size && sets.distinctBy { it.id }.size == sets.size && sets.all { it.workout in workoutIds })
        require(customExercises.distinctBy { it.id }.size == customExercises.size)
        require(entries.distinctBy { it.id }.size == entries.size && foods.distinctBy { it.id }.size == foods.size && weighIns.distinctBy { it.day }.size == weighIns.size)
        require(recipes.distinctBy { it.id }.size == recipes.size && ingredients.distinctBy { it.recipe to it.pos }.size == ingredients.size)
        require(portions.distinctBy { it.food to it.name }.size == portions.size && favourites.distinct().size == favourites.size)
        Snapshot(entries, foods, weighIns, coach, favourites, portions, recipes, ingredients, incomplete.distinct(), measurements, water, steps, workouts, sets, customExercises)
    } catch (e: Exception) { // not JSON, wrong shape or a value out of range: not a backup we can use
        null
    }

    private fun nutrients(s: String) = requireNotNull(Nutrients.decode(s))
    private val NULL = JSONObject.NULL

    private val DAYS = 0..100_000 // 1970 to 2243
    const val WATER_MAX = 20_000 // ml a day
    const val STEPS_MAX = 200_000 // a day; ultramarathons stay well under
    const val KG_MAX = 1000.0 // a set's weight
    const val REPS_MAX = 1000
    const val NOTES = 2000
    const val MEAL = 40 // a meal name
    val UNITS = setOf("g", "ml")
    const val NAME = 200
}

/**
 * Keeps a copy of all data in a folder the user picked with the system picker (no storage permission needed),
 * rewritten after changes, so they can back that folder up however they like. Kotoba's pattern.
 * Reads and writes touch storage: call them off the main thread.
 */
class Backup(private val context: Context, private val prefs: SharedPreferences) {
    /** The picked folder (a document tree), or null. */
    var folder: Uri? by mutableStateOf(prefs.getString(FOLDER, null)?.toUri())
        private set
    var folderName by mutableStateOf(prefs.getString(NAME, null).orEmpty())
        private set
    var savedAt by mutableLongStateOf(prefs.getLong(SAVED, 0L))
        private set

    /** True when the last copy failed: the folder was deleted, the card removed, or access was lost. */
    var failing by mutableStateOf(false)
        private set

    /** The user has chosen a folder or said "Not now" to the question on first start. */
    var asked by mutableStateOf(prefs.getBoolean(ASKED, false))
        private set

    @Volatile private var file: Uri? = null

    init {
        // Access to a folder doesn't survive a reinstall or a move to a new phone: forget it then, so the app asks again.
        val f = folder
        if (f != null && context.contentResolver.persistedUriPermissions.none { it.uri == f && it.isWritePermission }) {
            folder = null
            asked = false
            prefs.edit { remove(FOLDER); remove(NAME); putBoolean(ASKED, false) }
        }
    }

    fun notNow() {
        asked = true
        prefs.edit { putBoolean(ASKED, true) }
    }

    /** The backup in [tree], or null if there is none or it isn't a Vigore backup. */
    fun read(tree: Uri): Found? = try {
        findFile(tree)?.let { (uri, modified) ->
            context.contentResolver.openInputStream(uri)?.use { BackupFormat.decode(readLimited(it)) }?.let { Found(it, modified, nameOf(tree)) }
        }
    } catch (e: Exception) { // a provider can fail in many ways; there just is no backup to offer then
        null
    }

    /** Starts copying into [tree] and keeps access to it across restarts. False if the folder can't be used. */
    fun use(tree: Uri): Boolean {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(tree, flags)
        } catch (e: SecurityException) {
            return false // the provider doesn't let apps keep access; the caller says so
        }
        folder?.takeIf { it != tree }?.let { release(it) }
        val name = nameOf(tree)
        file = null
        folder = tree
        folderName = name
        asked = true
        failing = false
        prefs.edit { putString(FOLDER, tree.toString()); putString(NAME, name); putBoolean(ASKED, true) }
        return true
    }

    /** Stops copying. The file already in the folder stays there. */
    fun stop() {
        folder?.let { release(it) }
        folder = null
        file = null
        failing = false
        prefs.edit { remove(FOLDER); remove(NAME) }
    }

    /** Writes [text] as the backup file. */
    fun write(text: String) {
        val tree = folder ?: return
        // A cached file may have been deleted by the user; look it up again once before giving up.
        val ok = writeTo(tree, text, cached = true) || writeTo(tree, text, cached = false)
        failing = !ok
        if (ok) {
            savedAt = System.currentTimeMillis()
            prefs.edit { putLong(SAVED, savedAt) }
        }
    }

    private fun writeTo(tree: Uri, text: String, cached: Boolean): Boolean = try {
        val target = file.takeIf { cached } ?: findFile(tree)?.first ?: DocumentsContract.createDocument(
            context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
            "application/json", FILE_NAME,
        )
        // shortcut: the copy is rewritten in place (most providers can't rename atomically); a crash mid-write leaves
        // a short copy until the next save, while the phone's own database stays whole. Revisit if copies get large.
        context.contentResolver.openOutputStream(target!!, "wt")!!.use { it.write(text.toByteArray()) }
        file = target
        true
    } catch (e: Exception) { // SecurityException, FileNotFoundException, IllegalArgumentException, NPE from a missing provider ...
        file = null
        false
    }

    private fun findFile(tree: Uri): Pair<Uri, Long>? =
        children(tree, DocumentsContract.getTreeDocumentId(tree))[FILE_NAME]?.let { it.uri to it.modified }

    private class Child(val uri: Uri, val id: String, val modified: Long, val isFolder: Boolean)

    /** The documents in the folder [parentId] of [tree], by name. */
    private fun children(tree: Uri, parentId: String): Map<String, Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_MIME_TYPE)
        val found = mutableMapOf<String, Child>()
        context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                found[c.getString(1)] = Child(DocumentsContract.buildDocumentUriUsingTree(tree, id), id, c.getLong(2), c.getString(3) == Document.MIME_TYPE_DIR)
            }
        }
        return found
    }

    /** The "photos" folder in [tree]; made if [create] and missing. */
    private fun photoFolder(tree: Uri, create: Boolean): Child? {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        children(tree, rootId)[PHOTOS]?.takeIf { it.isFolder }?.let { return it }
        if (!create) return null
        val made = DocumentsContract.createDocument(
            context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, rootId), Document.MIME_TYPE_DIR, PHOTOS,
        ) ?: return null
        return Child(made, DocumentsContract.getDocumentId(made), 0, true)
    }

    /**
     * Copies the [photos] the folder doesn't have yet into its "photos" folder. Never deletes there: a new phone
     * without photos can't wipe the backup's. False if it failed, which shows as a failed backup.
     */
    fun copyPhotos(photos: List<File>): Boolean {
        val tree = folder ?: return true
        if (photos.isEmpty()) return true
        val ok = try {
            photoFolder(tree, create = true)?.let { dir ->
                val there = children(tree, dir.id).keys
                photos.filter { it.name !in there }.all { copyPhoto(dir.uri, it) }
            } ?: false
        } catch (e: Exception) { // see writeTo
            false
        }
        if (!ok) failing = true
        return ok
    }

    private fun copyPhoto(dir: Uri, f: File): Boolean {
        val doc = DocumentsContract.createDocument(context.contentResolver, dir, "image/jpeg", f.name) ?: return false
        return try {
            context.contentResolver.openOutputStream(doc, "wt")!!.use { out -> f.inputStream().use { it.copyTo(out) } }
            true
        } catch (e: Exception) { // a half copy would count as copied next time: remove it
            try { DocumentsContract.deleteDocument(context.contentResolver, doc) } catch (e2: Exception) { }
            false
        }
    }

    /** Deletes one photo from the backup folder, after the user deleted it in Vigore. */
    fun deletePhoto(name: String) {
        val tree = folder ?: return
        try {
            val dir = photoFolder(tree, create = false) ?: return
            children(tree, dir.id)[name]?.let { DocumentsContract.deleteDocument(context.contentResolver, it.uri) }
        } catch (e: Exception) { // gone already, or no access: the next restore brings it back, nothing is lost
        }
    }

    /** Copies the backup's photos that [into] doesn't have; the phone's own photos stay. Returns how many. */
    fun restorePhotos(into: File): Int {
        val tree = folder ?: return 0
        return try {
            val dir = photoFolder(tree, create = false) ?: return 0
            into.mkdirs()
            children(tree, dir.id).filter { (name, c) -> !c.isFolder && Photo.parse(name) != null && !File(into, name).exists() }.count { (name, c) ->
                // Only Vigore's own names, at most 20 MB each: the folder is shared with whatever else syncs it.
                val bytes = context.contentResolver.openInputStream(c.uri)?.use { readLimited(it, PHOTO_LIMIT) } ?: return@count false
                val tmp = File(into, "$name.tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(File(into, name))
            }
        } catch (e: Exception) { // provider trouble: whatever was copied stays
            0
        }
    }

    private fun nameOf(tree: Uri): String = try {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        context.contentResolver.query(doc, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) {
        null
    } ?: "the chosen folder"

    private fun release(tree: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: SecurityException) {
            // Already gone.
        }
    }

    companion object {
        const val FILE_NAME = "vigore-backup.json"
        const val PHOTOS = "photos"
        private const val PHOTO_LIMIT = 20 * 1024 * 1024
        private const val FOLDER = "folder"
        private const val NAME = "folderName"
        private const val SAVED = "savedAt"
        private const val ASKED = "asked"
        private const val LIMIT = 32 * 1024 * 1024 // a year of logging is roughly 1–2 MB

        /** Reads at most [limit] bytes; null for anything bigger, which can't be a Vigore backup. */
        fun readLimited(input: InputStream, limit: Int = LIMIT): ByteArray? {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > limit) return null
                out.write(buffer, 0, n)
            }
        }
    }
}
