package org.admany.lc2h.compat.seedgen;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoxyTileRevisionsTest {
    @Test void latePlanQueuesOnlyItsPreviouslyWrittenTile() {
        var revisions = new VoxyTileRevisions();
        revisions.complete(revisions.begin(-2, 1));
        revisions.complete(revisions.begin(0, 0));
        revisions.changed(-14, 12);
        assertTrue(revisions.needsRefresh(-2, 1));
        assertFalse(revisions.needsRefresh(0, 0));
        assertArrayEquals(new long[]{VoxyTileRevisions.key(-2, 1)}, revisions.appendRefreshes(new long[0]));
        revisions.complete(revisions.begin(-2, 1));
        assertFalse(revisions.needsRefresh(-2, 1));
    }

    @Test void changeDuringBuildSurvivesCompletion() {
        var revisions = new VoxyTileRevisions();
        var writing = revisions.begin(-1, -1);
        revisions.changed(-1, -8);
        revisions.complete(writing);
        assertTrue(revisions.needsRefresh(-1, -1));
        revisions.complete(revisions.begin(-1, -1));
        assertFalse(revisions.needsRefresh(-1, -1));
    }

    @Test void olderCompletionCannotRollBackNewerRefresh() {
        var revisions = new VoxyTileRevisions();
        var old = revisions.begin(1, 1);
        revisions.changed(8, 8);
        revisions.complete(revisions.begin(1, 1));
        revisions.complete(old);
        assertFalse(revisions.needsRefresh(1, 1));
    }

    @Test void refreshKeepsPreviouslyWrittenFineDetail() {
        var revisions = new VoxyTileRevisions();
        revisions.complete(revisions.begin(-1, 2, 0));
        revisions.changed(-1, 16);
        assertEquals(0, revisions.finestLevel(-1, 2, 4));
        assertEquals(3, revisions.finestLevel(3, 4, 3));
    }

    @Test void refreshBatchPreservesRequestedTilesAndRemovesDuplicates() {
        var revisions = new VoxyTileRevisions();
        revisions.begin(1, 2);
        long key = VoxyTileRevisions.key(1, 2);
        assertArrayEquals(new long[]{key, 7}, revisions.appendRefreshes(new long[]{key, 7}));
        revisions.complete(revisions.begin(1, 2));
        assertArrayEquals(new long[]{7}, revisions.appendRefreshes(new long[]{7}));
    }
}
