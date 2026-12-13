package com.homestream.app

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Resize only public TMDB artwork; keep native/scoped URLs and their access parameters intact. */
internal object ArtworkUrls {
    fun card(raw: String): String {
        val url = raw.toHttpUrlOrNull() ?: return raw
        fun resize(value: String): String {
            val image = value.toHttpUrlOrNull() ?: return value
            if (image.scheme != "https" || image.host != "image.tmdb.org" || image.port != 443) return value
            val prefix = Regex("^/t/p/(original|w1280)/")
            return if (prefix.containsMatchIn(image.encodedPath)) image.newBuilder().encodedPath(image.encodedPath.replaceFirst(prefix, "/t/p/w780/")).build().toString() else value
        }
        val source = url.queryParameter("url")
        if (source != null && url.encodedPath.matches(Regex("/api/(mobile/v1/|v1/)?image")) && url.queryParameterNames == setOf("url")) {
            val thumbnail = resize(source)
            return if (thumbnail != source) url.newBuilder().setQueryParameter("url", thumbnail).build().toString() else raw
        }
        return resize(raw)
    }
}
