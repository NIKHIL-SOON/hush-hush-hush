package com.hushhush.regression.support;

import com.hushhush.model.CaseRow;
import com.hushhush.model.EventRow;
import com.hushhush.model.RawWorkbook;
import com.hushhush.model.SopRow;
import com.hushhush.model.SourceRef;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Builds in-memory RawWorkbook fixtures directly (no XLSX, no POI). Not a test class. */
public final class Rows {
    private Rows() {}

    private static int nextRow = 2;

    public static LocalDateTime t(String hhmm) {
        return LocalDateTime.parse("2026-08-03T" + hhmm + ":00");
    }

    public static EventRow ev(String id, String caseId, String act, String lifecycle, String hhmm, Integer step, int row) {
        LocalDateTime ts = hhmm == null ? null : t(hhmm);
        return new EventRow(id, caseId, act, lifecycle, ts, hhmm, "A1", "D", "S", step, new SourceRef("Event_Log", row));
    }

    public static CaseRow cs(String caseId, String status, String route, String openedHhmm, int row) {
        return new CaseRow(caseId, "Routine", "Low", openedHhmm == null ? null : t(openedHhmm), openedHhmm,
                status, route, "Email", "Pune", new SourceRef("Cases", row));
    }

    public static RawWorkbook wb(String name, List<CaseRow> cases, List<EventRow> events) {
        return new RawWorkbook(name, List.of(), List.of(), cases, events, List.of(), List.of());
    }

    public static List<EventRow> list(EventRow... e) {
        return new ArrayList<>(List.of(e));
    }

    public static SopRow sop(String route, int seq, String activity, String control, int row) {
        return new SopRow(route, seq, activity, control, new SourceRef("SOP", row));
    }

    public static RawWorkbook wb(String name, List<CaseRow> cases, List<EventRow> events, List<SopRow> sop) {
        return new RawWorkbook(name, List.of(), List.of(), cases, events, sop, List.of());
    }
}
