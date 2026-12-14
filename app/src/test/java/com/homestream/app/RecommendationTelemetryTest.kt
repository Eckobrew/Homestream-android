package com.homestream.app

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecommendationTelemetryTest {
    @Test fun preservesServerExposureAcrossRecycledCardsAndFeedChanges() {
        fun card(id: String) = Media(JSONObject().put("id", "tmdb-movie-1").put("type", "Movie").put("title", "Pick")
            .put("recommendation", JSONObject().put("id", id).put("rowId", "recommended-for-you")))
        val first = RecommendationTelemetry.item(card("first-feed"), "recommended-for-you", "adult-a")
        val recycled = RecommendationTelemetry.item(first, "recommended-for-you", "adult-a")
        val refreshed = RecommendationTelemetry.item(card("second-feed"), "recommended-for-you", "adult-a")
        assertEquals("first-feed", recycled.json.getJSONObject("recommendation").getString("id"))
        assertEquals("second-feed", refreshed.json.getJSONObject("recommendation").getString("id"))
    }
    @Test fun reportsSystemWideLearningWithoutClaimingLiveInfluence() {
        val engine = JSONObject().put("trainingOnly", true).put("paramCount", 13882).put("featureCount", 24)
            .put("models", org.json.JSONArray().put(JSONObject().put("profile", "Another profile").put("updates", 4).put("v2Brier", JSONObject.NULL)
                .put("promotion", JSONObject().put("reason", "Needs more evidence"))))
        val rows = RecommendationDiagnostics.sections(JSONObject().put("diagnostics", JSONObject().put("standaloneRecommender", engine)))
            .first { it.title == "System recommender · learning" }.rows
        assertTrue(rows.any { it.contains("Learning-only") })
        assertTrue(rows.any { it.contains("all accounts/profiles") })
        assertTrue(rows.any { it.contains("Another profile") && it.contains("Needs more evidence") })
    }
}
