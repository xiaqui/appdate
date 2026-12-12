package jp.xiaqui.artifact

import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RefreshUiTest {
    @Test fun qualifyingPullCancelsTheChildGestureAndFiresOnce() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        var refreshes = 0
        var childDowns = 0
        var childUps = 0
        var childCancels = 0
        instrumentation.runOnMainSync {
            val child = object : View(context) {
                override fun onTouchEvent(event: MotionEvent): Boolean {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) childDowns++
                    if (event.actionMasked == MotionEvent.ACTION_UP) childUps++
                    if (event.actionMasked == MotionEvent.ACTION_CANCEL) childCancels++
                    return true
                }
            }
            // ScrollView measures its child with an unspecified height. A bare View
            // otherwise has zero desired height, so DOWN never reaches the child.
            child.minimumHeight = 80
            val view = object : PullRefreshScrollView(context) {
                override fun post(action: Runnable): Boolean { action.run(); return true }
            }.apply {
                addView(child, android.view.ViewGroup.LayoutParams(400, 80))
                onPullRefresh = { refreshes++ }
                measure(
                    View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY)
                )
                layout(0, 0, 400, 400)
            }
            assertTrue("Child must have a nonempty hit area", child.height >= 80)
            val downTime = android.os.SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 20f, 10f, 0)
            view.dispatchTouchEvent(down)
            down.recycle()
            assertEquals("Child must own the initial gesture", 1, childDowns)
            val endY = 10f + 80f * context.resources.displayMetrics.density
            val up = MotionEvent.obtain(downTime, downTime + 100, MotionEvent.ACTION_UP, 20f, endY, 0)
            view.dispatchTouchEvent(up)
            up.recycle()
        }
        instrumentation.waitForIdleSync()
        assertEquals(1, refreshes)
        assertEquals(0, childUps)
        assertEquals(1, childCancels)
    }
}
