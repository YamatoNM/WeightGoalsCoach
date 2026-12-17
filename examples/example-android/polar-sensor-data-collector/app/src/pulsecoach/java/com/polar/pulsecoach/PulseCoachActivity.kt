package com.polar.pulsecoach

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.polar.pulsecoach.device.VerityBackgroundRunner
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.reminders.ReminderRepository
import com.polar.pulsecoach.steps.StepsRepository
import com.polar.pulsecoach.ui.PulseCoachApp
import com.polar.pulsecoach.ui.theme.PulseCoachTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

/**
 * Launcher of the Pulse Coach flavor. Shares the app's single PolarBleApi
 * (provided by PolarBleSdkModule) with the PSDC screens that admins can open.
 *
 * The SDK lives for the whole process (it is a Hilt singleton), so it is not shut down
 * here: the device layer keeps logging HR while the app runs.
 */
@AndroidEntryPoint
class PulseCoachActivity : AppCompatActivity() {
    /** Injected at launch so the remembered Verity Sense reconnects right away. */
    @Inject lateinit var verity: VerityRepository

    /** Starts the background service while a session records or background logging is on. */
    @Inject lateinit var backgroundRunner: VerityBackgroundRunner

    /** Injected at launch so step counting runs while the app runs. */
    @Inject lateinit var steps: StepsRepository

    /** Injected at launch so reminder alarms follow the signed-in account. */
    @Inject lateinit var reminders: ReminderRepository

    /** Tab a tapped reminder asked for, until the app has opened it. */
    private val openTab = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Not after a rotation: the tab was opened already.
        if (savedInstanceState == null) openTab.value = intent.getStringExtra(EXTRA_OPEN_TAB)
        setContent {
            val tab by openTab.collectAsState()
            PulseCoachTheme {
                PulseCoachApp(openTab = tab, onTabOpened = { openTab.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_OPEN_TAB)?.let { openTab.value = it }
    }

    companion object {
        /** A [com.polar.pulsecoach.ui.PulseTab] route to open, e.g. from a reminder. */
        const val EXTRA_OPEN_TAB = "open_tab"
    }
}
