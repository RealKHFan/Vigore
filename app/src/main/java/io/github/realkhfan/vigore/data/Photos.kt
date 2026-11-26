package io.github.realkhfan.vigore.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeParseException

enum class Pose(val label: String) { FRONT("Front"), SIDE("Side"), BACK("Back") }

/** A progress photo: one per pose and day, named by both, so the backup folder sorts by date. */
data class Photo(val day: Int, val pose: Pose) {
    val name get() = "${LocalDate.ofEpochDay(day.toLong())}-${pose.name.lowercase()}.jpg"

    companion object {
        private val NAME = Regex("""(\d{4}-\d{2}-\d{2})-(front|side|back)\.jpg""")

        fun parse(name: String): Photo? = NAME.matchEntire(name)?.let { m ->
            try {
                Photo(LocalDate.parse(m.groupValues[1]).toEpochDay().toInt(), Pose.valueOf(m.groupValues[2].uppercase()))
            } catch (e: DateTimeParseException) { // 2026-02-30 and the like
                null
            }
        }
    }
}

/**
 * Progress photos in the app's private files (never the gallery): JPEGs re-encoded on the phone, so no camera or
 * location data stays in them. File work touches storage: call off the main thread, except [all].
 */
class Photos(val dir: File) {
    var all by mutableStateOf(load())
        private set

    /** Called after a photo is saved, e.g. to copy it to the backup folder. */
    var onSaved: (() -> Unit)? = null

    /** Called with a deleted photo's file name, so the backup copy goes too. */
    var onDeleted: ((String) -> Unit)? = null

    fun file(p: Photo) = File(dir, p.name)

    fun save(p: Photo, picture: Bitmap) {
        dir.mkdirs()
        // Written beside and renamed, so a crash never leaves half a photo under the real name.
        val tmp = File(dir, "${p.name}.tmp")
        tmp.writeBytes(encode(picture))
        if (!tmp.renameTo(file(p))) { tmp.delete(); error("Couldn't save the photo") }
        reload()
        onSaved?.invoke()
    }

    fun delete(p: Photo) {
        file(p).delete()
        reload()
        onDeleted?.invoke(p.name)
    }

    /** Reads the folder again, e.g. after photos were restored from a backup. */
    fun reload() { all = load() }

    private fun load(): List<Photo> = dir.listFiles().orEmpty().mapNotNull { Photo.parse(it.name) }.sortedWith(compareBy({ it.day }, { it.pose }))

    companion object {
        /** Long side of a saved photo: plenty for comparing, about 300–500 KB each. */
        const val MAX_SIDE = 1600

        /** Shrunk to [MAX_SIDE] and encoded as a new JPEG, which carries no EXIF data. */
        fun encode(picture: Bitmap): ByteArray {
            val scale = MAX_SIDE.toFloat() / maxOf(picture.width, picture.height)
            val b = if (scale < 1) Bitmap.createScaledBitmap(picture, (picture.width * scale).toInt(), (picture.height * scale).toInt(), true) else picture
            return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        }

        /**
         * A picture from another app (the photo picker), upright and sampled down to about [MAX_SIDE]; null if it
         * isn't an image Android can read.
         */
        fun decode(bytes: ByteArray): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            // shortcut: mirrored orientations (rare, some front cameras) stay mirrored; handle them if one turns up.
            val turn = try {
                when (ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } catch (e: Exception) { // no or broken EXIF: take it as it is
                0
            }
            return if (turn == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
        }

        /** A saved photo at about [side] px on its long side, for thumbnails; null if the file is gone. */
        fun thumbnail(file: File, side: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= side) sample *= 2
            return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}
