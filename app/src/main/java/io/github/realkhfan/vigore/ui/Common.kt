package io.github.realkhfan.vigore.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.realkhfan.vigore.data.Macros
import io.github.realkhfan.vigore.data.Targets
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

fun whole(v: Double): String = NumberFormat.getIntegerInstance().format(v.roundToInt())

/** Up to [digits] decimals, in the phone's number format. */
fun decimal(v: Double, digits: Int = 1): String = NumberFormat.getNumberInstance().apply { maximumFractionDigits = digits }.format(v)

/** A number as a text field starts with it: no thousands separator, at most [decimals] decimals. */
fun inputText(v: Double, decimals: Int = 1): String = BigDecimal(v).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

/** A number typed with a dot or a comma; null for anything else or outside [range]. */
fun parseNumber(text: String, range: ClosedFloatingPointRange<Double>): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in range }

const val DAY_MS = 86_400_000L

/** The first day Vigore shows or takes entries for (1 Jan 2000); date pickers can't go earlier. */
val FIRST_DAY = LocalDate.of(2000, 1, 1).toEpochDay().toInt()

fun timeText(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val longDayFormat = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)

fun dayText(day: Int, today: Int): String = when (day - today) {
    0 -> "Today"
    -1 -> "Yesterday"
    1 -> "Tomorrow"
    else -> LocalDate.ofEpochDay(day.toLong()).let { if (it.year == LocalDate.ofEpochDay(today.toLong()).year) dayFormat.format(it) else longDayFormat.format(it) }
}

/** [dayText] inside a sentence: "today", but "Fri 28 Aug" keeps its capital. */
fun dayInText(day: Int, today: Int): String = dayText(day, today).let { if (day - today in -1..1) it.lowercase() else it }

/** More than 10 % over a target gets the amber tint; protein never does, going over is fine. */
fun isOver(eaten: Double, target: Double) = target > 0 && eaten > target * 1.1

/** Eaten against target for calories, protein, fat and carbs, each with a thin bar in its macro colour. */
@Composable
fun TotalsRow(eaten: Macros, targets: Targets?, modifier: Modifier = Modifier) {
    val c = LocalMacroColors.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Total("Calories", eaten.kcal, targets?.kcal, "", c.kcal, hint = true, Modifier.weight(1.2f))
        Total("Protein", eaten.protein, targets?.protein, " g", c.protein, hint = false, Modifier.weight(1f))
        Total("Fat", eaten.fat, targets?.fat, " g", c.fat, hint = true, Modifier.weight(1f))
        Total("Carbs", eaten.carbs, targets?.carbs, " g", c.carbs, hint = true, Modifier.weight(1f))
    }
}

@Composable
private fun Total(label: String, eaten: Double, target: Int?, unit: String, color: Color, hint: Boolean, modifier: Modifier) {
    val over = hint && target != null && isOver(eaten, target.toDouble())
    val c = LocalMacroColors.current
    val text = if (over) c.overText else MaterialTheme.colorScheme.onSurface
    // Each line keeps its normal size, and shrinks to fit at large font sizes instead of being cut off.
    fun fit(style: TextStyle) = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = style.fontSize)
    val t = MaterialTheme.typography
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).then(if (over) Modifier.background(c.over) else Modifier).padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Text(label, style = t.labelMedium, color = if (over) c.overText else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, autoSize = fit(t.labelMedium))
        Text(whole(eaten) + unit, style = t.titleMedium, fontWeight = FontWeight.Medium, color = text, maxLines = 1, autoSize = fit(t.titleMedium))
        if (target != null) Text("of ${whole(target.toDouble())}$unit", style = t.bodySmall, color = text, maxLines = 1, autoSize = fit(t.bodySmall))
        LinearProgressIndicator(
            progress = { if (target == null || target <= 0) 0f else (eaten / target).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(4.dp),
            color = color, trackColor = color.copy(alpha = 0.2f), strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
        )
    }
}

@Composable
fun NumberField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, suffix: String? = null, error: Boolean = false, whole: Boolean = false, enabled: Boolean = true) {
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true, isError = error, modifier = modifier, enabled = enabled,
        suffix = suffix?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = if (whole) KeyboardType.Number else KeyboardType.Decimal),
    )
}

/** Blocks screenshots and the recent-apps preview while a screen with body data (or the bridge token) is shown. */
@Composable
fun Secure() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        if (secureScreens++ == 0) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (--secureScreens == 0) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private var secureScreens = 0
