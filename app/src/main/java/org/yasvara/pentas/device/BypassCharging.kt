/*
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.device

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import org.yasvara.pentas.thermal.ThermalProfiles

private const val REQUEST = "org.yasvara.pentas.action.BYPASS_CHARGING"
private const val STATUS = "org.yasvara.pentas.action.BYPASS_STATUS"

internal class BypassCharging(val enabled: Boolean, val setEnabled: (Boolean) -> Unit)

/** Keep the native MCA path first. Device providers only implement a manual switch. */
@Composable
internal fun rememberBypassCharging(): BypassCharging? {
    val context = LocalContext.current
    if (DeviceSupport.bypassCharging) {
        val resolver = context.contentResolver
        val key = ThermalProfiles.KEY_BYPASS_CHARGING
        fun read() = Settings.System.getIntForUser(resolver, key, 0, UserHandle.USER_CURRENT) == 1
        var enabled by remember(resolver) { mutableStateOf(read()) }
        DisposableEffect(resolver) {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { enabled = read() }
            }
            resolver.registerContentObserver(Settings.System.getUriFor(key), false, observer, UserHandle.USER_CURRENT)
            enabled = read()
            onDispose { resolver.unregisterContentObserver(observer) }
        }
        return BypassCharging(enabled) { value ->
            Settings.System.putIntForUser(resolver, key, if (value) 1 else 0, UserHandle.USER_CURRENT)
        }
    }
    return rememberDeviceBypass()
}

/**
 * A single private receiver sharing our UID can provide a device-specific implementation.
 * A request without extras reads the state. Only a confirmed status updates the UI. Missing state hides it.
 */
@Composable
internal fun rememberDeviceBypass(): BypassCharging? {
    if (UserHandle.myUserId() != UserHandle.USER_SYSTEM) return null
    val context = LocalContext.current
    val target = remember(context) {
        context.packageManager.queryBroadcastReceivers(Intent(REQUEST), 0)
            .mapNotNull { it.activityInfo }
            .singleOrNull { !it.exported && it.applicationInfo.uid == Process.myUid() }
            ?.let { ComponentName(it.packageName, it.name) }
    } ?: return null

    var state by remember(target) { mutableStateOf<Boolean?>(null) }
    DisposableEffect(context, target) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                state = if (intent.hasExtra("enabled")) intent.getBooleanExtra("enabled", false) else null
            }
        }
        context.registerReceiver(receiver, IntentFilter(STATUS), Context.RECEIVER_NOT_EXPORTED)
        context.sendBroadcast(Intent(REQUEST).setComponent(target))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return BypassCharging(state ?: return null) { value ->
        context.sendBroadcast(Intent(REQUEST).setComponent(target).putExtra("enabled", value))
    }
}
