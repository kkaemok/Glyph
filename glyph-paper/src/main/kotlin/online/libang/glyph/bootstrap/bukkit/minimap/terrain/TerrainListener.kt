package online.libang.glyph.bootstrap.bukkit.minimap.terrain

import org.bukkit.block.Block
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockBurnEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.block.BlockFadeEvent
import org.bukkit.event.block.BlockFormEvent
import org.bukkit.event.block.BlockFromToEvent
import org.bukkit.event.block.BlockGrowEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.BlockSpreadEvent
import org.bukkit.event.block.LeavesDecayEvent
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.StructureGrowEvent
import org.bukkit.event.world.WorldUnloadEvent

/**
 * Turns block changes into debounced chunk invalidations. Only chunks already cached (or wanted)
 * are marked; the cache recomputes them after [TerrainCache.tick]'s debounce. Changes made without
 * events (/fill, plugins using the API directly, WorldEdit-style tools) are caught by staggered periodic
 * revalidation (terrain.revalidate-seconds) or /minimap reload.
 */
class TerrainListener(private val cache: TerrainCache, private val tick: () -> Long) : Listener {
    private fun mark(b: Block) = cache.markDirty(b.world.uid, b.x shr 4, b.z shr 4, tick())
    private fun markAll(blocks: List<Block>) { for (b in blocks) mark(b) }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun place(e: BlockPlaceEvent) = mark(e.block)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun breakB(e: BlockBreakEvent) = mark(e.block)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun burn(e: BlockBurnEvent) = mark(e.block)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun fromTo(e: BlockFromToEvent) = mark(e.toBlock)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun grow(e: BlockGrowEvent) = mark(e.block)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun fade(e: BlockFadeEvent) = mark(e.block)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun form(e: BlockFormEvent) = mark(e.block)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun spread(e: BlockSpreadEvent) = mark(e.block)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun decay(e: LeavesDecayEvent) = mark(e.block)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun entityBlock(e: EntityChangeBlockEvent) = mark(e.block)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun explodeB(e: BlockExplodeEvent) = markAll(e.blockList())
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun explodeE(e: EntityExplodeEvent) = markAll(e.blockList())
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun pistonOut(e: BlockPistonExtendEvent) { mark(e.block); markAll(e.blocks.map { it.getRelative(e.direction) }) }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun pistonIn(e: BlockPistonRetractEvent) { mark(e.block); markAll(e.blocks) }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) fun structure(e: StructureGrowEvent) { for (s in e.blocks) cache.markDirty(s.world.uid, s.x shr 4, s.z shr 4, tick()) }
    @EventHandler(priority = EventPriority.MONITOR) fun chunkLoad(e: ChunkLoadEvent) = cache.onChunkLoad(e.world.uid, e.chunk.x, e.chunk.z)
    @EventHandler(priority = EventPriority.MONITOR) fun worldUnload(e: WorldUnloadEvent) = cache.forgetWorld(e.world.uid)
}
