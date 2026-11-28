package com.hushhush.regression;

import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.model.CaseStatus;
import com.hushhush.model.FindingIds;
import com.hushhush.model.Lifecycle;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ModelHelpersTest {
    @Test
    void caseStatusReadsTrimmedCaseInsensitive() {
        assertEquals(CaseStatus.COMPLETED, CaseStatus.of(" completed "));
        assertEquals(CaseStatus.COMPLETED, CaseStatus.of("COMPLETED"));
        assertEquals(CaseStatus.IN_PROGRESS, CaseStatus.of("In progress"));
        assertEquals(CaseStatus.IN_PROGRESS, CaseStatus.of("in   progress"));
    }

    @Test
    void caseStatusUnknownIsNeverComplete() {
        assertEquals(CaseStatus.UNRECOGNISED, CaseStatus.of(null));
        assertEquals(CaseStatus.UNRECOGNISED, CaseStatus.of(""));
        assertEquals(CaseStatus.UNRECOGNISED, CaseStatus.of("Done"));
        assertEquals(CaseStatus.UNRECOGNISED, CaseStatus.of("Complete")); // not the same word as Completed
    }

    @Test
    void lifecycleIgnoresCaseAndInnerSpaces() {
        assertEquals(Lifecycle.START, Lifecycle.of("START"));
        assertEquals(Lifecycle.START, Lifecycle.of(" St art "));
        assertEquals(Lifecycle.COMPLETE, Lifecycle.of("complete"));
        assertEquals(Lifecycle.UNKNOWN, Lifecycle.of(null));
        assertEquals(Lifecycle.UNKNOWN, Lifecycle.of("Completed"));
    }

    @Test
    void findingIdsAreUniqueWithinARunAndRepeatAcrossRuns() {
        var a = new FindingIds();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 50; i++) assertTrue(ids.add(a.next("CONFORMANCE", "MISSING_STEP")));
        assertTrue(ids.add(a.next("TIMING", "MISSING_STEP")), "stage is part of the id");
        assertEquals("CONFORMANCE:MISSING_STEP:00001", new FindingIds().next("CONFORMANCE", "MISSING_STEP"));
    }
}
