package com.brainage04.idaccompanion

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.domain.DisplayLanguage
import com.brainage04.idaccompanion.ui.AppEnvironment
import com.brainage04.idaccompanion.ui.IdacApp
import com.brainage04.idaccompanion.ui.isDarkTheme
import kotlinx.coroutines.flow.MutableSharedFlow

class MainActivity : ComponentActivity() {
    private var photoPicker: AndroidPhotoPicker? = null
    private val resumeSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var resumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val options = intent.launchOptions()
        applySystemBars(options.darkTheme ?: isNightMode())
        val picker = AndroidPhotoPicker(this)
        photoPicker = picker
        if (savedInstanceState == null) picker.acceptIntent(intent)
        val environment = AppEnvironment(dataDirectory = filesDir.path, options = options, photoPicker = picker, resume = resumeSignal)
        setContent {
            val dark = isDarkTheme(options.darkTheme)
            SideEffect { applySystemBars(dark) }
            IdacApp(environment, onFullyDrawn = ::reportFullyDrawn)
        }
    }

    override fun onResume() {
        super.onResume()
        if (resumedOnce) resumeSignal.tryEmit(Unit) else resumedOnce = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        photoPicker?.acceptIntent(intent)
    }

    override fun onDestroy() {
        photoPicker?.close()
        photoPicker = null
        super.onDestroy()
    }

    private fun isNightMode() =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun applySystemBars(dark: Boolean) {
        val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }
}

/**
 * Start state from intent extras, for example `am start -n .../.MainActivity --es idac.tab Catalog --es idac.query ae86`.
 * Keys: idac.tab, idac.dark, idac.query, idac.select (`car:0`), idac.events, idac.course, idac.car, idac.class, idac.language (`Both`, `English` or `Japanese`).
 */
internal fun Intent.launchOptions() = LaunchOptions(
    tab = getStringExtra("idac.tab")?.let { name -> Tab.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } },
    darkTheme = if (hasExtra("idac.dark")) getBooleanExtra("idac.dark", true) else null,
    catalogQuery = getStringExtra("idac.query"),
    catalogSelect = getStringExtra("idac.select"),
    rankingsEvents = getBooleanExtra("idac.events", false),
    rankingsCourseId = if (hasExtra("idac.course")) getIntExtra("idac.course", 0) else null,
    rankingsCarId = if (hasExtra("idac.car")) getIntExtra("idac.car", 0) else null,
    rankingsClass = getStringExtra("idac.class"),
    language = getStringExtra("idac.language")?.let { name -> DisplayLanguage.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } },
)
