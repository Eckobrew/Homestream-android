package com.homestream.app

import android.graphics.Rect
import android.view.View
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

/** Stable exposure identity survives recycled cards. Never count offscreen or background impressions. */
object RecommendationTelemetry {
    private val origins = ConcurrentHashMap<String, JSONObject>()
    private val shown = ConcurrentHashMap<String, Long>()
    fun item(item: Media, row: String, profile: String): Media {
        val key = "$profile|$row|${item.id}"
        val origin = item.json.optJSONObject("recommendation") ?: origins.getOrPut(key) { JSONObject().put("id", java.util.UUID.randomUUID().toString()).put("rowId", row.take(120)) }
        if (origins.size > 2000) origins.keys.take(500).forEach { origins.remove(it); shown.remove(it) }
        return Media(JSONObject(item.json.toString()).put("recommendation", origin))
    }
    suspend fun event(api: HomeStreamApi, media: Media, event: String, sessionId: String? = null, playableId: String? = null) {
        val value = JSONObject().put("item", compact(media)).put("event", event)
        media.json.optJSONObject("recommendation")?.let { value.put("recommendation", it) }
        if (sessionId != null) value.put("sessionId", sessionId)
        if (playableId != null) value.put("playableId", playableId)
        api.call("recommendations", body = JSONObject().put("action", "events").put("events", JSONArray().put(value)))
    }
    fun compact(media: Media): JSONObject = JSONObject().apply {
        listOf("id", "title", "type", "tmdbId", "genres", "year", "durationMinutes", "source").forEach { key -> if (media.json.has(key)) put(key, media.json.get(key)) }
    }
    fun watch(view: View, media: Media, profile: String, send: (Media) -> Unit) {
        val key = "$profile|${media.json.optJSONObject("recommendation")?.optString("rowId")}|${media.id}"
        val rect = Rect()
        var pending: Runnable? = null
        val listener = android.view.ViewTreeObserver.OnScrollChangedListener {
            pending?.let { view.removeCallbacks(it) }; pending = null
            val area = view.width.toLong() * view.height
            if (!view.isShown || !view.hasWindowFocus() || area <= 0 || !view.getGlobalVisibleRect(rect) || rect.width().toLong() * rect.height() < area * 0.6) return@OnScrollChangedListener
            if (System.currentTimeMillis() - (shown[key] ?: 0L) < 30 * 60000) return@OnScrollChangedListener
            val task = Runnable {
                if (view.isShown && view.hasWindowFocus() && view.getGlobalVisibleRect(rect) && rect.width().toLong() * rect.height() >= area * 0.6) { shown[key] = System.currentTimeMillis(); send(media) }
            }
            pending = task; view.postDelayed(task, 1000)
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { v.viewTreeObserver.addOnScrollChangedListener(listener); v.post { listener.onScrollChanged() } }
            override fun onViewDetachedFromWindow(v: View) { pending?.let { v.removeCallbacks(it) }; if (v.viewTreeObserver.isAlive) v.viewTreeObserver.removeOnScrollChangedListener(listener) }
        })
    }
}
