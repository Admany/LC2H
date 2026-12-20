package org.admany.lc2h.compat.preview;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PreviewColumnTest {
    @Test void cityPreviewKeepsVegetationAboveItsRoof() {
        var original = List.of(new PreviewColumn.Span(-64, 71, -1),
            new PreviewColumn.Span(71, 78, -2), new PreviewColumn.Span(78, 90, -3));
        var street = new PreviewColumn(71, List.of(new PreviewColumn.Span(-64, 71, 4)));
        var result = PreviewColumn.overlayRetainingVegetation(original, street, id -> id == -2 || id == -3);
        assertEquals(List.of(new PreviewColumn.Span(-64, 71, 4),
            new PreviewColumn.Span(71, 78, -2), new PreviewColumn.Span(78, 90, -3)), result);
    }
    @Test void buildingPreviewCoversVegetationInsideItsVolume() {
        var original = List.of(new PreviewColumn.Span(70, 90, -2));
        var building = new PreviewColumn(71, List.of(new PreviewColumn.Span(-64, 82, 4)));
        var result = PreviewColumn.overlayRetainingVegetation(original, building, id -> id == -2);
        assertEquals(List.of(new PreviewColumn.Span(-64, 82, 4), new PreviewColumn.Span(82, 90, -2)), result);
    }
    @Test void bridgeDoesNotFillTheAirBeneathIt() {
        var result = PreviewColumn.overlay(List.of(new PreviewColumn.Span(-64, 71, 1)),
            new PreviewColumn(Integer.MAX_VALUE, List.of(new PreviewColumn.Span(90, 94, 2))));
        assertEquals(List.of(new PreviewColumn.Span(-64, 71, 1), new PreviewColumn.Span(90, 94, 2)), result);
    }
    @Test void cityFoundationCutsOnlyThePreviewTerrain() {
        var result = PreviewColumn.overlay(List.of(new PreviewColumn.Span(-64, 150, 1)),
            new PreviewColumn(71, List.of(new PreviewColumn.Span(71, 100, 2))));
        assertEquals(List.of(new PreviewColumn.Span(-64, 71, 1), new PreviewColumn.Span(71, 100, 2)), result);
    }
    @Test void materialOverlapIsSplitWithoutDuplicateRanges() {
        var result = PreviewColumn.overlay(List.of(new PreviewColumn.Span(0, 100, 1)),
            new PreviewColumn(Integer.MAX_VALUE, List.of(new PreviewColumn.Span(40, 60, 2))));
        assertEquals(List.of(new PreviewColumn.Span(0, 40, 1), new PreviewColumn.Span(40, 60, 2),
            new PreviewColumn.Span(60, 100, 1)), result);
    }
    @Test void negativeCoordinatesDoNotAlias() {
        assertNotEquals(PreviewColumn.key(-1, 0), PreviewColumn.key(0, -1));
        assertThrows(IllegalArgumentException.class, () -> new PreviewColumn.Span(3, 3, 0));
    }
}
