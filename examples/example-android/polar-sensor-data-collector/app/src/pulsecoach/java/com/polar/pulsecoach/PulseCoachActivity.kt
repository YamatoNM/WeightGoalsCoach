package com.polar.pulsecoach

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.polar.pulsecoach.device.VerityBackgroundRunner
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.steps.StepsRepository
import com.polar.pulsecoach.ui.PulseCoachApp
import com.polar.pulsecoach.ui.theme.PulseCoachTheme
import dagger.hilt.android.AndroidEntryPoint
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PulseCoachTheme {
                PulseCoachApp()
            }
        }
    }
}
