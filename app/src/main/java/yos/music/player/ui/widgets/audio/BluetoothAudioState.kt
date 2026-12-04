package yos.music.player.ui.widgets.audio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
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
        val receiver = object : BroadcastReceiver()
        {
            override fun onReceive(context: Context?, intent: Intent?)
            {
                when (intent?.action) {
                    BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED,
                    BluetoothAdapter.ACTION_STATE_CHANGED,
                    BluetoothDevice.ACTION_ACL_CONNECTED,
                    BluetoothDevice.ACTION_ACL_DISCONNECTED,
                    ACTION_BLUETOOTH_STATUS_REFRESH -> refreshBluetoothAudioConnected()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(ACTION_BLUETOOTH_STATUS_REFRESH)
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
            bluetoothAdapter.getProfileConnectionState(profile) == BluetoothProfile.STATE_CONNECTED
        }
    }.getOrDefault(false)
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
