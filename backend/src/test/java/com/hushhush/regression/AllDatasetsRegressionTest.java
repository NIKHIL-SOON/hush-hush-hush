package com.hushhush.regression;

import static org.junit.jupiter.api.Assertions.*;

import com.hushhush.engine.BuildResult;
import com.hushhush.engine.CaseBuilder;
import com.hushhush.intake.XlsxIntake;
import com.hushhush.model.IntakeResult;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Real supplied workbooks (src/test/resources/ps03, not committed to the branch: see build notes).
 * Expected counts come from a read-only Python check of the files, not from engine output.
 * Only pairing is asserted: Timing and Conformance golden counts are added once those APIs are final.
 */
class AllDatasetsRegressionTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource({"client-delivery,2006,1003", "p2p,2022,1011", "it,1978,989", "onboarding,1990,995"})
    void everyEventIsPlacedOnceAndEveryKeyIsPaired(String name, int events, int pairs) throws Exception {
        IntakeResult in = XlsxIntake.read(Path.of("src/test/resources/ps03", name + ".xlsx"));
        assertEquals(events, in.workbook().events().size());
        BuildResult r = CaseBuilder.build(in.workbook());
        PairingEdgeCaseTest.assertEventConservation(in.workbook(), r);
        PairingEdgeCaseTest.assertCaseRowConservation(in.workbook(), r);
        assertEquals(List.of(), r.issues(), "supplied data has no pairing anomalies");
        long paired = r.cases().stream().flatMap(c -> c.steps().stream())
                .filter(s -> s.start() != null && s.complete() != null && s.extraEvents().isEmpty()).count();
        assertEquals(pairs, paired);
        assertEquals(125, r.cases().size());
    }
}
