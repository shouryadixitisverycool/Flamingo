package yos.music.player.ui.widgets.audio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothHearingAid
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** Sent after the Bluetooth permission prompt so open output buttons re-check their state. */
const val ACTION_BLUETOOTH_STATUS_REFRESH = "yos.music.player.BLUETOOTH_STATUS_REFRESH"

/**
 * True while a Bluetooth audio device (headphones, speaker, car kit) is connected. Drives the
 * output button icon in the mini player and on Now Playing.
 */
@Composable
fun rememberBluetoothAudioConnected(): Boolean
{
    val context = LocalContext.current
    val bluetoothAdapter = remember(context) {
        context.getSystemService(BluetoothManager::class.java)?.adapter
    }
    val bluetoothAudioConnected = remember(context, bluetoothAdapter) {
        mutableStateOf(isBluetoothAudioConnected(context, bluetoothAdapter))
    }

    DisposableEffect(context, bluetoothAdapter) {
        val refreshBluetoothAudioConnected = {
            bluetoothAudioConnected.value = isBluetoothAudioConnected(context, bluetoothAdapter)
        }
        val actions = bluetoothRefreshActions()
        val receiver = object : BroadcastReceiver()
        {
            override fun onReceive(context: Context?, intent: Intent?)
            {
                if (intent?.action in actions) {
                    refreshBluetoothAudioConnected()
                }
            }
        }
        val filter = IntentFilter().apply {
            actions.forEach(::addAction)
        }

        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        refreshBluetoothAudioConnected()

        onDispose {
            runCatching {
                context.unregisterReceiver(receiver)
            }
        }
    }

    return bluetoothAudioConnected.value
}

@SuppressLint("MissingPermission")
private fun isBluetoothAudioConnected(
    context: Context,
    bluetoothAdapter: BluetoothAdapter?,
): Boolean {
    if (bluetoothAdapter == null) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT,
        ) != PackageManager.PERMISSION_GRANTED
    ) {
        return false
    }
    return runCatching {
        bluetoothAdapter.isEnabled && audioProfiles().any { profile ->
            bluetoothAdapter.getProfileConnectionState(profile) == BluetoothAdapter.STATE_CONNECTED
        }
    }.getOrDefault(false)
}

private fun bluetoothRefreshActions(): Set<String> = buildSet {
    add(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
    add(BluetoothAdapter.ACTION_STATE_CHANGED)
    add(BluetoothDevice.ACTION_ACL_CONNECTED)
    add(BluetoothDevice.ACTION_ACL_DISCONNECTED)
    add(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
    add(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        add(BluetoothHearingAid.ACTION_CONNECTION_STATE_CHANGED)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
    }
    add(ACTION_BLUETOOTH_STATUS_REFRESH)
}

private fun audioProfiles(): List<Int> = buildList {
    add(BluetoothProfile.A2DP)
    add(BluetoothProfile.HEADSET)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        add(BluetoothProfile.HEARING_AID)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(BluetoothProfile.LE_AUDIO)
    }
}
