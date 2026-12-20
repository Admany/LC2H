package org.admany.lc2h.compat.preview;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class PreviewGeometry {
    private final Map<Long, PreviewColumn> columns = new HashMap<>();
    private final int limit;
    public PreviewGeometry(int limit) { this.limit = limit; }

    public void add(int x, int z, int bottom, int top, int material, int foundation) {
        if (top <= bottom) return;
        long key = PreviewColumn.key(x, z);
        PreviewColumn old = columns.get(key);
        if (old == null && columns.size() >= limit) return;
        List<PreviewColumn.Span> spans = new ArrayList<>(old == null ? List.of() : old.spans());
        if (!spans.isEmpty()) {
            var last = spans.get(spans.size() - 1);
            if (last.material() == material && last.top() == bottom) {
                spans.set(spans.size() - 1, new PreviewColumn.Span(last.bottom(), top, material));
                columns.put(key, new PreviewColumn(Math.min(foundation, old.foundation()), spans));
                return;
            }
        }
        spans.add(new PreviewColumn.Span(bottom, top, material));
        columns.put(key, new PreviewColumn(Math.min(foundation, old == null ? Integer.MAX_VALUE : old.foundation()), spans));
    }

    public void box(int minX, int minZ, int maxX, int maxZ, int bottom, int top, int material, int foundation) {
        for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++)
            add(x, z, bottom, top, material, foundation);
    }

    public void merge(Map<Long, PreviewColumn> model) {
        model.forEach((key, column) -> {
            int x = (int) (key >> 32), z = (int) (long) key;
            for (PreviewColumn.Span span : column.spans()) add(x, z, span.bottom(), span.top(), span.material(), column.foundation());
        });
    }

    public Map<Long, PreviewColumn> freeze() { return Map.copyOf(columns); }
}
