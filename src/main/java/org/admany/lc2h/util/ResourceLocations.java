package org.admany.lc2h.util;

import net.minecraft.resources.ResourceLocation;

public final class ResourceLocations {
    private ResourceLocations() {
    }

    public static ResourceLocation of(String namespace, String path) {
        return parse(namespace + ":" + path);
    }

    public static ResourceLocation parse(String id) {
        ResourceLocation location = tryParse(id);
        if (location == null) {
            throw new IllegalArgumentException("Invalid resource location: " + id);
        }
        return location;
    }

    public static ResourceLocation tryParse(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        try {
            return new ResourceLocation(id.trim());
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
