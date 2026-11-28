package com.hushhush.model;

import java.time.LocalDateTime;

/**
 * An Event_Log row exactly as read: no pairing, sorting, de-duplication or repair.
 * timestamp is local wall-clock time (the workbook states IST) with no zone attached.
 * timestamp / stepInstance are null when the cell is empty or unparseable (an issue is recorded).
 */
public record EventRow(String eventId, String caseId, String activity, String lifecycle,
                       LocalDateTime timestamp, String rawTimestamp,
                       String actorId, String department, String system,
                       Integer stepInstance, SourceRef ref) {}
