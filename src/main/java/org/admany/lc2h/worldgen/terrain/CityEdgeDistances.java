package org.admany.lc2h.worldgen.terrain;

import java.util.Arrays;

public final class CityEdgeDistances {
    private CityEdgeDistances() { }

    public static float[] calculate(boolean[] locked, int side, int maxDistanceBlocks) {
        if (side <= 0 || locked.length != (long) side * side || maxDistanceBlocks < 0) {
            throw new IllegalArgumentException("Invalid city edge grid");
        }
        int[] horizontal = new int[locked.length];
        int missing = side;
        int cityCells = 0;
        for (int z = 0; z < side; z++) {
            int row = z * side;
            int nearest = missing;
            for (int x = 0; x < side; x++) {
                if (locked[row + x]) cityCells++;
                nearest = locked[row + x] ? 0 : Math.min(missing, nearest + 1);
                horizontal[row + x] = nearest;
            }
            nearest = missing;
            for (int x = side - 1; x >= 0; x--) {
                nearest = locked[row + x] ? 0 : Math.min(missing, nearest + 1);
                horizontal[row + x] = Math.min(horizontal[row + x], nearest);
            }
        }
        float[] distance = new float[locked.length];
        if (cityCells == locked.length) return distance;
        Arrays.fill(distance, Float.POSITIVE_INFINITY);
        if (cityCells == 0) return distance;
        if (maxDistanceBlocks <= 128) {
            fillNarrow(locked, horizontal, distance, side, missing, maxDistanceBlocks);
            return distance;
        }
        fillEnvelope(horizontal, distance, side, missing, maxDistanceBlocks);
        return distance;
    }

    private static void fillNarrow(boolean[] locked, int[] horizontal, float[] distance,
                                   int side, int missing, int maxDistanceBlocks) {
            int radius = Math.max(1, (maxDistanceBlocks + 15) / 16);
            for (int z = 0; z < side; z++) {
                for (int x = 0; x < side; x++) {
                    int cell = z * side + x;
                    if (locked[cell]) {
                        distance[cell] = 0;
                        continue;
                    }
                    long best = Long.MAX_VALUE;
                    for (int nz = Math.max(0, z - radius); nz <= Math.min(side - 1, z + radius); nz++) {
                        int dx = horizontal[nz * side + x];
                        if (dx == missing || dx > radius) continue;
                        int dz = nz - z;
                        best = Math.min(best, (long) dx * dx + (long) dz * dz);
                    }
                    if (best != Long.MAX_VALUE) {
                        float candidate = (float) (16.0D * Math.sqrt(best));
                        if (candidate <= maxDistanceBlocks + 1.0E-4F) distance[cell] = candidate;
                    }
                }
            }
    }

    private static void fillEnvelope(int[] horizontal, float[] distance,
                                      int side, int missing, int maxDistanceBlocks) {
        int[] sites = new int[side];
        double[] boundaries = new double[side];
        for (int x = 0; x < side; x++) {
            int last = -1;
            for (int z = 0; z < side; z++) {
                int dx = horizontal[z * side + x];
                if (dx == missing) continue;
                double boundary = Double.NEGATIVE_INFINITY;
                while (last >= 0) {
                    int previous = sites[last];
                    int previousDx = horizontal[previous * side + x];
                    long cost = (long) dx * dx + (long) z * z;
                    long previousCost = (long) previousDx * previousDx + (long) previous * previous;
                    boundary = (double) (cost - previousCost) / (2L * (z - previous));
                    if (boundary > boundaries[last]) break;
                    last--;
                }
                sites[++last] = z;
                boundaries[last] = last == 0 ? Double.NEGATIVE_INFINITY : boundary;
            }
            if (last < 0) continue;
            int site = 0;
            for (int z = 0; z < side; z++) {
                while (site < last && boundaries[site + 1] < z) site++;
                int nearestZ = sites[site];
                int dx = horizontal[nearestZ * side + x];
                int dz = nearestZ - z;
                float candidate = (float) (16.0D * Math.sqrt((long) dx * dx + (long) dz * dz));
                if (candidate <= maxDistanceBlocks + 1.0E-4F) distance[z * side + x] = candidate;
            }
        }
    }
}
