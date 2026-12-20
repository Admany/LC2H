package org.admany.lc2h.compat.seedgen;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.LongStream;

public final class VoxyTileRevisions {
    private final Map<Long, Tile> tiles = new LinkedHashMap<>(128, 0.75f, true);
    private long revision;

    public record Ticket(long key, long revision, int finest) { }
    private static final class Tile {
        long changed;
        long written = -1;
        int finest = 4;
    }

    public static long key(int tileX, int tileZ) {
        return (long) tileX << 32 | tileZ & 0xffffffffL;
    }

    public Ticket begin(int tileX, int tileZ) { return begin(tileX, tileZ, 4); }

    public synchronized Ticket begin(int tileX, int tileZ, int finest) {
        long key = key(tileX, tileZ);
        Tile tile = tiles.computeIfAbsent(key, ignored -> new Tile());
        while (tiles.size() > 4096) tiles.remove(tiles.keySet().iterator().next());
        return new Ticket(key, tile.changed, finest);
    }

    public synchronized void complete(Ticket ticket) {
        Tile tile = tiles.get(ticket.key);
        if (tile != null) {
            tile.written = Math.max(tile.written, ticket.revision);
            tile.finest = Math.min(tile.finest, ticket.finest);
        }
    }

    public synchronized void changed(int chunkX, int chunkZ) {
        Tile tile = tiles.get(key(Math.floorDiv(chunkX, 8), Math.floorDiv(chunkZ, 8)));
        if (tile != null) tile.changed = ++revision;
    }

    public synchronized int finestLevel(int tileX, int tileZ, int requested) {
        Tile tile = tiles.get(key(tileX, tileZ));
        return tile == null ? requested : Math.min(tile.finest, requested);
    }

    public synchronized boolean needsRefresh(int tileX, int tileZ) {
        Tile tile = tiles.get(key(tileX, tileZ));
        return tile != null && tile.changed > tile.written;
    }

    public synchronized long[] appendRefreshes(long[] requested) {
        long[] changed = tiles.entrySet().stream()
            .filter(entry -> entry.getValue().changed > entry.getValue().written)
            .limit(128).mapToLong(Map.Entry::getKey).toArray();
        return changed.length == 0 ? requested : LongStream.concat(LongStream.of(changed), LongStream.of(requested)).distinct().toArray();
    }
}
