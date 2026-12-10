package online.libang.glyph

import kr.toxicity.hud.api.plugin.ReloadState
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lets one reload run at a time. [run] answers [ReloadState.ON_RELOAD] while another reload runs, as Glyph always has;
 * [runOrAwait] instead waits for that reload and returns its result.
 */
internal class ReloadGate {
    private val busy = AtomicBoolean()
    /** Completed with the result of the reload in progress; null while none runs. */
    @Volatile private var running: CompletableFuture<ReloadState>? = null
    @Volatile private var owner: Thread? = null

    val isRunning: Boolean get() = busy.get()

    fun run(reload: () -> ReloadState): ReloadState {
        if (!busy.compareAndSet(false, true)) return ReloadState.ON_RELOAD
        val done = CompletableFuture<ReloadState>()
        owner = Thread.currentThread()
        running = done
        var result: ReloadState = ReloadState.ON_RELOAD
        try {
            result = reload()
            return result
        } catch (e: Throwable) {
            result = ReloadState.Failure(e)
            throw e
        } finally {
            // Released even if the reload throws, so nothing waiting on it can hang.
            running = null
            owner = null
            busy.set(false)
            done.complete(result)
        }
    }

    /**
     * Runs [reload], or, if a reload is already running, waits for it and returns its result. Call it only from a thread
     * the running reload never waits for: never from the server thread. Called from inside a reload, on its own thread,
     * it cannot wait for itself and returns [ReloadState.ON_RELOAD].
     */
    fun runOrAwait(reload: () -> ReloadState): ReloadState {
        while (true) {
            if (owner === Thread.currentThread()) return ReloadState.ON_RELOAD
            running?.let { return it.join() }
            val result = run(reload)
            if (result !== ReloadState.ON_RELOAD) return result
            // Another reload took the gate but has not published its future yet.
            Thread.onSpinWait()
        }
    }
}
