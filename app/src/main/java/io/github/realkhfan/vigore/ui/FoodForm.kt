package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.BackupFormat
import io.github.realkhfan.vigore.data.CustomFood
import io.github.realkhfan.vigore.data.Nutrient
import io.github.realkhfan.vigore.data.Nutrients
import io.github.realkhfan.vigore.data.OpenFoodFacts
import kotlin.math.abs

/** Sodium in mg per g of salt (salt = sodium × 2.5). */
private const val SODIUM_PER_SALT = 400.0

/** The fields of an EU nutrition label, per 100 g or 100 ml. Optional ones left empty stay unknown. */
private val LABEL = listOf(
    Triple(Nutrient.ENERGY, "Energy", true), Triple(Nutrient.FAT, "Fat", true), Triple(Nutrient.SATURATED, "of which saturates", false),
    Triple(Nutrient.CARBS, "Carbohydrate", true), Triple(Nutrient.SUGARS, "of which sugars", false), Triple(Nutrient.FIBRE, "Fibre", false),
    Triple(Nutrient.PROTEIN, "Protein", true), Triple(Nutrient.SODIUM, "Salt", false),
)

/** A label value as typed: salt with two decimals ("0.03"), the rest with one. */
private fun fieldText(n: Nutrient, v: Double) = if (n == Nutrient.SODIUM) inputText(v / SODIUM_PER_SALT, 2) else inputText(v)

/**
 * Making or changing one of your own foods, from its label. A new food can start from [initial]: a scanned barcode
 * (and Open Food Facts' name), so the next scan finds it, or a product being fixed. [note] says where it came from.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodFormScreen(
    food: CustomFood?,
    onSave: (CustomFood) -> Unit,
    onDelete: (CustomFood) -> Unit,
    onClose: () -> Unit,
    initial: CustomFood? = null,
    note: String? = null,
    onShare: (() -> Unit)? = null,
    canReadLabel: Boolean = LabelReader.available,
) {
    val start = food ?: initial
    var name by rememberSaveable { mutableStateOf(start?.name ?: "") }
    var barcode by rememberSaveable { mutableStateOf(start?.barcode ?: "") }
    var unit by rememberSaveable { mutableStateOf(start?.unit ?: "g") }
    var serving by rememberSaveable { mutableStateOf(start?.serving?.let { inputText(it) } ?: "") }
    val fields = LABEL.map { (n, _, _) ->
        rememberSaveable(n) { mutableStateOf(start?.per100?.get(n)?.takeUnless { it.isNaN() }?.let { fieldText(n, it) } ?: "") }
    }
    var confirmDelete by remember { mutableStateOf(false) }
    var reading by rememberSaveable { mutableStateOf(false) }
    var read by rememberSaveable { mutableStateOf<Int?>(null) } // how many values the last label photo filled in

    val values = LABEL.mapIndexed { i, (n, _, required) ->
        val text = fields[i].value
        when {
            text.isBlank() -> if (required) null else Double.NaN
            else -> parseNumber(text, if (n == Nutrient.ENERGY) 0.0..950.0 else 0.0..100.0)
        }
    }
    val v = LABEL.mapIndexed { i, t -> t.first to values[i] }.toMap()
    fun known(n: Nutrient) = v[n]?.takeUnless { it.isNaN() } ?: 0.0
    val servingValue = if (serving.isBlank()) null else parseNumber(serving, 0.0..Nutrients.MAX)?.takeIf { it > 0 }
    val code = barcode.trim().takeIf { it.isNotEmpty() }?.let { OpenFoodFacts.normalize(it) }
    val problem = when {
        name.isBlank() -> "Give it a name."
        values.any { it == null } -> "Fill in energy, fat, carbohydrate and protein; every value must be a number per 100 $unit."
        serving.isNotBlank() && servingValue == null -> "The serving size must be a number above 0."
        code != null && !OpenFoodFacts.isBarcode(code) -> "A barcode is 8 to 14 digits."
        known(Nutrient.SATURATED) > known(Nutrient.FAT) -> "Saturates can't be more than fat."
        known(Nutrient.SUGARS) > known(Nutrient.CARBS) -> "Sugars can't be more than carbohydrate."
        known(Nutrient.FAT) + known(Nutrient.CARBS) + known(Nutrient.PROTEIN) + known(Nutrient.FIBRE) > 110 -> "These add up to more than 100 $unit; check the label."
        else -> null
    }
    // OCR can misread a digit; the energy the macros add up to (EU factors) shows it.
    val fromMacros = 9 * known(Nutrient.FAT) + 4 * known(Nutrient.CARBS) + 4 * known(Nutrient.PROTEIN) + 2 * known(Nutrient.FIBRE)
    val energy = v[Nutrient.ENERGY]
    val mismatch = read != null && energy != null && !energy.isNaN() && abs(fromMacros - energy) > maxOf(20.0, 0.15 * energy)

    if (reading) return LabelScanScreen(onClose = { reading = false }) { label ->
        LABEL.forEachIndexed { i, (n, _, _) -> label.values[n]?.let { fields[i].value = fieldText(n, it) } }
        if (label.perMl) unit = "ml"
        read = label.values.size
        reading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (food == null) "New food" else "Edit food") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close") } },
                actions = { onShare?.let { IconButton(onClick = it) { Icon(Icons.Outlined.Share, contentDescription = "Share") } } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            OutlinedTextField(name, { name = it.take(BackupFormat.NAME) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (canReadLabel) OutlinedButton(onClick = { reading = true }) {
                Icon(Icons.Outlined.DocumentScanner, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Read the label")
            }
            read?.let { n ->
                Text(
                    "Read $n of ${LABEL.size} values from the photo. Check each one against the label before saving.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                )
            }
            Text("Values per 100", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("g", "ml").forEachIndexed { i, u ->
                    SegmentedButton(selected = unit == u, onClick = { unit = u }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(u) }
                }
            }
            LABEL.forEachIndexed { i, (n, label, required) ->
                val suffix = if (n == Nutrient.ENERGY) "kcal" else "g"
                NumberField(
                    fields[i].value, { fields[i].value = it }, if (required) label else "$label (optional)",
                    Modifier.fillMaxWidth().then(if (n in setOf(Nutrient.SATURATED, Nutrient.SUGARS)) Modifier.padding(start = 24.dp) else Modifier),
                    suffix, error = values[i] == null && fields[i].value.isNotBlank(),
                )
            }
            NumberField(serving, { serving = it }, "Serving size (optional)", Modifier.fillMaxWidth(), unit, error = serving.isNotBlank() && servingValue == null)
            NumberField(barcode, { barcode = it.filter(Char::isDigit).take(14) }, "Barcode (optional)", Modifier.fillMaxWidth(), whole = true, error = code != null && !OpenFoodFacts.isBarcode(code))
            problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (mismatch) Text(
                "Fat, carbohydrate, protein and fibre add up to ${whole(fromMacros)} kcal, but energy says ${whole(energy!!)} kcal. One number may be misread.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (food != null) {
                    TextButton(onClick = { confirmDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
                }
                Button(
                    enabled = problem == null,
                    onClick = {
                        val pairs = LABEL.map { (n, _, _) -> n to (if (n == Nutrient.SODIUM) v.getValue(n)!! * SODIUM_PER_SALT else v.getValue(n)!!) }
                        val per100 = (start?.per100 ?: Nutrients.of()).with(*pairs.toTypedArray())
                        onSave(CustomFood(food?.id ?: 0, name.trim(), unit, servingValue, per100, code))
                    },
                ) { Text("Save") }
            }
        }
    }
    if (confirmDelete && food != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${food.name}?") },
            text = { Text("Days where you logged it keep their numbers.") },
            confirmButton = { TextButton(onClick = { onDelete(food) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
