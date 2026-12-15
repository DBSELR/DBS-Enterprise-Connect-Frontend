package com.dbselr.ec.call

import android.content.Intent
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Receives the high-priority FCM data message for a call and starts the call service at
 * once. FCM keeps an app's high priority only if these messages lead to a visible
 * notification, so the service posts the CallStyle notification immediately.
 */
class CallFirebaseService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        if (data["type"] != "call.invite") return
        val callId = data["call_id"] ?: return
        EventLog.record(this, "push_received", callId, "priority=${message.priority}")
        val intent = Intent(this, CallService::class.java)
            .setAction(CallService.ACTION_INCOMING)
            .putExtra(CallService.EXTRA_CALL_ID, callId)
            .putExtra(CallService.EXTRA_CALLER_NAME, data["caller_name"] ?: "Colleague")
            .putExtra(CallService.EXTRA_EXPIRES_AT, data["expires_at"])
        ContextCompat.startForegroundService(this, intent)
    }

    override fun onNewToken(token: String) {
        // The app sends the new token to the backend the next time the user signs in.
        EventLog.record(this, "log", null, "FCM token refreshed")
    }
}
