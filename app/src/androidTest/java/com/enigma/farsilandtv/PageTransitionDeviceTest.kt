package com.enigma.farsilandtv

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Local response fixtures and the production navigation client. Never run on a family TV. */
@SdkSuppress(minSdkVersion = 26)
class PageTransitionDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var activity: MainActivity
    private lateinit var web: WebView
    private lateinit var client: WebViewClient
    private val pages = ConcurrentHashMap<String, Page>()
    private val gates = mutableListOf<CountDownLatch>()
    private var oldSettings: Map<String, *> = emptyMap<String, Any>()
    private val a = "https://farsiland.com/movies/transition-a/"
    private val b = "https://farsiland.com/movies/transition-b/"
    private val c = "https://farsiland.com/movies/transition-c/"
    private val metrics = JSONArray()
    private data class Page(val html: String, val gate: CountDownLatch? = null, val status: Int = 200,
                            val seen: CountDownLatch = CountDownLatch(1), var method: String? = null)

    private fun field(key: String) = MainActivity::class.java.getDeclaredField(key).apply { isAccessible = true }
    private fun ready() = field("ready").getBoolean(activity)
    private fun loader() = field("loadingScreen").get(activity) as LoadingView
    private fun call(key: String, url: String) = MainActivity::class.java.getDeclaredMethod(key, String::class.java)
        .apply { isAccessible = true }.invoke(activity, url)
    private fun onUi(body: () -> Unit) {
        var error: Throwable? = null
        instrumentation.runOnMainSync { try { body() } catch (caught: Throwable) { error = caught } }
        error?.let { throw it }
    }
    private fun await(label: String, seconds: Int = 12, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000L
        while (SystemClock.elapsedRealtime() < deadline) { if (condition()) return; Thread.sleep(25) }
        fail(label)
    }
    private fun eval(body: String): JSONObject {
        val done = CountDownLatch(1)
        var result = "{}"
        onUi { web.evaluateJavascript("(function(){try{$body}catch(e){return {error:String(e)}}})()") { result = it; done.countDown() } }
        assertTrue("JS callback", done.await(5, TimeUnit.SECONDS))
        return JSONObject(result)
    }
    private fun html(url: String, extra: String = "") = """<!doctype html><html lang="fa"><head>
        <meta name="viewport" content="width=device-width, initial-scale=1"><title>Transition fixture</title>
        </head><body data-transition="$url"><div id="single"><div class="sheader"><div class="data">
        <h1>Transition ${url.substringAfterLast("transition-")}</h1></div></div></div>
        <a id="to-b" href="$b">صفحه بعد</a><a id="fragment" href="#chapter">همین صفحه</a>
        <div id="chapter">فصل</div>$extra</body></html>"""
    private fun put(url: String, gated: Boolean = false, status: Int = 200, extra: String = ""): Page {
        val gate = if (gated) CountDownLatch(1).also(gates::add) else null
        return Page(html(url, extra), gate, status).also { pages[url] = it }
    }
    private fun load(url: String) = onUi { call("load", url) }
    private fun shown(url: String) {
        await("Prepared page was not presented: $url") {
            var value = false
            onUi { value = ready() && web.visibility == View.VISIBLE && web.url == url && loader().visibility == View.GONE }
            value
        }
        assertEquals(url, eval("return {page:document.body.dataset.transition}").getString("page"))
    }
    private fun covered() = onUi {
        assertFalse("Navigation incorrectly ready", ready())
        assertEquals("Old WebView can still draw", View.INVISIBLE, web.visibility)
        assertEquals("Loader was delayed", View.VISIBLE, loader().visibility)
        assertEquals(View.VISIBLE, (field("status").get(activity) as View).visibility)
    }
    private fun trace(event: String, url: String) = android.util.Log.i("AminTransitionFixture",
        "$event $url current=${web.url} ready=${ready()} failed=${field("failed").getBoolean(activity)} loader=${loader().visibility}")

    @Before fun setup() {
        assumeTrue("Disposable emulator only", Build.HARDWARE in setOf("ranchu", "goldfish"))
        val settings = context.getSharedPreferences("playback_settings", Context.MODE_PRIVATE)
        oldSettings = settings.all
        settings.edit().putBoolean("intro_animation", false).putBoolean("intro_sound", false).commit()
        activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        onUi {
            web = field("web").get(activity) as WebView
            web.stopLoading()
            client = web.webViewClient
            web.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val page = pages[request.url.toString()]
                    if (page == null || !request.isForMainFrame) return client.shouldInterceptRequest(view, request)
                    page.method = request.method
                    page.seen.countDown()
                    page.gate?.await(20, TimeUnit.SECONDS)
                    return WebResourceResponse("text/html", "UTF-8", page.status, if (page.status == 200) "OK" else "Unavailable",
                        mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(page.html.toByteArray()))
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = client.shouldOverrideUrlLoading(view, request)
                override fun onPageStarted(view: WebView, url: String, icon: Bitmap?) { trace("start-before",url); client.onPageStarted(view, url, icon); trace("start-after",url) }
                override fun onPageCommitVisible(view: WebView, url: String) { trace("commit",url); client.onPageCommitVisible(view, url) }
                override fun onPageFinished(view: WebView, url: String) = client.onPageFinished(view, url)
                override fun doUpdateVisitedHistory(view: WebView, url: String, reload: Boolean) = client.doUpdateVisitedHistory(view, url, reload)
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    trace("http-error-before",request.url.toString()); client.onReceivedHttpError(view, request, response); trace("http-error-after",request.url.toString())
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) = client.onReceivedError(view, request, error)
            }
        }
        put(a); put(b); put(c)
        load(a); shown(a)
    }

    @After fun cleanup() {
        gates.forEach { it.countDown() }
        if (::activity.isInitialized) {
            if (metrics.length() > 0) File(context.getExternalFilesDir(null), "transition-metrics.json").writeText(metrics.toString())
            onUi { activity.finish() }
        }
        val edit = context.getSharedPreferences("playback_settings", Context.MODE_PRIVATE).edit()
        for (key in listOf("intro_animation", "intro_sound")) {
            val value = oldSettings[key]
            if (value is Boolean) edit.putBoolean(key, value) else edit.remove(key)
        }
        edit.commit()
    }

    @Test fun nativeNavigationCoversOldPageSynchronouslyAndFirstLoaderFrameIsOpaque() {
        val pending = put(b, gated = true)
        onUi {
            val start = SystemClock.elapsedRealtime()
            call("load", b)
            metrics.put(JSONObject().put("synchronousCoverMs", SystemClock.elapsedRealtime() - start))
            assertEquals(View.VISIBLE, loader().visibility)
            assertEquals(View.INVISIBLE, web.visibility)
            val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.RED)
            LoadingView::class.java.getDeclaredMethod("drawFrame", Canvas::class.java).apply { isAccessible = true }
                .invoke(loader(), Canvas(bitmap))
            assertEquals("First loader frame must completely cover the previous document", AppThemes.palette(AppThemes.ids.first()).bg, bitmap.getPixel(0, 0))
            bitmap.recycle()
        }
        assertTrue(pending.seen.await(5, TimeUnit.SECONDS))
        covered()
        instrumentation.uiAutomation.takeScreenshot().let { bitmap ->
            File(context.getExternalFilesDir(null), "transition-loading.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        pending.gate!!.countDown(); shown(b)
    }

    @Test fun webLinkUsesOriginalRequestAndShowsLoaderBeforeResponseArrives() {
        val pending = put(b, gated = true)
        eval("document.querySelector('#to-b').click();return {}")
        assertTrue(pending.seen.await(5, TimeUnit.SECONDS))
        covered()
        assertEquals("GET", pending.method)
        pending.gate!!.countDown(); shown(b)
    }

    @Test fun staleFinishAndCommitCallbacksCannotRevealThePreviousPage() {
        val pending = put(b, gated = true)
        load(b)
        assertTrue(pending.seen.await(5, TimeUnit.SECONDS))
        onUi { client.onPageFinished(web, a); client.onPageCommitVisible(web, a); client.doUpdateVisitedHistory(web, a, false) }
        Thread.sleep(180)
        covered()
        pending.gate!!.countDown(); shown(b)
    }

    @Test fun rapidNavigationOnlyPresentsTheLatestPreparedPage() {
        val pendingB = put(b, gated = true)
        val pendingC = put(c, gated = true)
        val violations = mutableListOf<String>()
        lateinit var observer: ViewTreeObserver.OnPreDrawListener
        onUi {
            observer = ViewTreeObserver.OnPreDrawListener {
                if (web.visibility == View.VISIBLE && web.url != c) violations.add("Unrelated page visible")
                true
            }
            call("load", b)
            web.rootView.viewTreeObserver.addOnPreDrawListener(observer)
        }
        assertTrue(pendingB.seen.await(5, TimeUnit.SECONDS))
        load(c)
        pendingB.gate!!.countDown()
        assertTrue(pendingC.seen.await(5, TimeUnit.SECONDS))
        Thread.sleep(350)
        covered()
        pendingC.gate!!.countDown(); shown(c)
        onUi { web.rootView.viewTreeObserver.removeOnPreDrawListener(observer); assertTrue(violations.toString(), violations.isEmpty()) }
    }

    @Test fun sameDocumentFragmentDoesNotBlankThePageOrShowTheLoader() {
        val generation = field("generation").getInt(activity)
        eval("document.querySelector('#fragment').click();return {}")
        await("Fragment navigation missing") { eval("return {ok:location.hash==='#chapter'}").optBoolean("ok") }
        onUi {
            assertTrue(ready())
            assertEquals(generation, field("generation").getInt(activity))
            assertEquals(View.VISIBLE, web.visibility)
            assertEquals(View.GONE, loader().visibility)
        }
    }

    @Test fun backDuringPendingNavigationReturnsToLastPreparedCataloguePage() {
        load(b); shown(b)
        val pending = put(c, gated = true)
        load(c)
        assertTrue(pending.seen.await(5, TimeUnit.SECONDS))
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        pending.gate!!.countDown()
        shown(b)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        shown(a)
    }

    @Test fun failedLoadKeepsOldPageHiddenAndRetryUsesTheSameScreen() {
        val bad = "https://farsiland.com/movies/transition-error/"
        put(bad, status = 503)
        load(bad)
        await("Retry was not shown") {
            var failed = false
            onUi { failed = field("failed").getBoolean(activity) && (field("retry").get(activity) as View).visibility == View.VISIBLE }
            failed
        }
        onUi { assertEquals(View.INVISIBLE, web.visibility); assertEquals(View.GONE, loader().visibility) }
        put(bad)
        onUi { (field("retry").get(activity) as View).performClick() }
        shown(bad)
    }

    @Test fun providerFormRemainsAPostAndPlayerControlsStillInitialise() {
        val player = "https://farsiplex.com/smart-play"
        val pending = put(player, gated = true, extra = """<div class="jwplayer"><video></video></div>""")
        eval("var p=document.createElement('div');p.className='fakeplayer';var a=document.createElement('a');a.href='#';var f=document.createElement('form');f.method='POST';f.action='$player';var i=document.createElement('input');i.name='selection';i.value='local-fixture';f.appendChild(i);a.appendChild(f);a.onclick=function(){f.submit();return false;};p.appendChild(a);document.body.appendChild(p);a.click();return {}")
        assertTrue(pending.seen.await(5, TimeUnit.SECONDS))
        assertEquals("POST", pending.method)
        await("POST navigation did not cover the previous page", seconds = 1) {
            var covered = false
            onUi { covered = !ready() && web.visibility == View.INVISIBLE }
            covered
        }
        covered()
        pending.gate!!.countDown(); shown(player)
        assertTrue(eval("return {ok:!!document.querySelector('#fl-play')}").optBoolean("ok"))
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(eval("return {ok:!!document.querySelector('.fl-player-controls:not(.fl-controls-hidden)')}").optBoolean("ok"))
    }
}
