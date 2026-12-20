package org.admany.lc2h.worldgen.terrain;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

public final class HighwayLevelIndex {
    public record Interval(int min, int max, int level) { }
    private record Event(long coordinate, int level, int delta) { }
    private final long[] starts;
    private final int[] levels;

    public HighwayLevelIndex(List<Interval> intervals) {
        Event[] events = new Event[intervals.size() * 2];
        int count = 0;
        for (Interval interval : intervals) {
            if (interval.min > interval.max || interval.level < 0) {
                throw new IllegalArgumentException("Invalid highway interval");
            }
            events[count++] = new Event(interval.min, interval.level, 1);
            events[count++] = new Event((long) interval.max + 1, interval.level, -1);
        }
        Arrays.sort(events, Comparator.comparingLong(Event::coordinate));
        long[] builtStarts = new long[events.length];
        int[] builtLevels = new int[events.length];
        TreeMap<Integer, Integer> active = new TreeMap<>();
        int size = 0;
        int previous = -1;
        for (int i = 0; i < events.length;) {
            long coordinate = events[i].coordinate;
            do {
                Event event = events[i++];
                int remaining = active.getOrDefault(event.level, 0) + event.delta;
                if (remaining == 0) active.remove(event.level);
                else active.put(event.level, remaining);
            } while (i < events.length && events[i].coordinate == coordinate);
            int level = active.isEmpty() ? -1 : active.firstKey();
            if (level != previous) {
                builtStarts[size] = coordinate;
                builtLevels[size++] = level;
                previous = level;
            }
        }
        starts = Arrays.copyOf(builtStarts, size);
        levels = Arrays.copyOf(builtLevels, size);
    }

    public int levelAt(int coordinate) {
        int index = Arrays.binarySearch(starts, (long) coordinate);
        if (index < 0) index = -index - 2;
        return index < 0 ? -1 : levels[index];
    }
}
