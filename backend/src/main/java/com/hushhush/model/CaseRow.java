package com.hushhush.model;

import java.time.LocalDateTime;

/** A Cases row exactly as read. openedAt is null when rawOpenedAt is empty or unparseable. */
public record CaseRow(String caseId, String priority, String complexity,
                      LocalDateTime openedAt, String rawOpenedAt,
                      String status, String routeAuthorization, String channel, String site,
                      SourceRef ref) {}
