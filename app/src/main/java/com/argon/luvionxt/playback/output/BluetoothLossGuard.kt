package com.argon.luvionxt.playback.output

/**
 * Losing Bluetooth pauses, as players do; other outputs hand playback on.
 * [pause] runs when the Bluetooth output being heard is lost, whichever of the
 * "becoming noisy" notice and the route change arrives first.
 */
internal class BluetoothLossGuard(
    /** Whether Android still lists a Bluetooth output. */
    private val bluetoothListed: () -> Boolean,
    private val pause: () -> Unit,
) {
    /** Whether the route last applied was Bluetooth, which a removal replaces before it is noticed. */
    private var heard = false

    fun onRoute(isBluetooth: Boolean) {
        if (heard && !isBluetooth && !bluetoothListed()) pause()
        heard = isBluetooth
    }

    /** [onBluetooth] says whether the current output is Bluetooth, asked only if needed. */
    fun onBecomingNoisy(onBluetooth: () -> Boolean) {
        if (heard || onBluetooth()) pause()
    }
}
