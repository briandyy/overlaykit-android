package dev.overlaykit.core

/**
 * Pure-Kotlin foundation types. Nothing in `dev.overlaykit.core` imports Android,
 * so this layer is unit-tested on the plain JVM.
 */
fun interface Disposable {
    fun dispose()

    companion object {
        val NONE = Disposable { }
    }
}

class CompositeDisposable : Disposable {
    private val items = ArrayList<Disposable>()
    var isDisposed = false
        private set

    fun add(d: Disposable) {
        if (isDisposed) d.dispose() else items.add(d)
    }

    operator fun plusAssign(d: Disposable) = add(d)

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        val copy = ArrayList(items)
        items.clear()
        for (i in copy.indices.reversed()) runCatching { copy[i].dispose() }
    }
}

/** Ordered listener list that is safe to mutate while being iterated. */
class Listeners<L : Any> {
    private val list = ArrayList<L>()

    val isEmpty: Boolean get() = list.isEmpty()

    fun add(listener: L): Disposable {
        list.add(listener)
        var removed = false
        return Disposable {
            if (!removed) {
                removed = true
                list.remove(listener)
            }
        }
    }

    fun clear() = list.clear()

    fun forEach(action: (L) -> Unit) {
        if (list.isEmpty()) return
        for (l in ArrayList(list)) {
            if (list.contains(l)) action(l)
        }
    }
}

/**
 * Abstracts the main-thread looper so core logic (timeouts, coalescing) is testable.
 * The Android implementation posts to the main Handler.
 */
interface Scheduler {
    fun post(task: () -> Unit)
    fun postDelayed(delayMs: Long, task: () -> Unit): Disposable
    fun nowMs(): Long
}

/** Bounded ring buffer for diagnostics, limited by line count and total characters. */
class DiagnosticsLog(private val maxLines: Int = 5000, private val maxChars: Int = 512_000) {
    enum class Level { DEBUG, INFO, WARN, ERROR }

    data class Line(val timeMs: Long, val level: Level, val source: String, val text: String)

    private val lines = ArrayDeque<Line>()
    private var chars = 0
    var dropped = 0L
        private set
    private val listeners = Listeners<() -> Unit>()

    val size: Int get() = lines.size

    fun add(line: Line) {
        val text = if (line.text.length > 4000) line.copy(text = line.text.take(4000) + "…") else line
        lines.addLast(text)
        chars += text.text.length
        while (lines.size > maxLines || chars > maxChars) {
            val removed = lines.removeFirst()
            chars -= removed.text.length
            dropped++
        }
        listeners.forEach { it() }
    }

    fun snapshot(): List<Line> = lines.toList()

    fun clear() {
        lines.clear()
        chars = 0
        listeners.forEach { it() }
    }

    fun observe(l: () -> Unit): Disposable = listeners.add(l)
}
