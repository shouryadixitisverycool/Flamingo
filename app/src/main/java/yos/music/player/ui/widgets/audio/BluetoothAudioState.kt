package yos.music.player.ui.widgets.audio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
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
@SuppressLint("MissingPermission")
@Composable
fun rememberBluetoothAudioConnected(): Boolean
{
    val context = LocalContext.current
    val bluetoothAdapter = remember { BluetoothAdapter.getDefaultAdapter() }
    val bluetoothAudioConnected = remember { mutableStateOf(false) }

    DisposableEffect(context, bluetoothAdapter) {
        val refreshBluetoothAudioConnected = {
            bluetoothAudioConnected.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                false
            } else {
                runCatching {
                    bluetoothAdapter
                        ?.bondedDevices
                        ?.any { device ->
                            device.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO &&
                                device.isConnected()
                        } == true
                }.getOrDefault(false)
            }
        }
        val receiver = object : BroadcastReceiver()
        {
            override fun onReceive(context: Context?, intent: Intent?)
            {
                val action = intent?.action
                if (action == BluetoothDevice.ACTION_ACL_CONNECTED ||
                    action == BluetoothDevice.ACTION_ACL_DISCONNECTED ||
                    action == ACTION_BLUETOOTH_STATUS_REFRESH) {
                    refreshBluetoothAudioConnected()
                }
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED).apply {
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

private fun BluetoothDevice.isConnected(): Boolean
{
    return runCatching {
        val isConnectedMethod = BluetoothDevice::class.java.getMethod("isConnected")
        isConnectedMethod.isAccessible = true
        isConnectedMethod.invoke(this) as Boolean
    }.getOrDefault(false)
}
