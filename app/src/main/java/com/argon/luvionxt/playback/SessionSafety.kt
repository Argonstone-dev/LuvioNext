package com.argon.luvionxt.playback

import androidx.media3.common.Player

// Small decisions the playback units share. Kept out of PlaybackService so the
// service stays inside its line budget (see PlaybackArchitectureTest).


/** The session wrapper when present, because it routes pause to the active speaker. */
internal fun sleepPauseTarget(sessionPlayer: Player?, localPlayer: Player?): Player? = sessionPlayer ?: localPlayer

/** A valid index even when the player is empty. */
internal fun safeCurrentIndex(current: Int, count: Int): Int =
    if (count <= 0) 0 else current.coerceIn(0, count - 1)

/** Version swaps are local-only; a remote speaker would be left playing the old cut. */
internal fun shouldDeferVersionSwap(remoteSpeakerActive: Boolean): Boolean = remoteSpeakerActive

/** System/companion controllers that legitimately drive the media session. */
private val TRUSTED_CONTROLLER_PACKAGES = setOf(
    "android",
    "com.android.systemui",
    "com.android.bluetooth",
    "com.google.android.bluetooth",
    "com.google.android.gms",
    "com.google.android.googlequicksearchbox",
    "com.google.android.projection.gearhead",
    "com.google.android.wearable.app",
)

/**
 * Player command IDs granted to [ControllerAccess.TRANSPORT_ONLY] controllers
 * (user-enabled smartwatch / notification-listener companion apps): standard
 * transport, seek, volume, and metadata reads only — never queue mutation.
 */
internal val TRANSPORT_ONLY_COMMAND_IDS: Set<Int> = setOf(
    Player.COMMAND_PLAY_PAUSE,
    Player.COMMAND_STOP,
    Player.COMMAND_SEEK_BACK,
    Player.COMMAND_SEEK_FORWARD,
    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_PREVIOUS,
    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_NEXT,
    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
    Player.COMMAND_GET_METADATA,
    Player.COMMAND_GET_TIMELINE,
    Player.COMMAND_GET_VOLUME,
    Player.COMMAND_SET_VOLUME,
    Player.COMMAND_GET_DEVICE_VOLUME,
    Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
)

internal val TRANSPORT_ONLY_PLAYER_COMMANDS: Player.Commands by lazy {
    Player.Commands.Builder()
        .addAll(*TRANSPORT_ONLY_COMMAND_IDS.toIntArray())
        .build()
}

/** Access level granted to an incoming Media3 session controller. */
internal enum class ControllerAccess {
    /** Full session, library browse, and custom commands (app, system, Android Auto, Wear). */
    FULL,

    /** Standard transport controls only (user-authorized smartwatch / notification-listener bridges). */
    TRANSPORT_ONLY,

    /** Unknown third-party app — rejected. */
    REJECT,
}

/**
 * Classifies an incoming controller connection:
 * - [ControllerAccess.FULL]: this app, system/trusted media surfaces, Media3's notification
 *   controller, Android Auto, and trusted system companion packages.
 * - [ControllerAccess.TRANSPORT_ONLY]: third-party apps to which the user explicitly granted
 *   Android Notification Access (smartwatch companion bridges such as Galaxy Wearable, Garmin
 *   Connect, Huawei Health, Zepp, Mi Fitness, Fitbit) — granted standard player transport
 *   commands (play/pause/next/previous/seek) with zero custom or library commands.
 * - [ControllerAccess.REJECT]: every other installed app.
 */
internal fun resolveControllerAccess(
    packageName: String,
    ownPackage: String,
    trusted: Boolean,
    mediaNotification: Boolean = false,
    automotive: Boolean,
    autoCompanion: Boolean,
    notificationListener: Boolean = false,
): ControllerAccess = when {
    packageName == ownPackage ||
        trusted ||
        mediaNotification ||
        automotive ||
        autoCompanion ||
        packageName in TRUSTED_CONTROLLER_PACKAGES -> ControllerAccess.FULL
    notificationListener -> ControllerAccess.TRANSPORT_ONLY
    else -> ControllerAccess.REJECT
}

/**
 * Only this app, its system media surfaces, and the automotive/assistant
 * controllers may connect. A random installed app must not be able to browse
 * the library or send transport/custom commands.
 */
internal fun isControllerAllowed(
    packageName: String,
    ownPackage: String,
    trusted: Boolean,
    automotive: Boolean,
    autoCompanion: Boolean,
): Boolean = resolveControllerAccess(
    packageName = packageName,
    ownPackage = ownPackage,
    trusted = trusted,
    automotive = automotive,
    autoCompanion = autoCompanion,
) == ControllerAccess.FULL
