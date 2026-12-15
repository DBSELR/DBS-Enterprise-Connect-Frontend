package com.dbselr.ec.call

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Timing log for the Phase 0 test sheet, kept on disk so events from a locked phone survive. */
object EventLog {
    private const val MAX = 500
    @Volatile var listener: ((JSONObject) -> Unit)? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "ec-call-events.json")

    @Synchronized
    fun record(ctx: Context, type: String, callId: String? = null, detail: String? = null) {
        val e = JSONObject().put("type", type).put("at", System.currentTimeMillis())
        if (callId != null) e.put("callId", callId)
        if (detail != null) e.put("detail", detail)
        val all = readAll(ctx)
        all.put(e)
        val trimmed = if (all.length() > MAX) {
            JSONArray().also { out -> for (i in all.length() - MAX until all.length()) out.put(all.get(i)) }
        } else all
        file(ctx).writeText(trimmed.toString())
        listener?.invoke(e)
    }

    @Synchronized
    fun readAll(ctx: Context): JSONArray {
        val f = file(ctx)
        return if (f.exists()) runCatching { JSONArray(f.readText()) }.getOrElse { JSONArray() } else JSONArray()
    }

    @Synchronized
    fun clear(ctx: Context) {
        file(ctx).delete()
    }
}
