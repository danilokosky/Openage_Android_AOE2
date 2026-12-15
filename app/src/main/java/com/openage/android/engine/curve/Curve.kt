package com.openage.android.engine.curve

/**
 * Time-indexed discrete and linear curves inspired by libopenage/curve.
 * Gamestate quantities can be queried at any simulation timestamp.
 */
data class Keyframe<T>(val time: Double, val value: T)

class DiscreteCurve<T>(initialValue: T) {
    private val frames = ArrayList<Keyframe<T>>().apply {
        add(Keyframe(0.0, initialValue))
    }

    fun set(time: Double, value: T) {
        if (frames.isNotEmpty() && frames.last().time == time) {
            frames[frames.lastIndex] = Keyframe(time, value)
            return
        }
        if (frames.isEmpty() || time > frames.last().time) {
            frames.add(Keyframe(time, value))
            return
        }
        val idx = frames.indexOfLast { it.time <= time }
        if (idx >= 0 && frames[idx].time == time) {
            frames[idx] = Keyframe(time, value)
        } else {
            frames.add(idx + 1, Keyframe(time, value))
        }
    }

    fun get(time: Double): T {
        if (frames.isEmpty()) error("DiscreteCurve has no keyframes")
        if (time <= frames.first().time) return frames.first().value
        if (time >= frames.last().time) return frames.last().value

        var lo = 0
        var hi = frames.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val t = frames[mid].time
            when {
                t == time -> return frames[mid].value
                t < time -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        return frames[hi.coerceAtLeast(0)].value
    }

    fun latest(): T = frames.last().value
}

class ContinuousFloatCurve(initialValue: Float) {
    private val frames = ArrayList<Keyframe<Float>>().apply {
        add(Keyframe(0.0, initialValue))
    }

    fun set(time: Double, value: Float) {
        if (frames.isNotEmpty() && frames.last().time == time) {
            frames[frames.lastIndex] = Keyframe(time, value)
            return
        }
        if (frames.isEmpty() || time > frames.last().time) {
            frames.add(Keyframe(time, value))
            return
        }
        val idx = frames.indexOfLast { it.time <= time }
        if (idx >= 0 && frames[idx].time == time) {
            frames[idx] = Keyframe(time, value)
        } else {
            frames.add(idx + 1, Keyframe(time, value))
        }
    }

    fun get(time: Double): Float {
        if (time <= frames.first().time) return frames.first().value
        if (time >= frames.last().time) return frames.last().value

        var lo = 0
        var hi = frames.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val t = frames[mid].time
            when {
                t == time -> return frames[mid].value
                t < time -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        val left = frames[hi.coerceAtLeast(0)]
        val right = frames[(hi + 1).coerceAtMost(frames.lastIndex)]
        val span = right.time - left.time
        if (span <= 0.0) return left.value
        val alpha = ((time - left.time) / span).toFloat().coerceIn(0f, 1f)
        return left.value + (right.value - left.value) * alpha
    }
}
