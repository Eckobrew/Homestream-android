package com.homestream.app

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.GridLayoutManager
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
class BrowseRegressionTest {
    @Before fun clearSettings() {
        RuntimeEnvironment.getApplication().getSharedPreferences("server", Context.MODE_PRIVATE).edit().clear().commit()
    }
    private fun descendants(v: View): List<View> = listOf(v) + if (v is ViewGroup)
        (0 until v.childCount).flatMap { descendants(v.getChildAt(it)) } else emptyList()
    private fun invoke(activity: MainActivity, method: String, vararg args: Any) {
        MainActivity::class.java.declaredMethods.first { it.name == method && it.parameterCount == args.size }
            .apply { isAccessible = true }.invoke(activity, *args)
    }
    private fun waitUntil(condition: () -> Boolean) {
        repeat(250) {
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("Timed out waiting for UI", condition())
    }
    private fun api(activity: MainActivity, server: MockWebServer) {
        val settings = object : ConnectionSettings {
            override val baseUrl = server.url("/").toString()
            override val token = "test-token"
            override var profile = ""
        }
        MainActivity::class.java.getDeclaredField("api").apply { isAccessible = true }.set(activity, HomeStreamApi(settings))
    }
    @Test fun repeatedSearchReplacesRowsAndClearingRemovesResults() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"results":[{"id":"one","title":"First title","type":"Movie","status":"available"}]}"""))
            server.enqueue(MockResponse().setBody("""{"results":[{"id":"two","title":"Second title","type":"Movie","status":"available"}]}"""))
            Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                ShadowDialog.getLatestDialog().dismiss()
                api(activity, server)
                invoke(activity, "openSearch")
                val input = descendants(activity.window.decorView).filterIsInstance<EditText>().first()
                input.setText("First")
                waitUntil { descendants(activity.window.decorView).any { it.contentDescription?.toString()?.startsWith("First title,") == true } }
                input.setText("Second")
                waitUntil { descendants(activity.window.decorView).any { it.contentDescription?.toString()?.startsWith("Second title,") == true } }
                assertFalse(descendants(activity.window.decorView).any { it.contentDescription?.toString()?.startsWith("First title,") == true })
                input.setText("")
                assertFalse(descendants(activity.window.decorView).any { it.contentDescription?.toString()?.startsWith("Second title,") == true })
            }
        }
    }
    @Test fun slowHomeResponseDoesNotReplaceSearch() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{\"sections\":[]}").setBodyDelay(300, TimeUnit.MILLISECONDS))
            Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                ShadowDialog.getLatestDialog().dismiss()
                api(activity, server)
                invoke(activity, "loadTab", "home")
                invoke(activity, "openSearch")
                repeat(60) { shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS); Thread.sleep(10) }
                assertTrue(descendants(activity.window.decorView).filterIsInstance<EditText>().any { it.hint == "Search movies, series, requests…" })
            }
        }
    }
    @Test fun catalogRecyclesLargeLibrariesAndFitsNarrowPhones() {
        MockWebServer().use { server ->
            Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                ShadowDialog.getLatestDialog().dismiss()
                api(activity, server)
                MainActivity::class.java.getDeclaredField("screen").apply { isAccessible = true }.set(activity, "catalog-movies")
                invoke(activity, "shell")
                val items = List(1000) { Media(JSONObject().put("id", "$it").put("title", "Movie $it")) }
                invoke(activity, "renderCatalog", "movies", "All", items)
                val root = activity.findViewById<View>(android.R.id.content)
                repeat(3) {
                    root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
                    root.layout(0, 0, 360, 800)
                    shadowOf(Looper.getMainLooper()).idle()
                }
                val grid = descendants(root).filterIsInstance<RecyclerView>().single()
                assertEquals(1000, grid.adapter!!.itemCount)
                assertTrue(grid.childCount > 0)
                assertTrue(grid.childCount < 50)
                assertEquals(2, (grid.layoutManager as GridLayoutManager).spanCount)
                for (i in 0 until grid.childCount) assertTrue(grid.getChildAt(i).right <= grid.width)
            }
        }
    }
    @Test fun homeContinuationLoadsAfterStagedContentIsMovedOntoTheVisibleScreen() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"sections":[{"id":"recommended-for-you","title":"Recommended for You","items":[{"id":"tmdb-movie-991","tmdbId":991,"title":"Automatic recommendation","type":"Movie","source":"tmdb"}]}],"recommendationsPending":false}"""))
            Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
                val activity = controller.get()
                ShadowDialog.getLatestDialog().dismiss()
                api(activity, server)
                invoke(activity, "shell")
                val visible = MainActivity::class.java.getDeclaredField("content").apply { isAccessible = true }.get(activity) as android.widget.LinearLayout
                val staged = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL }
                invoke(activity, "attachHomeContinuation", JSONObject("""{"sections":[],"nextCursor":"fixture-cursor","recommendationsPending":true}"""), staged)
                val sentinel = staged.getChildAt(0)
                staged.removeView(sentinel)
                visible.addView(sentinel)
                val root = activity.findViewById<View>(android.R.id.content)
                root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, 360, 800)
                root.viewTreeObserver.dispatchOnGlobalLayout()
                waitUntil { descendants(visible).filterIsInstance<android.widget.TextView>().any { it.text.toString() == "Recommended for You" } }
                val request = server.takeRequest(1, TimeUnit.SECONDS)!!
                assertTrue(request.path!!.contains("cursor=fixture-cursor"))
                assertFalse(descendants(visible).filterIsInstance<android.widget.TextView>().any { it.text.toString().contains("Load more recommendations") })
            }
        }
    }

    @Test fun expiredHomeCursorRecoversWithoutReplacingVisibleContentOrScroll() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"Feed expired"}"""))
            server.enqueue(MockResponse().setBody("""{"sections":[{"id":"new-row","title":"Recovered recommendations","items":[{"id":"tmdb-movie-992","tmdbId":992,"title":"Recovered movie","type":"Movie","source":"tmdb"}]}],"recommendationsPending":false,"heroItems":[{"id":"unexpected-hero","title":"Do not replace the visible hero"}]}"""))
            Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
                val activity = controller.get(); ShadowDialog.getLatestDialog().dismiss(); api(activity, server)
                invoke(activity, "shell")
                val field = MainActivity::class.java.getDeclaredField("content").apply { isAccessible = true }
                val visible = field.get(activity) as android.widget.LinearLayout
                val marker = android.widget.TextView(activity).apply { text = "Already expanded row"; minHeight = 1600 }
                visible.addView(marker)
                val viewport = visible.parent as android.widget.ScrollView
                val root = activity.findViewById<View>(android.R.id.content)
                root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, 360, 800)
                viewport.scrollTo(0, 300)
                val beforeScroll = viewport.scrollY
                invoke(activity, "attachHomeContinuation", JSONObject("""{"sections":[{"id":"existing-row"}],"nextCursor":"expired","recommendationsPending":true}"""), visible)
                root.viewTreeObserver.dispatchOnGlobalLayout()
                waitUntil { descendants(visible).filterIsInstance<android.widget.TextView>().any { it.text.toString() == "Recovered recommendations" } }
                assertSame(visible, field.get(activity)); assertSame(visible, marker.parent)
                assertEquals(beforeScroll, viewport.scrollY)
                val first = server.takeRequest(1, TimeUnit.SECONDS)!!
                val recovery = server.takeRequest(1, TimeUnit.SECONDS)!!
                assertEquals("expired", first.requestUrl!!.queryParameter("cursor"))
                assertNull(recovery.requestUrl!!.queryParameter("cursor"))
                val heroes = MainActivity::class.java.getDeclaredField("heroItems").apply { isAccessible = true }.get(activity) as List<*>
                assertTrue(heroes.isEmpty())
            }
        }
    }

    @Test fun backgroundHomeRevalidationDoesNotCollapseExpandedRows() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"feedId":"fresh","sections":[],"recommendationsPending":false}""").setBodyDelay(300, TimeUnit.MILLISECONDS))
            Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
                val activity = controller.get(); ShadowDialog.getLatestDialog().dismiss(); api(activity, server)
                val api = MainActivity::class.java.getDeclaredField("api").apply { isAccessible = true }.get(activity) as HomeStreamApi
                val params = mapOf("pageSize" to "6")
                val key = HomeStreamApi::class.java.getDeclaredMethod("cacheKey", String::class.java, Map::class.java).apply { isAccessible = true }.invoke(api, "home", params) as String
                BrowseCache.put(key, JSONObject("""{"feedId":"cached","sections":[],"recommendationsPending":false}"""), seed = true)
                invoke(activity, "loadTab", "home")
                val field = MainActivity::class.java.getDeclaredField("content").apply { isAccessible = true }
                val visible = field.get(activity) as android.widget.LinearLayout
                val marker = android.widget.TextView(activity).apply { text = "Keep the expanded feed" }
                visible.addView(marker)
                waitUntil { api.cached("home", params)?.optString("feedId") == "fresh" }
                repeat(5) { shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS) }
                assertSame(visible, field.get(activity)); assertSame(visible, marker.parent)
                assertEquals("fresh", api.cached("home", params)?.optString("feedId"))
            }
        }
    }

    @Test fun serverFeatureUpdatesChangeNavigationWithoutReloadingTheScreen() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get(); ShadowDialog.getLatestDialog().dismiss()
            invoke(activity, "shell")
            val rootField = MainActivity::class.java.getDeclaredField("root").apply { isAccessible = true }
            val contentField = MainActivity::class.java.getDeclaredField("content").apply { isAccessible = true }
            val root = rootField.get(activity) as View
            val content = contentField.get(activity) as android.widget.LinearLayout
            val marker = android.widget.TextView(activity).apply { text = "Keep browsing" }; content.addView(marker)
            var reloads = 0
            MainActivity::class.java.getDeclaredField("screenLoader").apply { isAccessible = true }.set(activity, { reloads++ })
            invoke(activity, "applyServerCapabilities", JSONObject().put("youtubeEnabled", false))
            assertEquals(0, reloads); assertSame(root, rootField.get(activity)); assertSame(content, marker.parent)
            val navigation = root.findViewById<View>(R.id.phone_bottom_navigation)
            assertFalse(descendants(navigation).filterIsInstance<android.widget.TextView>().any { it.text == "YouTube" })
            invoke(activity, "applyServerCapabilities", JSONObject().put("youtubeEnabled", true))
            assertTrue(descendants(root.findViewById(R.id.phone_bottom_navigation)).filterIsInstance<android.widget.TextView>().any { it.text == "YouTube" })
            assertSame(content, contentField.get(activity)); assertEquals(0, reloads)
        }
    }

}
