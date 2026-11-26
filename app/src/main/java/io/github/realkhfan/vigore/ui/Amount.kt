package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.FoodItem
import io.github.realkhfan.vigore.data.Macros
import io.github.realkhfan.vigore.data.Nutrient
import io.github.realkhfan.vigore.data.Nutrients
import io.github.realkhfan.vigore.data.Portion
import io.github.realkhfan.vigore.data.Recipes
import io.github.realkhfan.vigore.data.TrayItem

/** How the amount is entered: as an amount, or as the calories or grams of one macro you want from the food. */
private enum class Mode(val label: String, val nutrient: Nutrient?, val unit: String) {
    AMOUNT("Amount", null, ""), KCAL("Calories", Nutrient.ENERGY, "kcal"), PROTEIN("Protein", Nutrient.PROTEIN, "g"),
    CARBS("Carbs", Nutrient.CARBS, "g"), FAT("Fat", Nutrient.FAT, "g"),
}

/** "2 × egg" for a unit of your own, "1 × serving", or "60 g". */
fun amountText(grams: Double, unit: String, portion: String?, portionGrams: Double?) =
    if (portion != null && portionGrams != null) "${decimal(grams / portionGrams, 2)} × $portion" else "${decimal(grams)} $unit"

fun TrayItem.amount() = amountText(grams, item.unit, portion?.name, portion?.grams)

/** The amount a food starts with: one serving if it has one, else 100 g (or ml). */
fun TrayItem.Companion.of(item: FoodItem) = TrayItem(item, item.serving ?: 100.0, item.serving?.let { Portion(item.ref, "serving", it) })

/**
 * Asks how much of [item]: in g/ml, a serving or a unit of your own ([portions]), or as the calories, protein,
 * carbs or fat you want from it. Shows what that holds. [favourite] null hides the star.
 */
@Composable
fun AmountDialog(
    item: FoodItem,
    start: Double,
    startPortion: Portion?,
    portions: List<Portion>,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (Double, Portion?) -> Unit,
    favourite: Boolean? = null,
    onFavourite: () -> Unit = {},
    onAddPortion: ((String, Double) -> Unit)? = null,
    onDeletePortion: ((Portion) -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    val serving = item.serving?.let { Portion(item.ref, "serving", it) }
    val options = (listOfNotNull(serving, startPortion) + portions).distinctBy { it.name }
    var mode by remember { mutableStateOf(Mode.AMOUNT) }
    var unit by remember { mutableStateOf(startPortion) }
    var text by remember { mutableStateOf(inputText(startPortion?.let { start / it.grams } ?: start)) }
    var unitMenu by remember { mutableStateOf(false) }
    var newUnit by remember { mutableStateOf(false) }

    val value = parseNumber(text, 0.0..Nutrients.MAX)?.takeIf { it > 0 }
    fun per(n: Nutrient) = item.per100[n].takeIf { !it.isNaN() && it > 0 }
    val grams = value?.let { v ->
        when (val n = mode.nutrient) {
            null -> v * (unit?.grams ?: 1.0)
            else -> per(n)?.let { v * 100 / it }
        }
    }?.takeIf { it <= Nutrients.MAX }
    // Switching how the amount is entered keeps the same amount.
    fun switchTo(m: Mode, u: Portion? = unit) {
        val g = grams
        mode = m
        unit = u
        if (g != null) text = inputText(if (m.nutrient == null) g / (u?.grams ?: 1.0) else item.per100[m.nutrient] * g / 100)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.Top) {
                Text(item.name, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (favourite != null) IconButton(onClick = onFavourite) {
                    Icon(if (favourite) Icons.Filled.Star else Icons.Outlined.StarBorder, contentDescription = if (favourite) "Remove from favourites" else "Add to favourites")
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mode.entries.forEach { m ->
                        FilterChip(
                            selected = mode == m, onClick = { switchTo(m, if (m == Mode.AMOUNT) unit else null) }, label = { Text(m.label) },
                            enabled = m.nutrient == null || per(m.nutrient) != null,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(
                        text, { text = it }, if (mode == Mode.AMOUNT) "Amount" else mode.label, Modifier.weight(1f),
                        suffix = if (mode == Mode.AMOUNT) null else mode.unit, error = grams == null,
                    )
                    if (mode == Mode.AMOUNT) Box {
                        OutlinedButton(onClick = { unitMenu = true }) {
                            Text(unit?.name ?: item.unit, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Default.ArrowDropDown, contentDescription = "Change unit")
                        }
                        DropdownMenu(expanded = unitMenu, onDismissRequest = { unitMenu = false }) {
                            DropdownMenuItem(text = { Text(item.unit) }, onClick = { unitMenu = false; switchTo(Mode.AMOUNT, null) })
                            options.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.name} (${decimal(p.grams)} ${item.unit})") },
                                    onClick = { unitMenu = false; switchTo(Mode.AMOUNT, p) },
                                    trailingIcon = if (onDeletePortion != null && p in portions) {
                                        { IconButton(onClick = { unitMenu = false; if (unit == p) switchTo(Mode.AMOUNT, null); onDeletePortion(p) }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete ${p.name}") } }
                                    } else null,
                                )
                            }
                            if (onAddPortion != null) {
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("New unit…") }, onClick = { unitMenu = false; newUnit = true })
                            }
                        }
                    }
                }
                if (mode == Mode.AMOUNT) {
                    if (unit == null && serving != null) AssistChip(onClick = { switchTo(Mode.AMOUNT, serving) }, label = { Text("1 serving = ${decimal(serving.grams)} ${item.unit}") })
                } else if (grams != null) {
                    Text("= ${decimal(grams)} ${item.unit}", style = MaterialTheme.typography.bodyMedium)
                }
                val m = Macros.of(item.per100.forAmount(grams ?: 0.0))
                Text("${whole(m.kcal)} kcal", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                MacroLine(m)
                extra?.invoke()
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(grams!!, if (mode == Mode.AMOUNT) unit else null) }, enabled = grams != null) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (newUnit) NewUnitDialog(item.unit, { newUnit = false }) { name, g ->
        newUnit = false
        onAddPortion?.invoke(name, g)
        switchTo(Mode.AMOUNT, Portion(item.ref, name, g))
        text = "1"
    }
}

/** A unit of your own for one food, e.g. "egg" = 60 g. */
@Composable
private fun NewUnitDialog(base: String, onDismiss: () -> Unit, onSave: (String, Double) -> Unit) {
    var name by remember { mutableStateOf("") }
    var grams by remember { mutableStateOf("") }
    val g = parseNumber(grams, 0.0..Nutrients.MAX)?.takeIf { it > 0 }
    val ok = name.isNotBlank() && name.trim() != "serving" && g != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New unit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("For example “egg” = 60 g, or “slice” = 25 g. It's kept for this food.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(name, { name = it.take(Recipes.PORTION_NAME) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                NumberField(grams, { grams = it }, "One is", Modifier.fillMaxWidth(), base, error = grams.isNotBlank() && g == null)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name.trim(), g!!) }, enabled = ok) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
