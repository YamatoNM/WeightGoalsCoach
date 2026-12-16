package com.polar.pulsecoach.ui.settings

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.os.Build
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.device.BluetoothPermissions
import com.polar.pulsecoach.device.NearbyDevice
import com.polar.pulsecoach.device.VerityConnectionState
import com.polar.pulsecoach.device.VerityError
import com.polar.pulsecoach.device.VerityException
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.device.VerityStatus
import com.polar.pulsecoach.ui.components.PrimaryButton
import com.polar.pulsecoach.ui.components.PulseCard
import com.polar.pulsecoach.ui.components.SecondaryButton
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

@HiltViewModel
class VerityDeviceViewModel @Inject constructor(private val verity: VerityRepository) : ViewModel() {
    val status: StateFlow<VerityStatus> = verity.status
    val backgroundLogging: StateFlow<Boolean> = verity.backgroundLogging

    fun setBackgroundLogging(enabled: Boolean) = verity.setBackgroundLogging(enabled)

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _found = MutableStateFlow<List<NearbyDevice>>(emptyList())
    val found: StateFlow<List<NearbyDevice>> = _found.asStateFlow()

    /** Result of the last action, e.g. a failed scan. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var scanJob: Job? = null

    fun startScan() {
        scanJob?.cancel()
        _found.value = emptyList()
        _message.value = null
        _scanning.value = true
        scanJob = viewModelScope.launch {
            try {
                withTimeoutOrNull(SCAN_MS) { verity.scan().collect { _found.value = it } }
                if (_found.value.isEmpty()) _message.value = VerityError.NOT_FOUND.message
            } catch (e: VerityException) {
                _message.value = e.error.message
            } finally {
                _scanning.value = false
            }
        }
    }

    /** Cancelling the collecting job stops the BLE scan. */
    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
    }

    fun connect(device: NearbyDevice) {
        stopScan()
        _found.value = emptyList()
        launchAction { verity.connect(device.deviceId, device.name) }
    }

    fun forget() = launchAction { verity.forget() }

    fun onPermissionsChanged() {
        verity.onPermissionsChanged()
        if (status.value.permissionsGranted) _message.value = null
    }

    private fun launchAction(action: suspend () -> Unit) {
        _message.value = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: VerityException) {
                _message.value = e.error.message
            }
        }
    }

    private companion object {
        const val SCAN_MS = 20_000L
    }
}

/** "Your Verity Sense" card: find, connect and forget the account's sensor; [onOpenSensor] opens the Sensor screen. */
@Composable
fun VerityDeviceCard(onOpenSensor: (() -> Unit)? = null, viewModel: VerityDeviceViewModel = hiltViewModel()) {
    val status by viewModel.status.collectAsState()
    val scanning by viewModel.scanning.collectAsState()
    val found by viewModel.found.collectAsState()
    val message by viewModel.message.collectAsState()
    val background by viewModel.backgroundLogging.collectAsState()
    val context = LocalContext.current
    // The switch turns on whatever the answer: the notification is only hidden without it.
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.setBackgroundLogging(true)
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.onPermissionsChanged()
    }
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    // Permission may have been changed in system settings while away.
    LaunchedEffect(Unit) { viewModel.onPermissionsChanged() }

    PulseCard {
        Text("Your Verity Sense", style = PulseText.SectionTitle, color = PulseColors.Text)

        if (status.deviceId != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(stateColor(status.state), CircleShape)
                )
                Column(Modifier.weight(1f)) {
                    Text(status.deviceName ?: "Polar Verity Sense", style = PulseText.Body.copy(fontSize = 14.sp), color = PulseColors.Text)
                    Text("ID ${status.deviceId} · ${stateLabel(status.state)}", style = PulseText.Small, color = PulseColors.TextMuted)
                }
                status.batteryPercent?.let {
                    Text("$it %", style = PulseText.Body.copy(fontSize = 14.sp), color = if (it <= 15) PulseColors.Amber else PulseColors.Text)
                }
            }
        } else if (!scanning && found.isEmpty()) {
            Text(
                "Pair your Polar Verity Sense to track heart rate, sessions and zone minutes.",
                style = PulseText.Small, color = PulseColors.TextMuted
            )
        }

        // Most important problem first: permission, then Bluetooth, then anything else.
        when {
            !status.permissionsGranted -> {
                Notice(VerityError.PERMISSION_DENIED.message)
                PrimaryButton("Allow Nearby devices", onClick = { permissionLauncher.launch(BluetoothPermissions.required()) }, modifier = Modifier.fillMaxWidth())
                SecondaryButton(
                    "Open app settings",
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            !status.bluetoothOn -> {
                Notice(VerityError.BLUETOOTH_OFF.message)
                SecondaryButton(
                    "Turn on Bluetooth",
                    onClick = {
                        try {
                            enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                        } catch (e: Exception) {
                            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            else -> (message ?: status.error?.message)?.let { Notice(it) }
        }

        if (status.permissionsGranted && status.bluetoothOn) {
            if (scanning || found.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (scanning) CircularProgressIndicator(Modifier.size(14.dp), color = PulseColors.Cyan, strokeWidth = 2.dp)
                    Text(
                        if (scanning) "Looking for Verity Sense… Wake it with a press of its button." else "Tap your sensor to connect.",
                        style = PulseText.Small, color = PulseColors.TextMuted
                    )
                }
                found.forEach { DeviceRow(it, current = it.deviceId == status.deviceId) { viewModel.connect(it) } }
                if (scanning) SecondaryButton("Stop", onClick = viewModel::stopScan, modifier = Modifier.fillMaxWidth())
            } else if (status.deviceId == null) {
                PrimaryButton("Find my Verity Sense", onClick = viewModel::startScan, modifier = Modifier.fillMaxWidth())
            } else {
                SecondaryButton("Pair a different sensor", onClick = viewModel::startScan, modifier = Modifier.fillMaxWidth())
            }
        }
        if (status.deviceId != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = background, role = Role.Switch) { on ->
                        if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !BluetoothPermissions.notificationsGranted(context)) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else viewModel.setBackgroundLogging(on)
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Log heart rate in the background", style = PulseText.Body.copy(fontSize = 14.sp), color = PulseColors.Text)
                    Text(
                        "Keeps your sensor connected with the screen locked, for resting HR and zone minutes. " +
                            "Shows a notification and uses more battery. Recorded sessions always continue in the background.",
                        style = PulseText.Small, color = PulseColors.TextMuted
                    )
                }
                Switch(
                    checked = background, onCheckedChange = null,
                    colors = SwitchDefaults.colors(checkedThumbColor = PulseColors.Cyan, checkedTrackColor = PulseColors.Cyan, uncheckedThumbColor = PulseColors.TextMuted)
                )
            }
        }
        if (status.deviceId != null && onOpenSensor != null) {
            PrimaryButton("Sensor details & live data", onClick = onOpenSensor, modifier = Modifier.fillMaxWidth())
        }
        if (status.deviceId != null) {
            SecondaryButton("Forget this sensor", onClick = viewModel::forget, modifier = Modifier.fillMaxWidth(), contentColor = PulseColors.Accent)
        }
    }
}

@Composable
private fun DeviceRow(device: NearbyDevice, current: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(PulseColors.Background, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(device.name.ifBlank { "Polar Verity Sense" }, style = PulseText.Body.copy(fontSize = 14.sp), color = PulseColors.Text)
            Text("ID ${device.deviceId} · ${signal(device.rssi)}", style = PulseText.Small, color = PulseColors.TextMuted)
        }
        Text(if (current) "Reconnect" else "Connect", style = PulseText.Small, color = PulseColors.CyanText)
    }
}

@Composable
private fun Notice(text: String) {
    Text(text, style = PulseText.Small, color = PulseColors.Amber)
}

private fun stateLabel(state: VerityConnectionState) = when (state) {
    VerityConnectionState.CONNECTED -> "Connected"
    VerityConnectionState.CONNECTING -> "Connecting…"
    VerityConnectionState.DISCONNECTING -> "Disconnecting…"
    VerityConnectionState.DISCONNECTED -> "Not connected"
    VerityConnectionState.NO_DEVICE -> "Not paired"
}

private fun stateColor(state: VerityConnectionState): Color = when (state) {
    VerityConnectionState.CONNECTED -> PulseColors.Cyan
    VerityConnectionState.CONNECTING, VerityConnectionState.DISCONNECTING -> PulseColors.Amber
    else -> PulseColors.TextMuted
}

private fun signal(rssi: Int) = when {
    rssi >= -60 -> "strong signal"
    rssi >= -80 -> "good signal"
    else -> "weak signal"
}
