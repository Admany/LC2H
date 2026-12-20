package org.admany.lc2h.worldgen.lostcities;

import mcjty.lostcities.worldgen.street.HierarchicalStreetPlanner;

public record StreetLayoutEntry(long key, HierarchicalStreetPlanner.BlockLayout layout) {
}