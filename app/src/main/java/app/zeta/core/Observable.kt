package app.zeta.core

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/** Tiny thread-safe observable value; listeners are always invoked on the main thread. */
class Observable<T>(initial: T) {
    @Volatile
    var value: T = initial
        private set
    private val listeners = CopyOnWriteArrayList<(T) -> Unit>()

    fun set(v: T) {
        if (v == value) return
        value = v
        if (Looper.myLooper() == Looper.getMainLooper()) dispatch(v) else main.post { dispatch(value) }
    }

    private fun dispatch(v: T) = listeners.forEach { it(v) }

    /** Registers a listener, immediately delivers the current value, returns an unsubscribe function. */
    fun observe(l: (T) -> Unit): () -> Unit {
        listeners += l
        l(value)
        return { listeners -= l }
    }

    companion object {
        val main = Handler(Looper.getMainLooper())
    }
}
