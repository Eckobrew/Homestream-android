package com.homestream.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationDiagnosticsTest {
    @Test fun rankingEvaluationShowsCollectionAndNullableMetricsHonestly() {
        val payload = JSONObject().put("diagnostics", JSONObject().put("rankingEvaluation", JSONObject().put("snapshots", 2).put("report", JSONObject.NULL)))
        val collecting = RecommendationDiagnostics.sections(payload).first { it.title == "End-to-end ranking evaluation" }
        assertTrue(collecting.rows.any { it.contains("24-hour") })
        val report = JSONObject().put("passed", false).put("evaluated", 1).put("holdoutTitles", 0)
            .put("arms", JSONObject().put("baseline", JSONObject().put("recall50", JSONObject.NULL)))
            .put("reasons", JSONArray().put("Need more held-out watches"))
        payload.getJSONObject("diagnostics").getJSONObject("rankingEvaluation").put("report", report)
        val rows = RecommendationDiagnostics.sections(payload).first { it.title == "End-to-end ranking evaluation" }.rows
        assertTrue(rows.any { it.contains("Not approved") })
        assertTrue(rows.any { it.contains("Need more held-out watches") })
        assertTrue(rows.any { it.contains("Recall@50 Not measured") })
        assertTrue(rows.none { it.contains("NaN") })
    }
    @Test fun fallsBackWhenBackendHasNoDiagnosticsPayload() {
        val sections = RecommendationDiagnostics.sections(JSONObject())
        assertEquals(1, sections.size)
        assertEquals("Diagnostics unavailable", sections.first().title)
        assertTrue(sections.first().rows.first().contains("Update the backend"))
    }

    @Test fun formatsMiniLmEvaluationAndCalibrationSections() {
        val payload = JSONObject()
            .put("sources", JSONArray().put(
                JSONObject().put("source", "tmdb").put("exposures", 100).put("starts", 12).put("sustained", 8).put("attempts", 14).put("failures", 1)
            ))
            .put("diagnostics", JSONObject()
                .put("generatedAt", 1700000000000L)
                .put("note", "Measurements start with this deployment.")
                .put("miniLM", JSONObject()
                    .put("mode", "shadow")
                    .put("cachedEmbeddings", 42)
                    .put("latest", JSONArray().put(
                        JSONObject().put("profile", "Nathan").put("model", "minilm:v1").put("observed", 1700000000000L).put("candidates", 1200).put("scored", 16)
                    ))
                    .put("evaluation", JSONObject()
                        .put("recallAt", 50).put("baselineRecall", 0.2).put("semanticRecall", 0.3)
                        .put("holdoutTitles", 40).put("trainingTitles", 255).put("candidateTitles", 500)
                        .put("totalMs", 33944.0).put("rssMb", 202.1)))
                .put("onlineRanker", JSONObject()
                    .put("mode", "shadow")
                    .put("pendingExposures", 4)
                    .put("profiles", JSONArray().put(
                        JSONObject().put("profile", "Nathan").put("updates", 6).put("positives", 2).put("negatives", 4)
                            .put("shadowEvaluated", 5).put("onlineWins", 2).put("baselineWins", 0).put("ties", 0)
                            .put("onlineBrier", 0.14).put("baselineBrier", 0.21)
                            .put("weights", JSONArray().put(JSONObject().put("feature", "semantic").put("weight", 0.56).put("prior", 0.50)))
                    )))
                .put("worker", JSONObject().put("status", "healthy").put("rssBytes", 104857600.0).put("updated", 1700000000000L))
                .put("api", JSONObject().put("rssBytes", 52428800.0).put("uptimeSeconds", 3600L))
                .put("artwork", JSONObject().put("entries", 120).put("bytes", 10485760.0).put("limitBytes", 536870912.0))
                .put("jobs", JSONArray().put(JSONObject().put("state", "completed").put("count", 5)))
                .put("providers", JSONArray().put(
                    JSONObject().put("provider", "mdblist").put("enabled", true).put("used", 12).put("budget", 1000).put("remaining", 988).put("interactiveReserve", 150).put("cachedEntries", 10)
                ))
                .put("metrics", JSONArray().put(
                    JSONObject().put("kind", "home-feed").put("outcome", "success").put("samples", 15).put("averageMs", 18.4).put("maximumMs", 42.0).put("firstAt", 1700000000000L)
                )))

        val sections = RecommendationDiagnostics.sections(payload)
        assertEquals(10, sections.size)
        val miniLm = sections.first { it.title == "MiniLM" }
        assertTrue(miniLm.rows.any { it.contains("Mode: shadow") })
        assertTrue(miniLm.rows.any { it.contains("Nathan: 16 / 1,200") })
        val online = sections.first { it.title == "Online ranker" }
        assertTrue(online.rows.any { it.contains("Mode: shadow") })
        assertTrue(online.rows.any { it.contains("semantic 0.56 (+0.06)") })
        val offline = sections.first { it.title == "Offline evaluation" }
        assertTrue(offline.rows.any { it.contains("Recall@50: lexical 20.0% → MiniLM 30.0%") })
        val perf = sections.first { it.title.startsWith("Performance") }
        assertTrue(perf.rows.any { it.contains("home-feed · success") })
        val providers = sections.first { it.title.startsWith("Provider budgets") }
        assertTrue(providers.rows.any { it.contains("MDBLIST · Enabled") })
    }
}
