package com.hushhush.model;

import java.util.List;

/** Everything read from one workbook, untouched by reconstruction. Lists are in sheet order. */
public record RawWorkbook(String sourceName,
                          List<ReadmeRow> readme,
                          List<Employee> employees,
                          List<CaseRow> cases,
                          List<EventRow> events,
                          List<SopRow> sop,
                          List<PolicyRow> policies) {}
