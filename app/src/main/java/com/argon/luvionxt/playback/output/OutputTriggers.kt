package com.argon.luvionxt.playback.output

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.core.content.ContextCompat
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.BitPerfectMode
import com.argon.luvionxt.playback.AudioRouting
import com.argon.luvionxt.playback.audio.bitperfect.BitPerfectOutput
import com.argon.luvionxt.playback.audio.bitperfect.ExclusiveTransport
import com.argon.luvionxt.playback.audio.bitperfect.usb.UsbDirectDevices
import com.argon.luvionxt.playback.audio.bluetooth.BluetoothAudioTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Everything that can change the output: devices coming and going, USB,
 * Bluetooth, the listener's pick and the output settings. Each only reports to
 * [listener]; what to do with the players is decided there.
 */
internal class OutputTriggers(
    private val context: Context,
    private val scope: CoroutineScope,
    private val audioManager: AudioManager?,
    private val router: OutputRouter,
    private val bluetooth: BluetoothAudioTracker,
    private val bluetoothLoss: BluetoothLossGuard,
    private val listener: Listener,
) {
    interface Listener {
        /** The list of outputs is changing. */
        fun onDevicesChanging()

        /** A device or pick has changed, so earlier output failures no longer count. */
        fun forgetOutputFailures()

        /** The output changed; [rebuild] when the players must be replaced. */
        fun request(rebuild: Boolean)

        /** The route alone needs applying. */
        fun reroute()
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) {
            listener.onDevicesChanging()
            listener.forgetOutputFailures()
            val addedUsb = addedDevices.any {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            if (addedUsb && AppSettings.effectiveBitPerfectMode() == BitPerfectMode.USB_DIRECT) {
                UsbDirectDevices.schedulePermissionRequest(context)
            }
            // A new connection takes over; [AudioRouting.sync] drops any earlier pick.
            if (!router.syncArrivals() && foldUsbHandoff(addedDevices)) return
            BitPerfectOutput.refreshReady(context)
            listener.request(rebuild = rebuildsFor(addedDevices))
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) {
            listener.onDevicesChanging()
            listener.forgetOutputFailures()
            // Also drops a pick whose device has gone.
            router.syncArrivals()
            bluetoothLoss.onRoute(router.routeKind(router.activeDevice()) == AudioRouting.Kind.BLUETOOTH)
            val modeBefore = BitPerfectOutput.currentMode
            // Only fold USB removal if the physical USB device is still attached (kernel driver handoff),
            // never when the user physically unplugged the USB DAC.
            val usbStillAttached = UsbDirectDevices.manager(context)?.let(UsbDirectDevices::audioDevice) != null
            if (usbStillAttached && foldUsbHandoff(removedDevices, claimInFlight = true)) return
            BitPerfectOutput.refreshReady(context)
            if (OutputTriggerPolicy.ignoresRemoval(BitPerfectOutput.hasActiveDirectUsb, onlyUsb(removedDevices))) return
            val unused = OutputTriggerPolicy.removalLeavesOutput(
                removed = removedDevices.map { it.id },
                removedUsb = removedDevices.any { AudioRouting.kindOf(it.type) == AudioRouting.Kind.USB },
                applied = router.appliedDeviceId,
                active = router.activeDevice()?.id,
                directHeld = BitPerfectOutput.hasActiveDirectUsb,
                targetsDirect = BitPerfectOutput.targetsDirectUsb,
                modeChanged = BitPerfectOutput.currentMode != modeBefore,
            )
            listener.request(rebuild = !unused && rebuildsFor(removedDevices))
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
            bluetoothLoss.onBecomingNoisy {
                router.routeKind(router.activeDevice()) == AudioRouting.Kind.BLUETOOTH
            }
        }
    }

    private fun onlyUsb(devices: Array<AudioDeviceInfo>) =
        devices.all { AudioRouting.kindOf(it.type) == AudioRouting.Kind.USB }

    /**
     * [claimInFlight]: a USB output leaving is also what Direct USB's own claim does before the
     * stream is registered as open, so a removal is always folded as before.
     */
    private fun foldUsbHandoff(devices: Array<AudioDeviceInfo>, claimInFlight: Boolean = false): Boolean {
        val folds = OutputTriggerPolicy.foldsUsbHandoff(
            onlyUsb = devices.isNotEmpty() && onlyUsb(devices),
            mode = AppSettings.effectiveBitPerfectMode(),
            handbackRecent = BitPerfectOutput.directHandbackRecent,
            exclusivePlaying = claimInFlight ||
                BitPerfectOutput.hasActiveDirectUsb || BitPerfectOutput.status.value.active,
        )
        if (folds) {
            BitPerfectOutput.refreshReady(context)
            listener.reroute()
        }
        return folds
    }

    private fun rebuildsFor(devices: Array<AudioDeviceInfo>) = OutputTriggerPolicy.rebuildsForDevices(
        AppSettings.effectiveBitPerfectMode(),
        devices.any {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                ExclusiveTransport.isWiredHiResDevice(it) ||
                AudioRouting.kindOf(it.type) == AudioRouting.Kind.BLUETOOTH
        },
    )

    /** Starts following Android's devices; call before the first route is applied. */
    fun registerDevices() {
        // Seeds the connection order before the first callback lists what is already here.
        router.syncArrivals()
        audioManager?.registerAudioDeviceCallback(deviceCallback, null)
        ContextCompat.registerReceiver(
            context,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /** A codec change can flip float output; any other real change refreshes the readout. */
    fun observeBluetooth() {
        scope.launch {
            bluetooth.telemetry
                .map { it.copy(lastUpdatedMs = 0L) }
                .distinctUntilChanged()
                .collect { listener.request(rebuild = false) }
        }
    }

    /** Starts following the pick, the output settings and USB. */
    fun observe() {
        scope.launch {
            AudioRouting.selectedId.drop(1).collect {
                listener.forgetOutputFailures()
                BitPerfectOutput.refreshReady(context)
                if (!OutputTriggerPolicy.appliesPick(
                        BitPerfectOutput.hasActiveDirectUsb, BitPerfectOutput.targetsDirectUsb,
                    )
                ) {
                    return@collect
                }
                listener.request(OutputTriggerPolicy.rebuildsForSelection(AppSettings.effectiveBitPerfectMode()))
            }
        }
        scope.launch {
            AppSettings.outputPcmMode.drop(1).collect { listener.request(rebuild = false) }
        }
        // Direct USB needs Android's permission to the DAC, asked for when the
        // mode is chosen and again whenever a DAC is attached. An attachment
        // or permission change invalidates the active USB session.
        UsbDirectDevices.init(context)
        BitPerfectOutput.watch(context)
        var usbAccess = BitPerfectOutput.usbAccessSignature(context)
        UsbDirectDevices.onChanged = {
            // A DAC plugged in or out while its interface is claimed shows only here.
            val arrived = router.syncArrivals()
            BitPerfectOutput.refreshReady(context)
            if (arrived) {
                listener.forgetOutputFailures()
                listener.request(OutputTriggerPolicy.rebuildsForSelection(AppSettings.effectiveBitPerfectMode()))
            }
            scope.launch {
                BitPerfectOutput.refreshReady(context)
                val access = BitPerfectOutput.usbAccessSignature(context)
                val previous = usbAccess
                val changed = access != previous
                usbAccess = access
                val directMode = AppSettings.effectiveBitPerfectMode() == BitPerfectMode.USB_DIRECT
                val newOrChangedDevice = changed && access != null && (
                    previous == null ||
                        previous.substringBefore(':') != access.substringBefore(':') ||
                        previous.substringAfter(':') != access.substringAfter(':')
                    )
                if (newOrChangedDevice) {
                    listener.forgetOutputFailures()
                }
                val permittedDacIdle = directMode &&
                    BitPerfectOutput.targetsDirectUsb &&
                    !BitPerfectOutput.systemOutputOnly &&
                    !BitPerfectOutput.hasActiveDirectUsb && !BitPerfectOutput.status.value.active &&
                    UsbDirectDevices.manager(context)?.let { mgr ->
                        UsbDirectDevices.audioDevice(mgr)?.let(mgr::hasPermission) == true
                    } == true
                if (directMode) {
                    UsbDirectDevices.schedulePermissionRequest(context)
                    // A grant, re-attach, or permitted DAC while on normal output moves onto Direct USB at once.
                    if (changed || permittedDacIdle) listener.request(rebuild = true)
                }
            }
        }
        scope.launch {
            // The sinks decide per format, so the playing track only moves on
            // or off the exclusive output when its sink is configured again.
            AppSettings.bitPerfectMode.collect { mode ->
                BitPerfectOutput.refreshReady(context)
                val direct = mode == BitPerfectMode.USB_DIRECT && !AppSettings.dolbyAtmos.value
                UsbDirectDevices.setAttachPromptEnabled(context, direct)
                if (direct) UsbDirectDevices.requestPermission(context)
            }
        }
        scope.launch {
            AppSettings.bitPerfectMode.drop(1).collect { mode ->
                if (mode == BitPerfectMode.USB_DIRECT && !AppSettings.dolbyAtmos.value) {
                    UsbDirectDevices.requestPermission(context, force = true)
                }
                listener.request(rebuild = true)
            }
        }
        scope.launch {
            AppSettings.dolbyAtmos.drop(1).collect { enabled ->
                BitPerfectOutput.refreshReady(context)
                val direct = !enabled && AppSettings.bitPerfectMode.value == BitPerfectMode.USB_DIRECT
                UsbDirectDevices.setAttachPromptEnabled(context, direct)
                if (direct) UsbDirectDevices.requestPermission(context)
                listener.request(rebuild = true)
            }
        }
        scope.launch {
            AppSettings.wiredHiResDriver.drop(1).collect {
                BitPerfectOutput.refreshReady(context)
                listener.request(rebuild = true)
            }
        }
        scope.launch {
            AppSettings.usbSoftwareVolume.drop(1).collect {
                BitPerfectOutput.refreshReady(context)
                if (AppSettings.effectiveBitPerfectMode() == BitPerfectMode.USB_DIRECT) {
                    listener.request(rebuild = true)
                }
            }
        }
        scope.launch {
            AppSettings.convertForLimitedDac.drop(1).collect {
                if (AppSettings.effectiveBitPerfectMode() != BitPerfectMode.OFF) {
                    listener.request(rebuild = true)
                }
            }
        }
    }

    /** Stops following devices. The collectors end with their scope. */
    fun close() {
        UsbDirectDevices.onChanged = null
        audioManager?.unregisterAudioDeviceCallback(deviceCallback)
        runCatching { context.unregisterReceiver(noisyReceiver) }
    }
}
