package io.github.realkhfan.vigore.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import io.github.realkhfan.vigore.data.Backup
import io.github.realkhfan.vigore.data.Macros
import io.github.realkhfan.vigore.data.Nutrient
import io.github.realkhfan.vigore.data.Recipes
import io.github.realkhfan.vigore.data.ShareFormat
import io.github.realkhfan.vigore.data.Shared
import io.github.realkhfan.vigore.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Sends one of your foods or recipes ([ref]) as a small .vigore.json file through Android's share sheet. */
suspend fun shareFood(context: Context, store: Store, ref: String) {
    val shared = store.shared(ref) ?: return
    val name = when (shared) { is Shared.Food -> shared.food.name; is Shared.Dish -> shared.recipe.name }
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // only the latest shared file is kept
        File(dir, name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "food" }.take(60) + ".vigore.json")
            .apply { writeText(ShareFormat.encode(shared)) }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
    val send = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Share $name"))
}

/** Picking a shared food or recipe file, checking it, and saving it as your own after asking. Returns the starter. */
@Composable
fun rememberImport(store: Store): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<Shared?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use { Backup.readLimited(it, 256 * 1024) }
                } catch (e: Exception) { // the provider failed or the file is gone: nothing to import
                    null
                }
            }
            found = ShareFormat.decode(bytes)
            if (found == null) Toast.makeText(context, "That isn't a Vigore food or recipe file.", Toast.LENGTH_LONG).show()
        }
    }
    found?.let { s ->
        AlertDialog(
            onDismissRequest = { found = null },
            title = { Text("Import ${when (s) { is Shared.Food -> "food"; is Shared.Dish -> "recipe" }}?") },
            text = {
                Text(
                    when (s) {
                        is Shared.Food -> "“${s.food.name}”: ${whole(s.food.per100[Nutrient.ENERGY].takeIf { !it.isNaN() } ?: 0.0)} kcal per 100 ${s.food.unit}" +
                            if (s.portions.isNotEmpty()) ", with ${s.portions.size} ${if (s.portions.size == 1) "unit" else "units"}." else "."
                        is Shared.Dish -> "“${s.recipe.name}”: ${s.ingredients.size} ingredients, ${whole(Macros.of(Recipes.total(s.ingredients)).kcal)} kcal in all."
                    } + " It's saved as your own, and you can change it afterwards.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    found = null
                    scope.launch { store.import(s); Toast.makeText(context, "Imported. It's in Library.", Toast.LENGTH_SHORT).show() }
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { found = null }) { Text("Cancel") } },
        )
    }
    return { pick.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
}
