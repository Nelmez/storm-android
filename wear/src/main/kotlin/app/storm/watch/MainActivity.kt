package app.storm.watch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import app.storm.watch.ui.HomeScreen
import app.storm.watch.ui.RefreshState
import app.storm.watch.ui.StormWatchTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatchStore.init(this)
        lifecycleScope.launch { WearLink.loadLatest(this@MainActivity) }
        val ownVersion = runCatching { packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt() }.getOrDefault(0)

        setContent {
            val state by WatchStore.state.collectAsState()
            var now by remember { mutableStateOf(Instant.now()) }
            var refresh by remember { mutableStateOf(RefreshState.Idle) }
            val scope = rememberCoroutineScope()
            LaunchedEffect(Unit) {
                while (true) { delay(30_000); now = Instant.now() }
            }
            StormWatchTheme {
                HomeScreen(
                    state = state, now = now, zone = ZoneId.systemDefault(), ownVersion = ownVersion, refresh = refresh,
                    onToggle = { task, done -> scope.launch { WearLink.setCompleted(this@MainActivity, task, done) } },
                    onRefresh = {
                        scope.launch {
                            refresh = RefreshState.Asking
                            refresh = if (WearLink.requestRefresh(this@MainActivity)) RefreshState.Asked else RefreshState.NoPhone
                            delay(4_000)
                            WearLink.loadLatest(this@MainActivity)
                            now = Instant.now()
                            if (refresh == RefreshState.Asked) refresh = RefreshState.Idle
                        }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { WearLink.loadLatest(this@MainActivity) }
    }
}
