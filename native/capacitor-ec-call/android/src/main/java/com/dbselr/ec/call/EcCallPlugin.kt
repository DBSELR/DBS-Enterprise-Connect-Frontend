package com.dbselr.ec.call

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.net.Uri
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.PermissionState
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.annotation.Permission
import com.getcapacitor.annotation.PermissionCallback
import com.google.firebase.messaging.FirebaseMessaging

@CapacitorPlugin(
    name = "EcCall",
    permissions = [
        Permission(alias = "microphone", strings = [Manifest.permission.RECORD_AUDIO]),
        Permission(alias = "notifications", strings = [Manifest.permission.POST_NOTIFICATIONS]),
    ],
)
class EcCallPlugin : Plugin() {
    override fun load() {
        EventLog.listener = { e -> notifyListeners("callEvent", JSObject.fromJSONObject(e)) }
    }

    private fun status(): JSObject {
        val mic = getPermissionState("microphone")
        val notif = if (Build.VERSION.SDK_INT < 33) {
            if (NotificationManagerCompat.from(context).areNotificationsEnabled()) PermissionState.GRANTED
            else PermissionState.DENIED
        } else getPermissionState("notifications")
        val out = JSObject()
            .put("microphone", mic.toString())
            .put("notifications", notif.toString())
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = context.getSystemService(NotificationManager::class.java)
            out.put("fullScreenIntent", if (nm.canUseFullScreenIntent()) "granted" else "denied")
        }
        return out
    }

    @PluginMethod
    override fun checkPermissions(call: PluginCall) {
        call.resolve(status())
    }

    @PluginMethod
    override fun requestPermissions(call: PluginCall) {
        requestAllPermissions(call, "permissionsDone")
    }

    @PermissionCallback
    private fun permissionsDone(call: PluginCall) {
        call.resolve(status())
    }

    @PluginMethod
    fun openFullScreenIntentSettings(call: PluginCall) {
        if (Build.VERSION.SDK_INT >= 34) {
            val i = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                .setData(Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
        }
        call.resolve()
    }

    @PluginMethod
    fun getPushRegistration(call: PluginCall) {
        val fm = try {
            FirebaseMessaging.getInstance()
        } catch (e: IllegalStateException) {
            call.reject("Firebase is not configured: add google-services.json to the Android app")
            return
        }
        fm.token.addOnCompleteListener { task ->
            if (task.isSuccessful && task.result != null) {
                call.resolve(JSObject().put("platform", "android").put("pushToken", task.result))
            } else {
                call.reject("Could not get an FCM token: ${task.exception?.message}")
            }
        }
    }

    @PluginMethod
    fun saveDeviceCredential(call: PluginCall) {
        val base = call.getString("apiBaseUrl")
        val id = call.getString("deviceId")
        val secret = call.getString("deviceSecret")
        if (base == null || id == null || secret == null) {
            call.reject("apiBaseUrl, deviceId and deviceSecret are required")
            return
        }
        CredentialStore.save(context, DeviceCredential(base, id, secret))
        call.resolve()
    }

    @PluginMethod
    fun clearDeviceCredential(call: PluginCall) {
        CredentialStore.clear(context)
        call.resolve()
    }

    @PluginMethod
    fun joinOutgoingCall(call: PluginCall) {
        val callId = call.getString("callId")
        val url = call.getString("url")
        val token = call.getString("token")
        if (callId == null || url == null || token == null) {
            call.reject("callId, url and token are required")
            return
        }
        val intent = context.callServiceIntent(CallService.ACTION_OUTGOING)
            .putExtra(CallService.EXTRA_CALL_ID, callId)
            .putExtra(CallService.EXTRA_CALLER_NAME, call.getString("remoteName") ?: "Colleague")
            .putExtra(CallService.EXTRA_URL, url)
            .putExtra(CallService.EXTRA_TOKEN, token)
        ContextCompat.startForegroundService(context, intent)
        call.resolve()
    }

    @PluginMethod
    fun leaveCall(call: PluginCall) {
        context.startService(context.callServiceIntent(CallService.ACTION_HANGUP))
        call.resolve()
    }

    @PluginMethod
    fun getEventLog(call: PluginCall) {
        val arr = EventLog.readAll(context)
        call.resolve(JSObject().put("events", JSArray(arr.toString())))
    }

    @PluginMethod
    fun clearEventLog(call: PluginCall) {
        EventLog.clear(context)
        call.resolve()
    }
}
