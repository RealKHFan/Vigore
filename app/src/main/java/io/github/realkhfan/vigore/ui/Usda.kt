package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.Store
import io.github.realkhfan.vigore.data.UsdaSearch
import kotlinx.coroutines.launch

/** Your api.data.gov key for the online USDA search: save and test it, or remove it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsdaScreen(store: Store, onClose: () -> Unit) {
    Secure()
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(store.usda.key.orEmpty()) }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("USDA online search") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "When a search finds nothing on your phone, Vigore can search USDA FoodData Central online for US branded and survey foods. " +
                    "It needs your own free key from api.data.gov (sign up there with an email address).",
            )
            MutedText("USDA sees the search words, your key and your IP. The key stays on this phone and isn't in the backup.")
            OutlinedTextField(
                key, { key = it.trim().take(64) }, Modifier.fillMaxWidth(), label = { Text("api.data.gov key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        store.usda.save(key)
                        testing = true
                        scope.launch {
                            status = when (store.searchUsda("apple")) {
                                is UsdaSearch.Found -> "Saved. Your key works."
                                UsdaSearch.BadKey -> "Saved, but USDA didn't accept this key."
                                UsdaSearch.Failed -> "Saved. Can't reach USDA right now to test it."
                            }
                            testing = false
                        }
                    },
                    enabled = key.isNotBlank() && !testing,
                ) { Text(if (testing) "Testing…" else "Save and test") }
                if (store.usda.key != null) TextButton(onClick = { store.usda.save(null); key = ""; status = "Removed." }) { Text("Remove") }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
