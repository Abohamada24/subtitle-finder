package com.arabsubs.app

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.arabsubs.app.data.*
import com.arabsubs.app.ui.*
import com.arabsubs.core.model.*
import com.arabsubs.core.source.*
import com.arabsubs.core.util.Http
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the real screens with real sources (needs internet). Run: SHOTS=/some/dir ./gradlew :app:testDebugUnitTest --tests '*ScreenshotTest*' */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun shot(name: String) {
        val dir = File(System.getenv("SHOTS") ?: return).apply { mkdirs() }
        val main = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(main.width, main.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val wm = Class.forName("android.view.WindowManagerGlobal")
        val g = wm.getMethod("getInstance").invoke(null)
        val f = wm.getDeclaredField("mViews").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val views = (f.get(g) as List<android.view.View>).toList()
        for (v in views) {
            if (v.width == 0 || v.height == 0) continue
            val loc = IntArray(2); v.getLocationOnScreen(loc)
            if (v !== main) c.drawColor(0x66000000)
            c.save(); c.translate(loc[0].toFloat(), loc[1].toFloat()); v.draw(c); c.restore()
        }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun click(text: String) {
        rule.runOnUiThread {
            val n = rule.onNodeWithText(text).fetchSemanticsNode()
            n.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action?.invoke()
        }
    }

    @Test fun screens() {
        if (System.getenv("SHOTS") == null) return
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val keys = KeyStore(ctx)
        val http = Http()
        val sources = SourceRegistry.all(http, keys)
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDb::class.java).allowMainThreadQueries().build()
        val vm = MainViewModel(SubtitleAggregator(sources, Cinemeta(http)), sources, db.dao(), SubtitleSaver(ctx, keys), ImdbSuggest(http), UpdateChecker(http), keys)
        rule.setContent { MaterialTheme { AppRoot(vm) } }
        rule.waitForIdle()
        shot("1-main")
        rule.mainClock.autoAdvance = false
        fun adv(ms: Long = 700) { rule.mainClock.advanceTimeBy(ms); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
        rule.runOnUiThread { vm.search("Breaking Bad", MediaType.SERIES, 1, null) }
        val end = System.currentTimeMillis() + 120_000
        while (!vm.ui.value.searched && System.currentTimeMillis() < end) { Thread.sleep(300); adv(300) }
        adv(1500)
        val res = vm.ui.value.results
        val o = FilterOptions.of(res, ResultFilter())
        println("SHOTRESULTS ${res.size} seasons=${o.seasons} eps=${o.episodes} formats=${o.formats} sites=${o.sources.map { it.second }} hi=${o.hasHearingImpaired}")
        shot("4-filters-unfiltered")
        val ep = o.episodes.firstOrNull()
        rule.runOnUiThread { vm.setFilter(ResultFilter(season = o.seasons.firstOrNull(), episode = ep, sourceId = o.sources.firstOrNull()?.first)) }; adv(1000)
        println("SHOTFILTERED ${res.count { vm.filter.value.matches(it) }} of ${res.size}")
        shot("5-filters-applied")
        click("Sources"); adv(); adv()
        click("Check for updates"); 
        val e2 = System.currentTimeMillis() + 30_000
        while (vm.update.value.text == null && System.currentTimeMillis() < e2) { Thread.sleep(300); adv(300) }
        adv(1000)
        println("SHOTUPDATE ${vm.update.value}")
        shot("6-updates")
    }
}
