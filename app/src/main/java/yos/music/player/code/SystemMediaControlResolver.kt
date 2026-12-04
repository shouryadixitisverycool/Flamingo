package yos.music.player.code

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi

/**
 * Ways to open an audio output picker, tried in order until one works.
 */
internal enum class OutputPickerStep {
    /** Xiaomi MiPlay panel, which also lists Xiaomi cast targets. */
    XiaomiMiPlay,

    /** Samsung media panel in the quick board. */
    SamsungMediaPanel,

    /** Android 14+: [MediaRouter2.showSystemOutputSwitcher]. */
    SystemOutputSwitcher,

    /** Android 12 and 13: broadcast that SystemUI answers with its output dialog. */
    SystemUiOutputDialog,

    /** Android 11: the Settings media output panel. */
    SettingsOutputPanel,

    /** Last resort on any version: Bluetooth settings. */
    BluetoothSettings,
}

/**
 * Picks the order of [OutputPickerStep]s for a device. Vendor panels come first because they
 * list the vendor's own cast targets, but they are private activities that move between OS
 * releases, so the stock Android picker and Bluetooth settings always follow as fallbacks.
 */
internal fun outputPickerSteps(sdkInt: Int, manufacturer: String): List<OutputPickerStep> =
    buildList {
        val vendor = manufacturer.lowercase()
        when {
            vendor.contains("xiaomi") -> add(OutputPickerStep.XiaomiMiPlay)
            vendor.contains("samsung") -> add(OutputPickerStep.SamsungMediaPanel)
        }
        when {
            sdkInt >= 34 -> {
                add(OutputPickerStep.SystemOutputSwitcher)
                add(OutputPickerStep.SystemUiOutputDialog)
            }
            sdkInt >= 31 -> add(OutputPickerStep.SystemUiOutputDialog)
            sdkInt == 30 -> add(OutputPickerStep.SettingsOutputPanel)
        }
        add(OutputPickerStep.BluetoothSettings)
    }

class SystemMediaControlResolver(private val context: Context) {

    /**
     * Opens the best available audio output picker.
     */
    fun intentSystemMediaDialog() {
        outputPickerSteps(Build.VERSION.SDK_INT, Build.MANUFACTURER).any(::tryStep)
    }

    private fun tryStep(step: OutputPickerStep): Boolean = when (step) {
        OutputPickerStep.XiaomiMiPlay -> startActivitySafely(
            Intent().setClassName(
                "miui.systemui.plugin",
                "miui.systemui.miplay.MiPlayDetailActivity",
            )
        )

        OutputPickerStep.SamsungMediaPanel -> startActivitySafely(
            Intent().setClassName(
                "com.samsung.android.mdx.quickboard",
                "com.samsung.android.mdx.quickboard.view.MediaActivity",
            )
        )

        OutputPickerStep.SystemOutputSwitcher ->
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && showSystemOutputSwitcher()

        OutputPickerStep.SystemUiOutputDialog -> sendSystemUiOutputDialogBroadcast()

        OutputPickerStep.SettingsOutputPanel -> startSystemActivity(
            Intent(ACTION_SETTINGS_MEDIA_OUTPUT)
                .putExtra(EXTRA_SETTINGS_PACKAGE_NAME, context.packageName)
        )

        OutputPickerStep.BluetoothSettings ->
            startActivitySafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun showSystemOutputSwitcher(): Boolean =
        runCatching { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }
            .getOrDefault(false)

    /**
     * On Android 12 and 13, SystemUI registers LAUNCH_MEDIA_OUTPUT_DIALOG on a broadcast
     * receiver (MediaOutputDialogReceiver), not an activity, so it has to be sent as a
     * broadcast. Only send it if a system app will receive it.
     */
    private fun sendSystemUiOutputDialogBroadcast(): Boolean {
        val intent = Intent(ACTION_SYSTEMUI_MEDIA_OUTPUT_DIALOG)
            .setPackage(SYSTEMUI_PACKAGE)
            .putExtra(EXTRA_SYSTEMUI_PACKAGE_NAME, context.packageName)
        val receivers = context.packageManager.queryBroadcastReceivers(intent, 0)
        if (receivers.none { it.isSystemComponent() }) return false
        return runCatching { context.sendBroadcast(intent) }.isSuccess
    }

    private fun startSystemActivity(intent: Intent): Boolean {
        val activities = context.packageManager.queryIntentActivities(intent, 0)
        if (activities.none { it.isSystemComponent() }) return false
        return startActivitySafely(intent)
    }

    private fun startActivitySafely(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun ResolveInfo.isSystemComponent(): Boolean {
        val flags = (activityInfo ?: return false).applicationInfo?.flags ?: return false
        return flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }

    private companion object {
        const val SYSTEMUI_PACKAGE = "com.android.systemui"
        const val ACTION_SYSTEMUI_MEDIA_OUTPUT_DIALOG =
            "com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG"
        const val EXTRA_SYSTEMUI_PACKAGE_NAME = "package_name"
        const val ACTION_SETTINGS_MEDIA_OUTPUT = "com.android.settings.panel.action.MEDIA_OUTPUT"
        const val EXTRA_SETTINGS_PACKAGE_NAME = "com.android.settings.panel.extra.PACKAGE_NAME"
    }
}
