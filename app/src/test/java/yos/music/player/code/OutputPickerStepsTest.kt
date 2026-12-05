package yos.music.player.code

import org.junit.Assert.assertEquals
import org.junit.Test
import yos.music.player.code.OutputPickerStep.BluetoothSettings
import yos.music.player.code.OutputPickerStep.SamsungMediaPanel
import yos.music.player.code.OutputPickerStep.SettingsOutputPanel
import yos.music.player.code.OutputPickerStep.SystemOutputSwitcher
import yos.music.player.code.OutputPickerStep.SystemUiOutputDialog
import yos.music.player.code.OutputPickerStep.XiaomiMiPlay

class OutputPickerStepsTest
{
    @Test
    fun android14_usesSystemOutputSwitcher()
    {
        assertEquals(
            listOf(SystemOutputSwitcher, SystemUiOutputDialog, BluetoothSettings),
            outputPickerSteps(sdkInt = 34, manufacturer = "Google"),
        )
    }

    @Test
    fun android12and13_useSystemUiBroadcast()
    {
        for (sdk in 31..33) {
            assertEquals(
                listOf(SystemUiOutputDialog, BluetoothSettings),
                outputPickerSteps(sdkInt = sdk, manufacturer = "Google"),
            )
        }
    }

    @Test
    fun android11_usesSettingsPanel()
    {
        assertEquals(
            listOf(SettingsOutputPanel, BluetoothSettings),
            outputPickerSteps(sdkInt = 30, manufacturer = "OnePlus"),
        )
    }

    @Test
    fun beforeAndroid11_fallsBackToBluetoothSettings()
    {
        assertEquals(
            listOf(BluetoothSettings),
            outputPickerSteps(sdkInt = 29, manufacturer = "Motorola"),
        )
    }

    @Test
    fun xiaomi_triesMiPlayThenStockPicker()
    {
        assertEquals(
            listOf(XiaomiMiPlay, SystemUiOutputDialog, BluetoothSettings),
            outputPickerSteps(sdkInt = 33, manufacturer = "Xiaomi"),
        )
        assertEquals(
            listOf(XiaomiMiPlay, SystemUiOutputDialog, BluetoothSettings),
            outputPickerSteps(sdkInt = 33, manufacturer = "XIAOMI"),
        )
    }

    @Test
    fun samsung_triesMediaPanelThenStockPicker()
    {
        assertEquals(
            listOf(SamsungMediaPanel, SystemOutputSwitcher, SystemUiOutputDialog, BluetoothSettings),
            outputPickerSteps(sdkInt = 34, manufacturer = "samsung"),
        )
    }
}
