package jp.xiaqui.artifact

import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RefreshUiTest {
    @Test fun qualifyingPullCancelsTheChildGestureAndFiresOnce() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        var refreshes = 0
        var childUps = 0
        var childCancels = 0
        instrumentation.runOnMainSync {
            val child = object : View(context) {
                override fun onTouchEvent(event: MotionEvent): Boolean {
                    if (event.actionMasked == MotionEvent.ACTION_UP) childUps++
                    if (event.actionMasked == MotionEvent.ACTION_CANCEL) childCancels++
                    return true
                }
            }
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
            val downTime = android.os.SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 20f, 10f, 0)
            view.dispatchTouchEvent(down)
            down.recycle()
            val up = MotionEvent.obtain(downTime, downTime + 100, MotionEvent.ACTION_UP, 20f, 200f, 0)
            view.dispatchTouchEvent(up)
            up.recycle()
        }
        instrumentation.waitForIdleSync()
        assertEquals(1, refreshes)
        assertEquals(0, childUps)
        assertEquals(1, childCancels)
    }
}
