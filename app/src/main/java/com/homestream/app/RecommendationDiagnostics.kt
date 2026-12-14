package com.homestream.app

import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal object RecommendationDiagnostics {
    data class Section(val title: String, val rows: List<String>)
    private fun number(n: Number) = String.format(Locale.getDefault(), "%,d", n.toLong())
    private fun memory(value: Double?) = value?.let { String.format(Locale.getDefault(), "%.1f MiB", it / 1048576) } ?: "Not measured"
    private fun time(value: Long) = if (value > 0) DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(value)) else "Not measured"
    private fun percent(value: Double) = String.format(Locale.getDefault(), "%.1f%%", value * 100)
    fun sections(report: JSONObject): List<Section> {
        val d = report.optJSONObject("diagnostics") ?: return listOf(Section("Diagnostics unavailable", listOf("Update the backend to view diagnostics.")))
        val model = d.optJSONObject("miniLM") ?: JSONObject()
        val latest = model.objects("latest")
        val mini = mutableListOf("Mode: ${model.optString("mode", "Not measured")}", "Shadow mode records coverage without changing recommendation order. Coverage is not accuracy.", "Cached embeddings: ${number(model.optLong("cachedEmbeddings"))}")
        latest.forEach { mini.add("${it.optString("profile")}: ${number(it.optLong("scored"))} / ${number(it.optLong("candidates"))} candidates scored · ${time(it.optLong("observed"))}") }
        if (latest.isEmpty()) mini.add("No shadow run recorded yet.")
        val evaluation = model.optJSONObject("evaluation")
        val ranking = d.optJSONObject("rankingEvaluation")
        val rankingReport = ranking?.optJSONObject("report")
        val rankingRows = buildList {
            add("${ranking?.optInt("snapshots") ?: 0} saved snapshots · ${ranking?.optInt("retentionDays", 7) ?: 7}-day retention")
            add("Frozen homepage rankings versus subsequent 2+ minute watches. Does not change live recommendations.")
            if (rankingReport == null) {
                add("Collecting data. Each snapshot needs a full 24-hour outcome window; the idle worker refreshes hourly.")
            } else {
                add(if (rankingReport.optBoolean("passed")) "Offline checks passed — controlled live trial still required" else "Not approved — collecting evidence or a check has failed")
                add("${rankingReport.optInt("evaluated")} evaluated / ${rankingReport.optInt("opportunities")} mature snapshots · ${rankingReport.optInt("pending")} pending · ${rankingReport.optInt("holdoutTitles")} distinct held-out profile/title pairs")
                add("Serving parity: ${rankingReport.optBoolean("servingParity")} · ${rankingReport.optInt("candidateMisses")} watches outside candidate pool")
                rankingReport.optJSONArray("reasons")?.let { reasons -> for (i in 0 until reasons.length()) add(reasons.optString(i)) }
                val arms = rankingReport.optJSONObject("arms")
                fun metric(obj: JSONObject?, key: String): String = if (obj == null || obj.isNull(key) || !obj.optDouble(key).isFinite()) "Not measured" else percent(obj.optDouble(key))
                listOf("baseline" to "Production baseline", "minilm" to "Baseline + MiniLM", "learned" to "Learned shadow ranker").forEach { (key, label) ->
                    val arm = arms?.optJSONObject(key)
                    add("$label: Recall@20 ${metric(arm, "recall20")} · Recall@50 ${metric(arm, "recall50")} · NDCG@10 ${metric(arm, "ndcg10")}")
                }
                val confidence = rankingReport.optJSONObject("recallLift95")
                add(if (confidence == null) "MiniLM lift: not enough mature opportunities for a confidence interval" else "MiniLM Recall@50 lift, 95% interval: ${metric(confidence, "lower")} to ${metric(confidence, "upper")}")
                rankingReport.objects("profiles").forEach { p ->
                    val metrics = p.optJSONObject("arms")
                    val name = ranking?.optJSONObject("profileNames")?.optString(p.optString("profileId"), p.optString("profileId")) ?: p.optString("profileId")
                    add("$name (${if (p.optBoolean("isKids")) "Kids" else "Adult"}): ${p.optInt("heldoutTitles")} held-out titles · baseline / MiniLM / learned Recall@50: ${metric(metrics?.optJSONObject("baseline"), "recall50")} / ${metric(metrics?.optJSONObject("minilm"), "recall50")} / ${metric(metrics?.optJSONObject("learned"), "recall50")}")
                }
                add("Generated ${time(rankingReport.optLong("generatedAt"))}. Replay excludes provider retrieval and inference. Observational comparison, not a randomised trial.")
            }
        }
        val offline = if (evaluation == null) listOf("Offline evaluation report is not configured.") else listOf(
            "Content-only comparison — not live ranking accuracy",
            "Recall@${evaluation.optInt("recallAt")}: lexical ${percent(evaluation.optDouble("baselineRecall"))} → MiniLM ${percent(evaluation.optDouble("semanticRecall"))}",
            "${evaluation.optInt("holdoutTitles")} held-out titles · ${evaluation.optInt("trainingTitles")} history titles · ${evaluation.optInt("candidateTitles")} candidates",
            "Runtime ${String.format(Locale.getDefault(), "%.1f s", evaluation.optDouble("totalMs") / 1000)} · memory ${String.format(Locale.getDefault(), "%.1f MiB", evaluation.optDouble("rssMb"))}")
        val worker = d.optJSONObject("worker") ?: JSONObject()
        val api = d.optJSONObject("api") ?: JSONObject()
        val artwork = d.optJSONObject("artwork") ?: JSONObject()
        val performance = d.objects("metrics").map { "${it.optString("kind")} · ${it.optString("outcome")}\n${number(it.optLong("samples"))} samples · avg ${String.format(Locale.getDefault(), "%.1f", it.optDouble("averageMs"))} ms · max ${String.format(Locale.getDefault(), "%.1f", it.optDouble("maximumMs"))} ms\nFirst observed: ${time(it.optLong("firstAt"))}" }
        val providers = d.objects("providers").map { "${it.optString("provider").uppercase()} · ${if (it.optBoolean("enabled")) "Enabled" else "Disabled / no key"}\n${number(it.optLong("used"))} / ${number(it.optLong("budget"))} requests · ${number(it.optLong("remaining"))} remaining\nInteractive reserve ${number(it.optLong("interactiveReserve"))} · cached responses ${number(it.optLong("cachedEntries"))}" }
        val outcomes = report.objects("sources").map { "${it.optString("source")}\n${number(it.optLong("exposures"))} exposures · ${number(it.optLong("starts"))} starts · ${number(it.optLong("sustained"))} 2+ minute watches\n${number(it.optLong("attempts"))} attempts · ${number(it.optLong("failures"))} failures" }
        val online = d.optJSONObject("onlineRanker")
        val onlineRows = if (online == null) emptyList() else buildList {
            add("Mode: ${online.optString("mode", "shadow")}")
            add("Prior-regularised online SGD learning signal weights (including MiniLM) without changing live order.")
            add("Pending unsettled exposures: ${number(online.optLong("pendingExposures"))}")
            val profiles = online.objects("profiles")
            if (profiles.isEmpty()) add("No profile models initialized yet.")
            profiles.forEach { p ->
                val evals = p.optLong("shadowEvaluated")
                val evalLine = if (evals > 0) {
                    val brier = if (!p.isNull("onlineBrier") && !p.isNull("baselineBrier"))
                        String.format(Locale.getDefault(), " · prior/model Brier %.3f → %.3f", p.optDouble("baselineBrier"), p.optDouble("onlineBrier")) else ""
                    "Shadow ($evals outcomes): online ${p.optLong("onlineWins")} · initial prior ${p.optLong("baselineWins")} · ties ${p.optLong("ties")}$brier"
                } else "No evaluated live outcomes yet."
                val weights = p.objects("weights").joinToString(" · ") { w ->
                    val diff = w.optDouble("weight") - w.optDouble("prior")
                    String.format(Locale.getDefault(), "%s %.2f (%+.2f)", w.optString("feature"), w.optDouble("weight"), diff)
                }
                add("${p.optString("profile")}: ${number(p.optLong("updates"))} updates (${number(p.optLong("positives"))} pos / ${number(p.optLong("negatives"))} neg)\n$evalLine\n$weights")
            }
        }
        val standalone = d.optJSONObject("standaloneRecommender")
        val learnedRows = standalone?.let { engine -> buildList {
            add(if (engine.optBoolean("trainingOnly", true)) "Learning-only: predictions do not change recommendations or automatic requests." else "Stage: ${engine.optJSONObject("stageConfig")?.optString("stage")}")
            add("${number(engine.optLong("paramCount"))} parameters · ${engine.optInt("featureCount")} features · all accounts/profiles")
            add("Observational metrics, not a controlled trial. Production ranks are not probabilities.")
            engine.objects("models").forEach { p ->
                val brier = if (p.isNull("v2Brier")) "Not measured" else String.format(Locale.getDefault(), "%.3f", p.optDouble("v2Brier"))
                val promotion = p.optJSONObject("promotion")
                add("${p.optString("profile")}: ${number(p.optLong("updates"))} updates · ${number(p.optLong("shadowEvaluated"))} evaluated outcomes · v2 Brier $brier\n${promotion?.optString("reason") ?: "Collecting evidence"}")
            }
            engine.objects("textEncoderShadow").forEach { t ->
                add("${t.optString("profileId")}: fixed hashed-text features vs MiniLM · ${number(t.optLong("sharedCatalogTitles"))} shared titles · ${t.optInt("holdoutCount")} held-out watches. Small content-only comparison, not live accuracy.")
            }
            engine.optJSONObject("dataset")?.objects("trainingJobs")?.forEach { j ->
                add("Training ${j.optString("profile_id")}: ${j.optString("state")}${if (j.isNull("error")) "" else " · ${j.optString("error")}"}")
            }
        } }
        return listOfNotNull(
            Section("MiniLM", mini), Section("Offline evaluation", offline),
            Section("End-to-end ranking evaluation", rankingRows),
            learnedRows?.let { Section("System recommender · learning", it) },
            if (onlineRows.isNotEmpty()) Section("Online ranker", onlineRows) else null,
            Section("Worker & API", listOf("Worker: ${worker.optString("status", "Not measured")}", "Worker memory: ${memory(if (worker.isNull("rssBytes")) null else worker.optDouble("rssBytes"))}", "Heartbeat: ${time(worker.optLong("updated"))}", "API memory: ${memory(api.optDouble("rssBytes"))}", "API uptime: ${api.optLong("uptimeSeconds") / 60} minutes", d.objects("jobs").joinToString(" · ") { "${it.optString("state")}: ${it.optInt("count")}" }.ifBlank { "No jobs in the last 24 hours" })),
            Section("Artwork cache", listOf("${number(artwork.optLong("entries"))} indexed images", "${memory(artwork.optDouble("bytes"))} / ${memory(artwork.optDouble("limitBytes"))}", "Server disk cache; browsing and prefetch measurements are separate.")),
            Section("Provider budgets · UTC today", providers + "HomeStream usage only. Other applications using these credentials are not counted."),
            Section("Performance · last 7 days", listOf("Measurements start with this deployment. Deduplicated requests count once. Timings are averages and maxima, not percentiles.") + performance.ifEmpty { listOf("No timing samples yet. Browse normally to collect data.") }),
            Section("Recommendation outcomes · 30 days", outcomes.ifEmpty { listOf("No attributed outcomes yet.") } + d.optString("note")),
            Section("Last updated", listOf(time(d.optLong("generatedAt")), "Use Refresh to fetch current diagnostics.")))
    }
}
