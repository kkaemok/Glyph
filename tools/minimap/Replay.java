import java.lang.management.ManagementFactory;
import java.util.*;
import online.libang.glyph.bootstrap.bukkit.minimap.Stats;
import online.libang.glyph.bootstrap.bukkit.minimap.session.*;
import online.libang.glyph.bootstrap.bukkit.minimap.terrain.*;

public class Replay implements PatchFactory, PacketSink {
  long bytes, packets;

  public Object patch(int id, int x, int y, int w, int h, byte[] data) {
    return data;
  }

  public Object bundle(List<? extends Object> parts) {
    return parts;
  }

  public void send(Object packet, int n) {
    bytes += n;
    packets++;
  }

  static long gc() {
    return ManagementFactory.getGarbageCollectorMXBeans().stream()
        .mapToLong(b -> b.getCollectionCount())
        .sum();
  }

  public static void main(String[] args) {
    System.out.println(
        "trial,views,init_us,mean_us,p95_us,p99_us,bytesPerTick,bundles,allocPerTick,gcs");
    for (int t = 0; t <= 3; t++)
      for (int n : new int[] {1, 10, 50, 100, 200}) new Replay().run(t, n);
  }

  void run(int trial, int n) {
    var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    var stats = new Stats();
    var cache = new TerrainCache(stats, 1, 16, d -> 0, 12);
    var world = new UUID(0, 1);
    for (int i = -15; i <= 15; i++)
      for (int j = -15; j <= 15; j++) {
        var tile = new Tile(new byte[256], new short[256]);
        Arrays.fill(tile.packed, (byte) (5 + 4 * Math.floorMod(i * 7 + j * 13, 40)));
        Arrays.fill(tile.height, (short) 64);
        tile.buildLevels(12);
        cache.tiles(world).put(TerrainCacheKt.chunkKey(i, j), tile);
      }
    var v = new MapView[n];
    long init = System.nanoTime();
    for (int i = 0; i < n; i++) v[i] = new MapView(i, cache, stats, Runnable::run, this, this);
    init = System.nanoTime() - init;
    long[] times = new long[400];
    long alloc = 0, g = 0;
    for (int t = 0; t < 500; t++) {
      if (t == 100) {
        bytes = packets = 0;
        g = gc();
        alloc = bean.getCurrentThreadAllocatedBytes();
      }
      long start = System.nanoTime();
      for (int i = 0; i < n; i++) {
        if (t % 20 == 0) v[i].onTile(world, 0, 0);
        v[i].update(
            t,
            world,
            (t % 125 - 62) * .28 + (t / 125 % 2 == 0 ? -85 : 85),
            i % 51 - 25 + t * .12,
            .9,
            0,
            a -> 1.);
      }
      if (t >= 100) times[t - 100] = System.nanoTime() - start;
    }
    alloc = bean.getCurrentThreadAllocatedBytes() - alloc;
    Arrays.sort(times);
    System.out.printf(
        Locale.ROOT,
        "%d,%d,%.2f,%.2f,%.2f,%.2f,%d,%d,%d,%d%n",
        trial,
        n,
        init / 1e3,
        Arrays.stream(times).average().getAsDouble() / 1e3,
        times[379] / 1e3,
        times[395] / 1e3,
        bytes / 400,
        packets,
        alloc / 400,
        gc() - g);
    for (var a : v) a.close();
    cache.shutdown();
  }
}
