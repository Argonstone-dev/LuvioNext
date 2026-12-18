package com.argon.luvionxt.playback.audio.bitperfect

import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.data.settings.BitPerfectMode.DAP_EXCLUSIVE
import com.argon.luvionxt.data.settings.BitPerfectMode.OFF
import com.argon.luvionxt.data.settings.BitPerfectMode.USB_ANDROID
import com.argon.luvionxt.data.settings.BitPerfectMode.USB_DIRECT
import com.argon.luvionxt.data.settings.WiredHiResDriver
import com.argon.luvionxt.playback.AudioRouting.Kind
import com.argon.luvionxt.playback.audio.AudioPathPlanner
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Which mode the devices and the pick resolve to, for the sequences a listener goes through:
 * playing on the speaker, plugging a DAC, Bluetooth and wired outputs coming and going.
 */
class ModeResolutionScenarioTest {

    private fun resolve(
        configured: BitPerfectMode,
        picked: Kind? = null,
        newest: Kind? = null,
        usbDirect: Boolean = false,
        androidUsb: Boolean = false,
        wired: Boolean = false,
        bluetooth: Boolean = false,
        sdk: Int = 34,
    ) = AudioPathPlanner.resolveEffectiveBitPerfectMode(
        configuredMode = configured,
        wiredHiResDriver = WiredHiResDriver.AUTO,
        selectedOutputKind = picked,
        newestOutputKind = newest,
        hasUsbDirectDevice = usbDirect,
        hasAndroidUsbDevice = androidUsb,
        hasWiredHiResDevice = wired,
        hasBluetoothOutput = bluetooth,
        sdkInt = sdk,
    )

    @Test fun aDacPluggedWhilePlayingOnTheSpeakerWinsOnceTheSpeakerPickIsDropped() {
        // The speaker pick alone keeps normal output: a plug must clear it (AudioRouting.sync does).
        assertEquals(OFF, resolve(USB_DIRECT, picked = Kind.PHONE, usbDirect = true))
        assertEquals(USB_DIRECT, resolve(USB_DIRECT, newest = Kind.USB, usbDirect = true))
        assertEquals(USB_ANDROID, resolve(USB_ANDROID, newest = Kind.USB, androidUsb = true))
    }

    @Test fun anAndroidOutputListedLateKeepsNormalOutputUntilTheReplan() {
        assertEquals(OFF, resolve(USB_ANDROID, newest = Kind.USB, usbDirect = true, androidUsb = false))
        assertEquals(USB_ANDROID, resolve(USB_ANDROID, newest = Kind.USB, usbDirect = true, androidUsb = true))
    }

    @Test fun androidUsbBelowAndroid14IsDirectUsb() {
        assertEquals(USB_DIRECT, resolve(USB_ANDROID, newest = Kind.USB, usbDirect = true, sdk = 33))
    }

    @Test fun bluetoothAndTheDacFollowThePickThenTheNewestConnection() {
        assertEquals(OFF, resolve(USB_DIRECT, newest = Kind.BLUETOOTH, usbDirect = true, bluetooth = true))
        assertEquals(USB_DIRECT, resolve(USB_DIRECT, picked = Kind.USB, newest = Kind.BLUETOOTH, usbDirect = true, bluetooth = true))
        assertEquals(USB_DIRECT, resolve(USB_DIRECT, newest = Kind.USB, usbDirect = true, bluetooth = true))
        assertEquals(OFF, resolve(USB_DIRECT, picked = Kind.BLUETOOTH, newest = Kind.USB, usbDirect = true, bluetooth = true))
    }

    @Test fun anUnpluggedDacLeavesNothingExclusiveForUsb() {
        assertEquals(OFF, resolve(USB_DIRECT, picked = Kind.USB, usbDirect = false))
        assertEquals(OFF, resolve(USB_ANDROID, picked = Kind.USB, androidUsb = false))
    }

    @Test fun wiredHdmiAndTheDacShareTheSameRules() {
        assertEquals(DAP_EXCLUSIVE, resolve(DAP_EXCLUSIVE, newest = Kind.WIRED, wired = true))
        assertEquals(OFF, resolve(DAP_EXCLUSIVE, newest = Kind.HDMI, wired = true))
        assertEquals(USB_DIRECT, resolve(USB_DIRECT, usbDirect = true, wired = true))
        assertEquals(DAP_EXCLUSIVE, resolve(DAP_EXCLUSIVE, wired = true))
    }

    @Test fun offStaysOffWhateverIsAttached() {
        assertEquals(OFF, resolve(OFF, newest = Kind.USB, usbDirect = true, androidUsb = true, wired = true))
    }
}
