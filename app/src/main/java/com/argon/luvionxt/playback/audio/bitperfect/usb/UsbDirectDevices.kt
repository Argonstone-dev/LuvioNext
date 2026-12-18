/*
 * Copyright (C) 2026 BitChord Project
 *
 * Adapted in part from Mornye (https://github.com/mornyeapp/Mornye),
 * android/app/src/main/kotlin/com/zarz/mornye/UsbDirectPlayback.kt,
 * Copyright 2026 zarzet.
 *
 * SPDX-License-Identifier: LGPL-3.0-only
 */
package com.argon.luvionxt.playback.audio.bitperfect.usb

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.argon.luvionxt.data.settings.AppSettings
import com.argon.luvionxt.data.settings.BitPerfectMode
import java.lang.ref.WeakReference

/**
 * The USB side of the direct driver that is not about streaming: which
 * attached device is a USB audio DAC, Android's permission to open it and its
 * descriptors.
 *
 * Permission is asked for once, when the mode is on and a DAC is attached;
 * the answer arrives asynchronously, and [onChanged] tells the player to
 * re-decide its output. Descriptors are read once per attachment, because
 * the playback thread asks "could this track go direct?" for every format.
 */
internal object UsbDirectDevices {

    private const val TAG = "UsbDirectDevices"
    /** Expire an unanswered background USB permission request so a silently dropped dialog never deadlocks a DAC. */
    internal const val REQUEST_STALE_MS = 15_000L
    /** Grace delay when UsbAttachActivity is disabled (e.g. post-resume broadcast ordering). */
    private const val RESUME_PROMPT_GRACE_MS = 350L
    /** Longer grace delay when UsbAttachActivity is enabled so Android's system attach dialog appears first. */
    private const val ATTACH_ACTIVITY_FALLBACK_MS = 1_500L

    private var appContext: Context? = null
    private var permissionAction = ""
    private var requestedDeviceId: Int? = null
    private var requestedAtMs: Long = 0L
    private var requestedFromForeground: Boolean = false
    private val declined = HashSet<Int>()
    private val descriptors = HashMap<Int, ByteArray>()
    private var resumedActivityRef: WeakReference<Activity>? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingPrompt: Runnable? = null

    /** A DAC was attached, detached or granted: whatever is playing should decide again. */
    @Volatile var onChanged: (() -> Unit)? = null

    /** Told when a device goes away, so an open stream on it stops at once. */
    @Volatile var onDetached: ((Int) -> Unit)? = null

    @Volatile private var attachPromptEnabled = false

    internal fun applicationContext(): Context? = appContext

    /** Pure policy deciding whether to issue a new `UsbManager.requestPermission` call. */
    internal fun shouldRequestPermission(
        deviceId: Int,
        hasPermission: Boolean,
        declinedIds: Set<Int>,
        requestedDeviceId: Int?,
        requestedAtMs: Long,
        requestedFromForeground: Boolean,
        callerIsForeground: Boolean,
        nowMs: Long,
        force: Boolean,
    ): Boolean {
        if (hasPermission) return false
        if (!force && deviceId in declinedIds) return false
        if (force) return true
        if (requestedDeviceId != deviceId) return true
        // Foreground Activity prompt supersedes an unanswered background Service request.
        if (callerIsForeground && !requestedFromForeground) return true
        // Only expire unanswered background requests (Android 14-17 may drop them silently).
        // Never expire an in-flight foreground dialog that the user may still have open on screen.
        return !requestedFromForeground && nowMs - requestedAtMs >= REQUEST_STALE_MS
    }

    private fun cancelPendingPromptLocked() {
        pendingPrompt?.let { mainHandler.removeCallbacks(it) }
        pendingPrompt = null
    }

    private fun currentForegroundActivity(): Activity? {
        val activity = resumedActivityRef?.get() ?: return null
        return if (!activity.isFinishing && !activity.isDestroyed) activity else null
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            @Suppress("DEPRECATION")
            val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE) ?: return
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    synchronized(this@UsbDirectDevices) {
                        descriptors.remove(device.deviceId)
                        declined.remove(device.deviceId)
                        if (requestedDeviceId == device.deviceId) {
                            requestedDeviceId = null
                            requestedAtMs = 0L
                            requestedFromForeground = false
                        }
                        cancelPendingPromptLocked()
                    }
                    onDetached?.invoke(device.deviceId)
                    onChanged?.invoke()
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    synchronized(this@UsbDirectDevices) {
                        declined.remove(device.deviceId)
                        if (requestedDeviceId == device.deviceId) {
                            requestedDeviceId = null
                            requestedAtMs = 0L
                            requestedFromForeground = false
                        }
                    }
                    // Always notify observers so BitPerfectOutput and OutputTriggers see the new DAC.
                    // When Direct USB is active without permission yet, schedule a debounced prompt
                    // fallback in case Android 14-17 does not launch UsbAttachActivity on a hot-swap.
                    onChanged?.invoke()
                    if (AppSettings.effectiveBitPerfectMode() == BitPerfectMode.USB_DIRECT &&
                        manager(context)?.hasPermission(device) != true
                    ) {
                        schedulePermissionRequest(context)
                    }
                }
                permissionAction -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    synchronized(this@UsbDirectDevices) {
                        if (requestedDeviceId == device.deviceId) {
                            requestedDeviceId = null
                            requestedAtMs = 0L
                            requestedFromForeground = false
                        }
                        cancelPendingPromptLocked()
                        if (granted) declined.remove(device.deviceId) else declined.add(device.deviceId)
                    }
                    Log.i(TAG, "USB permission for ${device.productName}: $granted")
                    if (granted) onChanged?.invoke()
                }
            }
        }
    }

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        permissionAction = "${app.packageName}.USB_AUDIO_PERMISSION"
        val filter = IntentFilter(permissionAction).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            app.registerReceiver(receiver, filter)
        }
    }

    fun manager(context: Context): UsbManager? = context.getSystemService(UsbManager::class.java)

    /** Whether [device] looks like a USB Audio playback device (filtering out capture-only mics/webcams). */
    fun isAudioPlaybackDevice(device: UsbDevice): Boolean {
        var hasAudioStreaming = false
        var hasIsoOut = false
        var hasIsoIn = false
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass != UsbConstants.USB_CLASS_AUDIO || iface.interfaceSubclass != 2) continue
            hasAudioStreaming = true
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                if (ep.type != UsbConstants.USB_ENDPOINT_XFER_ISOC) continue
                if (ep.direction == UsbConstants.USB_DIR_OUT) hasIsoOut = true else hasIsoIn = true
            }
        }
        return hasAudioStreaming && (hasIsoOut || !hasIsoIn)
    }

    private fun hasIsoOutAudioEndpoint(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass != UsbConstants.USB_CLASS_AUDIO || iface.interfaceSubclass != 2) continue
            for (e in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_ISOC && ep.direction == UsbConstants.USB_DIR_OUT) {
                    return true
                }
            }
        }
        return false
    }

    /** The first attached device with a USB Audio playback streaming interface, by device id. */
    fun audioDevice(manager: UsbManager): UsbDevice? {
        val candidates = runCatching { manager.deviceList.values }.getOrDefault(emptyList())
            .sortedBy { it.deviceId }
            .filter(::isAudioPlaybackDevice)
        return candidates.firstOrNull(::hasIsoOutAudioEndpoint) ?: candidates.firstOrNull()
    }

    /**
     * Schedules a debounced USB permission request without running binder IPC under the
     * caller's lock and without starving an already-scheduled timer. When [UsbAttachActivity]
     * is enabled and our foreground Activity paused during the grace window (Android showing
     * the system attach dialog on top), skips posting a duplicate dialog.
     */
    @Synchronized
    fun schedulePermissionRequest(context: Context, delayMs: Long? = null) {
        if (AppSettings.effectiveBitPerfectMode() != BitPerfectMode.USB_DIRECT) return
        if (pendingPrompt != null) return
        val app = context.applicationContext
        val wasForeground = currentForegroundActivity() != null
        val waitMs = delayMs ?: if (attachPromptEnabled) ATTACH_ACTIVITY_FALLBACK_MS else RESUME_PROMPT_GRACE_MS
        val task = Runnable {
            synchronized(this@UsbDirectDevices) { pendingPrompt = null }
            if (AppSettings.effectiveBitPerfectMode() != BitPerfectMode.USB_DIRECT) return@Runnable
            val foreground = currentForegroundActivity()
            // If we were in the foreground when the DAC attached and our Activity just paused,
            // Android's own system USB attach dialog is already on top; avoid stacking a second one.
            if (attachPromptEnabled && wasForeground && foreground == null) return@Runnable
            requestPermission(foreground ?: app)
        }
        pendingPrompt = task
        mainHandler.postDelayed(task, waitMs)
    }

    /** Asks Android for permission to the attached DAC, once per attachment unless [force] is true. */
    @Synchronized
    fun requestPermission(context: Context, force: Boolean = false) {
        val effectiveContext = (context as? Activity) ?: currentForegroundActivity() ?: context
        val callerIsForeground = effectiveContext is Activity
        val manager = manager(effectiveContext) ?: return
        val device = audioDevice(manager) ?: return
        val nowMs = SystemClock.elapsedRealtime()
        if (force) {
            declined.remove(device.deviceId)
            if (requestedDeviceId == device.deviceId) {
                requestedDeviceId = null
                requestedAtMs = 0L
                requestedFromForeground = false
            }
        }
        if (!shouldRequestPermission(
                deviceId = device.deviceId,
                hasPermission = manager.hasPermission(device),
                declinedIds = declined,
                requestedDeviceId = requestedDeviceId,
                requestedAtMs = requestedAtMs,
                requestedFromForeground = requestedFromForeground,
                callerIsForeground = callerIsForeground,
                nowMs = nowMs,
                force = force,
            )
        ) return
        cancelPendingPromptLocked()
        requestedDeviceId = device.deviceId
        requestedAtMs = nowMs
        requestedFromForeground = callerIsForeground
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val intent = PendingIntent.getBroadcast(
            effectiveContext,
            device.deviceId,
            Intent(permissionAction).setPackage(effectiveContext.packageName),
            flags,
        )
        runCatching { manager.requestPermission(device, intent) }
            .onFailure {
                requestedDeviceId = null
                requestedAtMs = 0L
                requestedFromForeground = false
                Log.w(TAG, "USB permission request failed", it)
            }
    }

    /** The DAC's descriptors, read once per attachment; null without permission. */
    @Synchronized
    fun rawDescriptors(manager: UsbManager, device: UsbDevice): ByteArray? {
        descriptors[device.deviceId]?.let { return it }
        if (!manager.hasPermission(device)) return null
        val connection = runCatching { manager.openDevice(device) }.getOrNull() ?: return null
        return try {
            connection.rawDescriptors?.also { descriptors[device.deviceId] = it }
        } finally {
            connection.close()
        }
    }

    /** Called by [UsbAttachActivity] after the user approves a system USB attach prompt. */
    fun notifyAttached() {
        synchronized(this) {
            cancelPendingPromptLocked()
            requestedDeviceId = null
            requestedAtMs = 0L
            requestedFromForeground = false
        }
        onChanged?.invoke()
    }

    /**
     * Enables or disables [UsbAttachActivity] so Android prompts for exclusive
     * USB DAC access on external attach only while Direct USB mode is active.
     */
    fun setAttachPromptEnabled(context: Context, enabled: Boolean) {
        attachPromptEnabled = enabled
        runCatching {
            val app = context.applicationContext
            val component = ComponentName(app, UsbAttachActivity::class.java)
            val desired = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            if (app.packageManager.getComponentEnabledSetting(component) != desired) {
                app.packageManager.setComponentEnabledSetting(
                    component,
                    desired,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }

    /**
     * Requests USB DAC permission from the foreground Activity whenever the app
     * resumes while Direct USB mode is active, avoiding Android 14+/OEM
     * background-service dialog restrictions without touching MainActivity.
     */
    fun installForegroundPrompt(app: Application) {
        val direct = AppSettings.effectiveBitPerfectMode() == BitPerfectMode.USB_DIRECT
        setAttachPromptEnabled(app, direct)
        app.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    if (activity is UsbAttachActivity) return
                    synchronized(this@UsbDirectDevices) {
                        resumedActivityRef = WeakReference(activity)
                    }
                    val isDirect = AppSettings.effectiveBitPerfectMode() == BitPerfectMode.USB_DIRECT
                    setAttachPromptEnabled(activity, isDirect)
                    if (isDirect) {
                        init(activity)
                        // Short delay lets any just-answered system permission broadcast deliver
                        // before deciding whether a prompt is still needed.
                        schedulePermissionRequest(activity, delayMs = RESUME_PROMPT_GRACE_MS)
                    }
                }
                override fun onActivityCreated(a: Activity, s: Bundle?) = Unit
                override fun onActivityStarted(a: Activity) = Unit
                override fun onActivityPaused(a: Activity) {
                    synchronized(this@UsbDirectDevices) {
                        if (resumedActivityRef?.get() === a) resumedActivityRef = null
                    }
                }
                override fun onActivityStopped(a: Activity) = Unit
                override fun onActivitySaveInstanceState(a: Activity, o: Bundle) = Unit
                override fun onActivityDestroyed(a: Activity) = Unit
            },
        )
    }
}
