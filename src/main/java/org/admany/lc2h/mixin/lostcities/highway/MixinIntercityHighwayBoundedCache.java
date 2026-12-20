package org.admany.lc2h.mixin.lostcities.highway;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.LinkedHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

@Pseudo
@Mixin(targets = "mcjty.lostcities.worldgen.highway.IntercityHighwayPlanner$BoundedCache", remap = false)
public abstract class MixinIntercityHighwayBoundedCache<K, V> {
    @Shadow @Final
    private LinkedHashMap<K, V> values;

    @Shadow
    private long hits;

    @Shadow
    private long misses;

    @Shadow
    private void trim() {
    }

    @Unique
    private final ConcurrentHashMap<K, Object> lc2h$inFlightKeys = new ConcurrentHashMap<>();

    @Overwrite
    public V computeIfAbsent(K key, Function<K, V> factory) {
        synchronized (this) {
            V cached = values.get(key);
            if (cached != null) {
                hits++;
                return cached;
            }
        }

        Object keyLock = lc2h$inFlightKeys.computeIfAbsent(key, ignored -> new Object());
        try {
            synchronized (keyLock) {
                synchronized (this) {
                    V cached = values.get(key);
                    if (cached != null) {
                        hits++;
                        return cached;
                    }
                    misses++;
                }

                V computed = factory.apply(key);
                synchronized (this) {
                    values.put(key, computed);
                    trim();
                }
                return computed;
            }
        } finally {
            lc2h$inFlightKeys.remove(key, keyLock);
        }
    }
}
