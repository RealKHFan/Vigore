package io.github.realkhfan.vigore

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.realkhfan.vigore.data.Store
import io.github.realkhfan.vigore.ui.VigoreApp
import io.github.realkhfan.vigore.ui.VigoreTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val store by produceState<Store?>(null) { value = withContext(Dispatchers.IO) { Stores.get(applicationContext) } }
            val loaded = store
            if (loaded == null) VigoreTheme { Surface(Modifier.fillMaxSize()) {} }
            else VigoreApp(loaded, BuildConfig.VERSION_NAME, resumeTick)
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    override fun onStop() {
        super.onStop()
        Stores.store?.flush()
    }
}
