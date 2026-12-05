package io.github.hanenashi.tracerr

import android.graphics.PointF
import android.util.SparseArray
import android.view.MotionEvent

/** One chord per touch sequence, resolved only when the last finger lifts. */
internal class FingerShortcut(private val slop: Int) {
    private val initial = SparseArray<PointF>(4)
    private var startedAt = 0L
    private var lifted = false
    private var maximum = 0
    var possible = false
        private set

    fun begin(event: MotionEvent, enabled: Boolean) {
        clear()
        if (!enabled || event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return
        possible = true
        startedAt = event.eventTime
        maximum = 1
        initial.put(event.getPointerId(0), PointF(event.x, event.y))
    }

    fun observe(event: MotionEvent) {
        if (!possible) return
        val elapsed = event.eventTime - startedAt
        if (elapsed > MAX_TAP_MS || (maximum == 1 && elapsed > JOIN_MS)) {
            block()
            return
        }
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            val index = event.actionIndex
            if (lifted || elapsed > JOIN_MS || event.pointerCount > 4 ||
                event.getToolType(index) != MotionEvent.TOOL_TYPE_FINGER
            ) {
                block()
                return
            }
            initial.put(event.getPointerId(index), PointF(event.getX(index), event.getY(index)))
            maximum = maxOf(maximum, event.pointerCount)
        }
        for (index in 0 until event.pointerCount) {
            val start = initial[event.getPointerId(index)] ?: continue
            for (sample in 0 until event.historySize) {
                if (moved(start, event.getHistoricalX(index, sample), event.getHistoricalY(index, sample))) {
                    block()
                    return
                }
            }
            if (moved(start, event.getX(index), event.getY(index))) {
                block()
                return
            }
        }
        if (event.pointerCount == 2 && event.actionMasked == MotionEvent.ACTION_MOVE) {
            val first = initial[event.getPointerId(0)]
            val second = initial[event.getPointerId(1)]
            if (first != null && second != null) {
                // A pinch or twist can move each finger less than slop while changing the pair more.
                val dx = (event.getX(1) - event.getX(0)) - (second.x - first.x)
                val dy = (event.getY(1) - event.getY(0)) - (second.y - first.y)
                if (dx * dx + dy * dy >= slop * slop) block()
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) lifted = true
    }

    fun releasedCount(): Int = if (possible && maximum > 1) maximum else 0

    fun block() { possible = false }

    fun clear() {
        initial.clear()
        maximum = 0
        lifted = false
        possible = false
    }

    private fun moved(start: PointF, x: Float, y: Float): Boolean {
        val dx = x - start.x
        val dy = y - start.y
        return dx * dx + dy * dy >= slop * slop
    }

    private companion object {
        const val JOIN_MS = 130L
        const val MAX_TAP_MS = 300L
    }
}
