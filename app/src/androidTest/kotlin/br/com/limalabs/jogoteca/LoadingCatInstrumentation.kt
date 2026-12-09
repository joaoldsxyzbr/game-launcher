package br.com.limalabs.jogoteca

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.widget.FrameLayout
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/** Invoke with adb shell am instrument -w <debug applicationId>.test/.LoadingCatInstrumentation. */
class LoadingCatInstrumentation : Instrumentation() {
    private var startupProbe = false
    private var probeHeader = false
    private var singleSplashProbe = false
    private var foundSecondSplash = false
    private var header: LoadingCatView? = null
    private var headerRest: Bitmap? = null
    private var lastHeaderAtRest = true
    private var headerMovesAfterReady = false
    private var headerMovedBeforeReady = false
    private var firstVisibleWink: Long? = null
    private var lastVisibleWink: Long? = null
    private var firstReopenedEye: Long? = null
    private var mostVisibleWink = 0f
    private var winkFrame: Bitmap? = null
    private var activityCreatedAt = 0L
    private val loadingDraws = mutableListOf<Long>()
    private var readyDrawAt: Long? = null

    override fun callActivityOnCreate(activity: Activity, state: Bundle?) {
        super.callActivityOnCreate(activity, state)
        if (!startupProbe) return
        activityCreatedAt = SystemClock.uptimeMillis()
        val root = activity.window.decorView
        root.viewTreeObserver.addOnPreDrawListener {
            val cat = findLoadingCat(root)
            if (singleSplashProbe && cat != null) foundSecondSplash = true
            if (cat != null && cat.isShown && cat.width > 0) {
                loadingDraws.add(SystemClock.uptimeMillis())
            } else if (readyDrawAt == null && !showsLoadingCaption(root)) {
                readyDrawAt = SystemClock.uptimeMillis()
            }
            if (probeHeader) observeHeader(root)
            true
        }
    }

    private fun observeHeader(root: android.view.View) {
        val logo = findLoadingCat(root, true) ?: return
        header = logo
        if (!logo.isShown || logo.width == 0 || logo.height == 0) return
        val frame = Bitmap.createBitmap(logo.width, logo.height, Bitmap.Config.ARGB_8888)
        logo.draw(Canvas(frame))
        val resting = headerRest
        if (resting == null) {
            headerRest = frame
        } else {
            lastHeaderAtRest = resting.sameAs(frame)
            if (!lastHeaderAtRest) {
                if (readyDrawAt == null) headerMovedBeforeReady = true else headerMovesAfterReady = true
            }
            val difference = rightEyeLightness(frame) - rightEyeLightness(resting)
            if (difference > .20f) {
                val time = SystemClock.uptimeMillis()
                if (firstVisibleWink == null) firstVisibleWink = time
                lastVisibleWink = time
                if (difference > mostVisibleWink) {
                    mostVisibleWink = difference
                    winkFrame?.recycle()
                    winkFrame = frame.copy(Bitmap.Config.ARGB_8888, false)
                }
            } else if (firstVisibleWink != null && firstReopenedEye == null) {
                firstReopenedEye = SystemClock.uptimeMillis()
            }
            frame.recycle()
        }
    }

    private fun rightEyeLightness(frame: Bitmap): Float {
        // The header is square and has no dots, so the original art fills this view.
        var bright = 0
        var samples = 0
        for (y in (frame.height * .41f).roundToInt()..(frame.height * .477f).roundToInt()) {
            for (x in (frame.width * .365f).roundToInt()..(frame.width * .43f).roundToInt()) {
                val p = frame.getPixel(x, y)
                if ((p ushr 16 and 255) >= 170) bright++
                samples++
            }
        }
        return bright.toFloat() / samples
    }

    private fun showsLoadingCaption(view: android.view.View): Boolean {
        if (view is android.widget.TextView && view.isShown && view.text.toString() == "Procurando jogos\u2026") {
            return true
        }
        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) {
            if (showsLoadingCaption(view.getChildAt(i))) return true
        }
        return false
    }

    private fun findLoadingCat(view: android.view.View, isHeader: Boolean = false): LoadingCatView? {
        if (view is LoadingCatView && (view.contentDescription != null) == isHeader) return view
        if (view is android.view.ViewGroup) for (index in 0 until view.childCount) {
            findLoadingCat(view.getChildAt(index), isHeader)?.let { return it }
        }
        return null
    }

    private fun inspectStartup(report: Bundle) {
        val deadline = SystemClock.uptimeMillis() + 3500L
        var sample: Pair<List<Long>, Long?> = emptyList<Long>() to null
        do {
            SystemClock.sleep(35)
            runOnMainSync { sample = loadingDraws.toList() to readyDrawAt }
        } while (sample.second == null && SystemClock.uptimeMillis() < deadline)
        val (draws, ready) = sample
        checkNotNull(ready) { "The initial library scan did not settle" }
        val lifetime = if (draws.isEmpty()) 0 else ready - draws.first()
        report.putString("stream",
            "\nSTARTUP loadingFrames=" + draws.size + " visibleMs=" + lifetime +
            " readyAfterCreateMs=" + (ready - activityCreatedAt) + "\n")
    }
    override fun onCreate(arguments: Bundle?) {
        singleSplashProbe = arguments?.getString("startup") == "single"
        probeHeader = singleSplashProbe || arguments?.getString("startup") == "header"
        startupProbe = probeHeader || arguments?.getString("startup") == "yes"
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val report = Bundle()
        var activity: Activity? = null
        var result = Activity.RESULT_CANCELED
        try {
            val launch = Intent(Intent.ACTION_MAIN).setClassName(
                targetContext.packageName, "br.com.limalabs.jogoteca.MainActivity"
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val host = startActivitySync(launch)
            activity = host
            if (startupProbe) {
                inspectStartup(report)
                if (probeHeader) {
                    SystemClock.sleep(4300L)
                    var status = BooleanArray(0)
                    var winkStats = LongArray(0)
                    var capture: Bitmap? = null
                    runOnMainSync {
                        status = booleanArrayOf(header != null, headerMovedBeforeReady, headerMovesAfterReady, lastHeaderAtRest, foundSecondSplash)
                        winkStats = longArrayOf(
                            firstVisibleWink?.let { it - (readyDrawAt ?: 0L) } ?: -1L,
                            (firstReopenedEye ?: lastVisibleWink ?: 0L) - (firstVisibleWink ?: 0L))
                        capture = winkFrame
                        winkFrame = null
                        headerRest?.recycle()
                        headerRest = null
                    }
                    check(!status[4]) { "The app still owns a second loading screen" }
                    check(status[0]) { "Missing animated header logo on a normal app launch" }
                    check(!status[1]) { "Header animated before library was ready" }
                    check(status[2] == ValueAnimator.areAnimatorsEnabled()) {
                        "Header animation did not respect readiness or motion settings"
                    }
                    check(status[3]) { "Header did not return to rest" }
                    if (ValueAnimator.areAnimatorsEnabled()) {
                        val (onset, visible) = winkStats
                        check(onset >= 400L && visible >= 630L) {
                            "Wink too early or too short: onsetMs=" + onset + " visibleMs=" + visible
                        }
                        capture?.let { bitmap ->
                            val output = File(targetContext.cacheDir, "jogoteca-header-wink.png")
                            output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                            report.putString("capture", output.absolutePath)
                            bitmap.recycle()
                        }
                    }
                    report.putString("stream", report.getString("stream") +
                        "PASS header: library already visible, motion preference respected, logo at rest at end; onsetMs=" + winkStats[0] + " visibleMs=" + winkStats[1] + ".\n")
                }
                result = Activity.RESULT_OK
                return
            }
            lateinit var cat: LoadingCatView
            runOnMainSync {
                val density = host.resources.displayMetrics.density
                val frame = FrameLayout(host)
                cat = LoadingCatView(host)
                frame.addView(cat, FrameLayout.LayoutParams(
                    (86 * density).roundToInt(), (102 * density).roundToInt()
                ))
                host.setContentView(frame)
            }
            val layoutDeadline = SystemClock.uptimeMillis() + 3000L
            var laidOut = false
            do {
                runOnMainSync { laidOut = cat.width > 0 && cat.height > 0 }
                if (!laidOut) SystemClock.sleep(20)
            } while (!laidOut && SystemClock.uptimeMillis() < layoutDeadline)
            check(laidOut) { "Test view was not laid out in time" }
            val baseline = snapshot(cat)
            val density = host.resources.displayMetrics.density
            val dotBand = minOf(baseline.height * .24f, 16f * density)
            val logoHeight = baseline.height - dotBand
            val side = minOf(baseline.width.toFloat(), logoHeight)
            val x0 = (baseline.width - side) / 2f
            val y0 = (logoHeight - side) / 2f
            val scale = side / 1254f
            fun near(bmp: Bitmap, x: Int, y: Int) =
                bmp.getPixel((x0 + x * scale).roundToInt(), (y0 + y * scale).roundToInt())
            fun changed(bmp: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Int {
                var diffs = 0
                for (y in top until bottom step 12) for (x in left until right step 12) {
                    if (near(baseline, x, y) != near(bmp, x, y)) diffs++
                }
                return diffs
            }
            check(near(baseline, 625, 429) != near(baseline, 625, 272)) {
                "Static frame must show both background and cat artwork"
            }
            fun dotStrength(bmp: Bitmap, index: Int): Int {
                val diameter = dotBand * .32f
                val x = (bmp.width / 2f + (index - 1) * diameter * 2.25f).roundToInt()
                val y = (bmp.height - dotBand / 2f).roundToInt()
                return bmp.getPixel(x, y) ushr 24
            }
            val baseDots = (0..2).map { dotStrength(baseline, it) }
            check(baseDots.all { it > 0 }) { "All three dots must be drawn, even in the static frame" }
            // Sample the actual drawing at the center of each dot beat. Exact phase
            // frames prove ordering even when the emulator drops animation frames.
            listOf(.18f, .38f, .58f).forEachIndexed { expected, progress ->
                val bitmap = snapshot(cat, progress)
                val amps = (0..2).map { dotStrength(bitmap, it) - baseDots[it] }
                check(amps[expected] > 70 && amps.withIndex().none { it.index != expected && abs(it.value) > 4 }) {
                    "Wrong leading dot at phase $progress: expected $expected, actual $amps"
                }
                bitmap.recycle()
            }
            val animationsEnabled = ValueAnimator.areAnimatorsEnabled()
            runOnMainSync { cat.setLoading(true) }
            var winkSeen = false
            var tapSeen = false
            val movingDots = mutableSetOf<Int>()

            val deadline = SystemClock.uptimeMillis() + if (animationsEnabled) 4000L else 300L
            var best: Bitmap? = null
            var bestScore = 0
            val winkRegion = 430..555
            while (SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(22)
                val bitmap = snapshot(cat)
                if (!animationsEnabled) {
                    check(baseline.sameAs(bitmap)) { "Reduced motion changed a frame" }
                    bitmap.recycle()
                    continue
                }
                val wink = changed(bitmap, winkRegion.first, 490, winkRegion.last, 618)
                val paw = changed(bitmap, 762, 825, 910, 900)
                check(changed(bitmap, 695, 490, 840, 618) == 0) { "The other eye moved" }
                check(changed(bitmap, 579, 380, 659, 470) == 0) { "The head moved" }
                winkSeen = winkSeen || wink >= 8
                tapSeen = tapSeen || paw >= 4
                val amps = (0..2).map { dotStrength(bitmap, it) - baseDots[it] }
                amps.forEachIndexed { index, amplitude -> if (abs(amplitude) > 30) movingDots.add(index) }
                val score = if (wink >= 8 && paw >= 4) wink + paw else 0
                if (score > bestScore) {
                    best?.recycle()
                    best = bitmap
                    bestScore = score
                } else bitmap.recycle()
            }
            if (animationsEnabled) {
                check(winkSeen && tapSeen && movingDots.size == 3) {
                    "Motion did not appear in all intended regions: wink=$winkSeen, tap=$tapSeen, dots=$movingDots"
                }
                checkNotNull(best) { "No frame captured wink and tap together" }.let { bitmap ->
                    val output = File(targetContext.cacheDir, "jogoteca-loading-wink.png")
                    output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    report.putString("capture", output.absolutePath)
                    bitmap.recycle()
                }
            }
            runOnMainSync { cat.setLoading(false) }
            SystemClock.sleep(120)
            val stopped = snapshot(cat)
            check(baseline.sameAs(stopped)) { "Stopped animation did not restore the original artwork" }
            baseline.recycle()
            stopped.recycle()
            report.putString("stream", "\nPASS LoadingCat: ${if (animationsEnabled) "one eye, paw, 3 sequential dots" else "static artwork, reduced motion"}; stop resets frame.\n")
            result = Activity.RESULT_OK
        } catch (failure: Throwable) {
            report.putString("stream", "\nFAIL LoadingCat:\n${failure.stackTraceToString()}\n")
        } finally {
            activity?.let { host -> runOnMainSync { host.finish() } }
            finish(result, report)
        }
    }

    private fun snapshot(view: LoadingCatView, progress: Float? = null): Bitmap {
        lateinit var bitmap: Bitmap
        runOnMainSync {
            check(view.width > 0 && view.height > 0) { "Test view was not laid out" }
            bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            if (progress == null) view.draw(Canvas(bitmap)) else view.drawAtPhase(Canvas(bitmap), progress)
        }
        return bitmap
    }
}
