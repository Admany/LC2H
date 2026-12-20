package org.admany.lc2h.compat.preview;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public record PreviewColumn(int foundation, List<Span> spans) {
    public PreviewColumn { spans = List.copyOf(spans); }
    public record Span(int bottom, int top, int material) {
        public Span { if (top <= bottom) throw new IllegalArgumentException("Empty preview span"); }
    }

    public static List<Span> overlay(List<Span> terrain, PreviewColumn preview) {
        List<Span> result = new ArrayList<>();
        for (Span original : terrain) {
            int top = Math.min(original.top, preview.foundation);
            if (top > original.bottom) result.add(new Span(original.bottom, top, original.material));
        }
        for (Span inserted : preview.spans) {
            List<Span> next = new ArrayList<>();
            for (Span old : result) {
                if (old.top <= inserted.bottom || old.bottom >= inserted.top) next.add(old);
                else {
                    if (old.bottom < inserted.bottom) next.add(new Span(old.bottom, inserted.bottom, old.material));
                    if (old.top > inserted.top) next.add(new Span(inserted.top, old.top, old.material));
                }
            }
            next.add(inserted);
            result = next;
        }
        result.sort(Comparator.comparingInt(Span::bottom));
        return List.copyOf(result);
    }

    public static List<Span> overlayRetainingVegetation(List<Span> terrain, PreviewColumn preview,
                                                        java.util.function.IntPredicate vegetation) {
        List<Span> result = overlay(terrain, preview);
        int roof = preview.spans.stream().mapToInt(Span::top).max().orElse(preview.foundation);
        List<Span> retained = new ArrayList<>();
        for (Span original : terrain) {
            if (vegetation.test(original.material) && original.top > roof) {
                retained.add(new Span(Math.max(original.bottom, roof), original.top, original.material));
            }
        }
        return retained.isEmpty() ? result : overlay(result, new PreviewColumn(Integer.MAX_VALUE, retained));
    }

    public static long key(int x, int z) { return (long) x << 32 | Integer.toUnsignedLong(z); }
}
