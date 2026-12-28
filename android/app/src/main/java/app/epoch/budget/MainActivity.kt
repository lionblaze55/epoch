package app.epoch.budget

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.epoch.budget.ui.BudgetViewModel
import app.epoch.budget.ui.EpochApp
import app.epoch.budget.ui.EpochTheme
import app.epoch.budget.ui.Tab
import app.epoch.budget.widget.EpochWidgets

/** The app's only screen container. All the UI is Compose (see ui/AppRoot.kt); this class just starts it and routes the widget, tile and shortcut to the right tab. */
class MainActivity : ComponentActivity() {
    private val vm: BudgetViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        // Hot reload while visible: poll the sync folder only in the foreground.
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> vm.onForeground()
                Lifecycle.Event.ON_STOP -> vm.onBackground()
                else -> Unit
            }
        })
        setContent {
            EpochTheme { EpochApp(vm) }
        }
        if (savedInstanceState == null) route(intent)
        publishShortcut()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        route(intent)
    }

    /** The widget, the Quick Settings tile and the launcher shortcut open a particular screen. */
    private fun route(intent: Intent?) {
        when (intent?.action) {
            EpochWidgets.ACTION_ADD -> vm.selectTab(Tab.JOT)
            EpochWidgets.ACTION_INSIGHTS -> vm.selectTab(Tab.INSIGHTS)
        }
    }

    /** Long-press the app icon → "Add expense". */
    private fun publishShortcut() {
        runCatching {
            val add = ShortcutInfo.Builder(this, "add")
                .setShortLabel(getString(R.string.add_expense))
                .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                .setIntent(Intent(this, MainActivity::class.java).setAction(EpochWidgets.ACTION_ADD))
                .build()
            getSystemService(ShortcutManager::class.java)?.dynamicShortcuts = listOf(add)
        }
    }
}
