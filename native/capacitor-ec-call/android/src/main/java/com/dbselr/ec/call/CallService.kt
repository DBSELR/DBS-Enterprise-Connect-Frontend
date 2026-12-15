package com.dbselr.ec.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallsManager
import android.telecom.DisconnectCause
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.AudioOptions
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Hosts one call at a time: registers it with Android Telecom through Core-Telecom,
 * shows the CallStyle notification (full-screen on a locked phone), runs LiveKit audio,
 * and talks to the backend with the device credential.
 */
class CallService : LifecycleService() {
    companion object {
        const val ACTION_INCOMING = "com.dbselr.ec.call.INCOMING"
        const val ACTION_OUTGOING = "com.dbselr.ec.call.OUTGOING"
        const val ACTION_ANSWER = "com.dbselr.ec.call.ANSWER"
        const val ACTION_DECLINE = "com.dbselr.ec.call.DECLINE"
        const val ACTION_HANGUP = "com.dbselr.ec.call.HANGUP"
        const val EXTRA_CALL_ID = "call_id"
        const val EXTRA_CALLER_NAME = "caller_name"
        const val EXTRA_EXPIRES_AT = "expires_at"
        const val EXTRA_URL = "url"
        const val EXTRA_TOKEN = "token"
        private const val CHANNEL_INCOMING = "ec_calls_incoming"
        private const val CHANNEL_ONGOING = "ec_calls_ongoing"
        private const val NOTIFICATION_ID = 4711
    }

    private lateinit var callsManager: CallsManager
    private var scope: CallControlScope? = null
    private var callId: String? = null
    private var name: String = ""
    private var outgoing = false
    private var answered = false
    private var room: Room? = null
    private var pollJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        callsManager = CallsManager(this)
        callsManager.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE)
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_INCOMING -> onIncoming(intent)
            ACTION_OUTGOING -> onOutgoing(intent)
            ACTION_ANSWER -> lifecycleScope.launch { answer() }
            ACTION_DECLINE -> lifecycleScope.launch { endLocal() }
            ACTION_HANGUP -> lifecycleScope.launch { endLocal() }
        }
        return START_NOT_STICKY
    }

    // ---- Incoming -------------------------------------------------------------------

    private fun onIncoming(intent: Intent) {
        val id = intent.getStringExtra(EXTRA_CALL_ID) ?: return stopSelf()
        if (callId != null && callId != id) {
            // Already on a call: Phase 0 supports one call at a time.
            EventLog.record(this, "error", id, "busy with $callId")
            return
        }
        callId = id
        name = intent.getStringExtra(EXTRA_CALLER_NAME) ?: "Colleague"
        outgoing = false
        // Foreground first (5-second rule), with the incoming-call notification.
        ServiceCompat.startForeground(this, NOTIFICATION_ID, incomingNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
        EventLog.record(this, "ringing_shown", id)

        val expired = intent.getStringExtra(EXTRA_EXPIRES_AT)
            ?.let { runCatching { Instant.parse(it) }.getOrNull() }
            ?.isBefore(Instant.now()) == true
        if (expired) {
            EventLog.record(this, "ended", id, "push arrived after the call expired")
            finish()
            return
        }
        addToTelecom(CallAttributesCompat.DIRECTION_INCOMING)
        startPolling()
    }

    private fun addToTelecom(direction: Int) {
        val attrs = CallAttributesCompat(
            displayName = name,
            address = Uri.parse("ec:${callId}"),
            direction = direction,
            callType = CallAttributesCompat.CALL_TYPE_AUDIO_CALL,
            callCapabilities = 0,
        )
        lifecycleScope.launch {
            try {
                callsManager.addCall(
                    attrs,
                    onAnswer = { _ -> answer() },  // answered from a watch, car or headset
                    onDisconnect = { _ -> endLocal() },
                    onSetActive = { },
                    onSetInactive = { },
                ) {
                    scope = this
                }
            } catch (e: Exception) {
                EventLog.record(this@CallService, "error", callId, "addCall: ${e.message}")
            }
        }
    }

    /** Stops ringing when the caller cancels or it times out; ends a call the other side left. */
    private fun startPolling() {
        pollJob?.cancel()
        pollJob = lifecycleScope.launch {
            val id = callId ?: return@launch
            while (true) {
                delay(1500)
                val info = runCatching { CallApi.state(this@CallService, id) }.getOrNull() ?: continue
                if (info.state == "ended") {
                    EventLog.record(this@CallService, "ended", id, "remote: ${info.endReason}")
                    scope?.disconnect(DisconnectCause(DisconnectCause.REMOTE))
                    finish()
                    return@launch
                }
            }
        }
    }

    private suspend fun answer() {
        val id = callId ?: return
        if (answered) return
        answered = true
        EventLog.record(this, "answered", id)
        pollJob?.cancel()
        try {
            val join = CallApi.accept(this, id)
            EventLog.record(this, "accept_ok", id)
            val result = scope?.answer(CallAttributesCompat.CALL_TYPE_AUDIO_CALL)
            if (result is CallControlResult.Error) {
                EventLog.record(this, "error", id, "telecom answer: ${result.errorCode}")
            }
            notify(ongoingNotification())
            connect(join)
            startPolling()
        } catch (e: Exception) {
            EventLog.record(this, "error", id, "answer: ${e.message}")
            scope?.disconnect(DisconnectCause(DisconnectCause.ERROR))
            finish()
        }
    }

    // ---- Outgoing (caller side) -------------------------------------------------------

    private fun onOutgoing(intent: Intent) {
        callId = intent.getStringExtra(EXTRA_CALL_ID) ?: return stopSelf()
        name = intent.getStringExtra(EXTRA_CALLER_NAME) ?: "Colleague"
        outgoing = true
        answered = true
        ServiceCompat.startForeground(this, NOTIFICATION_ID, ongoingNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        addToTelecom(CallAttributesCompat.DIRECTION_OUTGOING)
        val join = LiveKitJoin(intent.getStringExtra(EXTRA_URL)!!, "call-$callId",
            intent.getStringExtra(EXTRA_TOKEN)!!)
        lifecycleScope.launch {
            try {
                connect(join)
                scope?.setActive()
            } catch (e: Exception) {
                EventLog.record(this@CallService, "error", callId, "connect: ${e.message}")
                finish()
            }
        }
    }

    // ---- Media ------------------------------------------------------------------------

    private suspend fun connect(join: LiveKitJoin) {
        // Telecom owns routing (earpiece, speaker, Bluetooth), so LiveKit must not.
        val audio = getSystemService(AudioManager::class.java)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        val r = LiveKit.create(
            applicationContext,
            overrides = LiveKitOverrides(audioOptions = AudioOptions(audioHandler = NoAudioHandler())),
        )
        room = r
        r.connect(join.url, join.token)
        r.localParticipant.setMicrophoneEnabled(true)
        EventLog.record(this, "media_connected", callId, "room ${join.room}")
        lifecycleScope.launch {
            r.events.collect { event ->
                if (event is RoomEvent.ParticipantDisconnected || event is RoomEvent.Disconnected) {
                    EventLog.record(this@CallService, "ended", callId, "remote left the room")
                    scope?.disconnect(DisconnectCause(DisconnectCause.REMOTE))
                    finish()
                }
            }
        }
    }

    // ---- Ending -----------------------------------------------------------------------

    private suspend fun endLocal() {
        val id = callId ?: return finish()
        if (!outgoing) {
            runCatching {
                if (answered) CallApi.hangup(this, id) else CallApi.decline(this, id)
            }.onFailure { EventLog.record(this, "error", id, "end: ${it.message}") }
            if (!answered) EventLog.record(this, "declined", id)
        }
        EventLog.record(this, "ended", id, "local")
        scope?.disconnect(DisconnectCause(DisconnectCause.LOCAL))
        finish()
    }

    private fun finish() {
        pollJob?.cancel()
        room?.disconnect()
        room?.release()
        room = null
        getSystemService(AudioManager::class.java).mode = AudioManager.MODE_NORMAL
        callId = null
        scope = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---- Notifications ----------------------------------------------------------------

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        val ring = NotificationChannel(CHANNEL_INCOMING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val ongoing = NotificationChannel(CHANNEL_ONGOING, "Ongoing calls", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(ring)
        nm.createNotificationChannel(ongoing)
    }

    private fun servicePending(action: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, Intent(this, CallService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun incomingNotification(): Notification {
        val person = Person.Builder().setName(name).setImportant(true).build()
        val fullScreen = PendingIntent.getActivity(this, 1,
            Intent(this, IncomingCallActivity::class.java)
                .putExtra(EXTRA_CALLER_NAME, name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL_INCOMING)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(name)
            .setContentText("Enterprise Connect call")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setFullScreenIntent(fullScreen, true)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(person,
                servicePending(ACTION_DECLINE, 2), servicePending(ACTION_ANSWER, 3)))
            .build()
    }

    private fun ongoingNotification(): Notification {
        val person = Person.Builder().setName(name).setImportant(true).build()
        return NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle(name)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(person, servicePending(ACTION_HANGUP, 4)))
            .build()
    }

    private fun notify(n: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, n,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, n)
        }
    }
}

/** Starts the service for the plugin's outgoing-call and hang-up calls. */
internal fun Context.callServiceIntent(action: String) = Intent(this, CallService::class.java).setAction(action)
