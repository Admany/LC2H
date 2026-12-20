package org.admany.lc2h.compat.preview;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PreviewGeometryTest {
    @Test void detailedTallColumnsKeepEveryMaterialRun() {
        PreviewGeometry geometry = new PreviewGeometry(4);
        for (int y = 0; y < 144; y++) geometry.add(-12, 45, y, y + 1, y % 3, 0);
        var column = geometry.freeze().get(PreviewColumn.key(-12, 45));
        assertEquals(144, column.spans().size());
        assertEquals(144, column.spans().get(143).top());
    }
    @Test void adjacentSameMaterialRunsAreCoalesced() {
        PreviewGeometry geometry = new PreviewGeometry(4);
        for (int y = 0; y < 144; y++) geometry.add(0, 0, y, y + 1, 7, 0);
        assertEquals(java.util.List.of(new PreviewColumn.Span(0, 144, 7)),
            geometry.freeze().get(PreviewColumn.key(0, 0)).spans());
    }
}
