package online.libang.glyph.bootstrap.bukkit.minimap.session

import online.libang.glyph.minimap.PackWait
import online.libang.glyph.pack.PackUUID
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status
import java.util.UUID

/** Play-phase pack state belongs to one player session, including time spent disabled or suspended. */
internal class PackTracker {
    private val pending = HashSet<UUID>()
    private val failed = HashSet<UUID>()
    private var confirmed = false
    private var previouslyReady = false
    private var overflow = false
    var sawStatus = false
        private set

    val pendingCount get() = pending.size
    val failedCount get() = failed.size
    val ready get() = confirmed && pending.isEmpty() && failed.isEmpty() && !overflow

    /** The caller still checks player settings and world eligibility before scheduling a spawn. */
    fun transition(state: LifeState): LifeState? = when {
        state == LifeState.OFF -> null
        overflow -> LifeState.SUSPENDED
        ready && (state == LifeState.WAIT_PACK || state == LifeState.SUSPENDED) -> LifeState.WAIT_SPAWN
        pending.isNotEmpty() && (state == LifeState.ACTIVE || state == LifeState.WAIT_SPAWN) -> LifeState.WAIT_PACK
        pending.isEmpty() && failed.isNotEmpty() -> LifeState.SUSPENDED
        else -> null
    }

    fun assumeLoaded() {
        if (!sawStatus) {
            confirmed = true
            previouslyReady = true
        }
    }

    /** Returns false for ignored events. Only an observed retry can clear a failure for that UUID. */
    fun record(mode: PackWait, hosted: Boolean, id: UUID, status: Status): Boolean {
        val glyph = id == PackUUID.requestIdentity
        if (mode == PackWait.NONE || (mode == PackWait.GLYPH && !glyph) || overflow) return false
        if (status == Status.SUCCESSFULLY_LOADED && id !in pending) {
            // A known Glyph offer can predate listener registration. Unknown or stale successes cannot
            // identify a new request, particularly when another pack in the same batch failed.
            if (!glyph || id in failed) return false
        }
        sawStatus = true
        // Status IDs come from the client. Never evict a failed ID to make room for another one.
        if (id !in pending && id !in failed && pending.size + failed.count { it !in pending } >= MAX_TRACKED) {
            overflow = true
            return true
        }
        when (status) {
            Status.ACCEPTED, Status.DOWNLOADED -> pending.add(id)
            Status.SUCCESSFULLY_LOADED -> {
                pending.remove(id)
                failed.remove(id)
                if (glyph || !hosted) confirmed = true
            }
            else -> {
                pending.remove(id)
                // A discarded replacement can leave an already applied pack in place. It cannot
                // establish initial readiness or clear an earlier failure, even during a retry.
                if (status != Status.DISCARDED || !previouslyReady) failed.add(id)
            }
        }
        if (ready) previouslyReady = true
        return true
    }

    companion object {
        private const val MAX_TRACKED = 128
    }
}
