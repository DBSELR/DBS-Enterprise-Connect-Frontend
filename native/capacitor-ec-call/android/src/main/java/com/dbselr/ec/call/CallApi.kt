package com.dbselr.ec.call

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class LiveKitJoin(val url: String, val room: String, val token: String)
data class CallInfo(val id: String, val state: String, val endReason: String?)

class CallApiException(message: String) : Exception(message)

/** Backend calls made with the device credential (`Authorization: Device <id>.<secret>`). */
object CallApi {
    private suspend fun request(ctx: Context, method: String, path: String): JSONObject =
        withContext(Dispatchers.IO) {
            val cred = CredentialStore.load(ctx)
                ?: throw CallApiException("No device credential saved; open the app and sign in")
            val conn = URL(cred.apiBaseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.setRequestProperty("Authorization", "Device ${cred.deviceId}.${cred.deviceSecret}")
                if (method == "POST") {
                    conn.doOutput = true
                    conn.outputStream.use { }
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
                if (code != 200) throw CallApiException("HTTP $code: $body")
                JSONObject(body)
            } finally {
                conn.disconnect()
            }
        }

    private fun info(o: JSONObject): CallInfo {
        val c = o.getJSONObject("call")
        return CallInfo(c.getString("id"), c.getString("state"),
            if (c.isNull("end_reason")) null else c.getString("end_reason"))
    }

    suspend fun state(ctx: Context, callId: String) = info(request(ctx, "GET", "/api/v1/calls/$callId"))

    suspend fun accept(ctx: Context, callId: String): LiveKitJoin {
        val lk = request(ctx, "POST", "/api/v1/calls/$callId/accept").getJSONObject("livekit")
        return LiveKitJoin(lk.getString("url"), lk.getString("room"), lk.getString("token"))
    }

    suspend fun decline(ctx: Context, callId: String) = info(request(ctx, "POST", "/api/v1/calls/$callId/decline"))

    suspend fun hangup(ctx: Context, callId: String) = info(request(ctx, "POST", "/api/v1/calls/$callId/hangup"))
}
