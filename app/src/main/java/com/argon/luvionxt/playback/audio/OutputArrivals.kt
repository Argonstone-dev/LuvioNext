package com.argon.luvionxt.playback.audio

import com.argon.luvionxt.playback.AudioRouting

/**
 * The order in which the connected outputs arrived, so the newest one can take over.
 *
 * Devices are told apart by kind and name rather than by Android's id, which
 * changes whenever a device is listed again.
 */
internal class OutputArrivals {
    data class Key(val kind: AudioRouting.Kind, val name: String)

    private var known: Set<Key>? = null
    private val order = ArrayList<Key>()

    /** The latest connection still present; null while none has arrived since seeding. */
    val newest: Key? get() = order.lastOrNull()

    /**
     * Takes the outputs connected now. The first call only seeds, as their order
     * is unknown. True when one has been connected since the previous call.
     */
    fun update(current: Set<Key>): Boolean {
        val before = known
        known = current.toSet()
        if (before == null) return false
        order.retainAll(current)
        val added = current.filterNot { it in before }
        order.addAll(added)
        return added.isNotEmpty()
    }
}
