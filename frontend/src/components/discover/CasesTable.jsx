import React, { useMemo, useState } from "react";
import {
  useReactTable,
  getCoreRowModel,
  getSortedRowModel,
  getFilteredRowModel,
  flexRender,
} from "@tanstack/react-table";
import {
  ArrowUpDown,
  ArrowUp,
  ArrowDown,
  ArrowRight,
  Search,
  ChevronDown,
  ChevronRight,
} from "lucide-react";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent } from "@/components/ui/card";
import { VerdictBadge } from "./VerdictBadge";
import { formatTimestamp, renderValue } from "@/lib/formatters";

export function CasesTable({ cases = [] }) {
  const [sorting, setSorting] = useState([]);
  const [globalFilter, setGlobalFilter] = useState("");
  const [expandedRows, setExpandedRows] = useState(new Set());

  const toggleRow = (caseId) => {
    setExpandedRows((prev) => {
      const next = new Set(prev);
      if (next.has(caseId)) {
        next.delete(caseId);
      } else {
        next.add(caseId);
      }
      return next;
    });
  };

  const columns = useMemo(
    () => [
      {
        accessorKey: "caseId",
        header: "Case ID",
        cell: (info) => (
          <span className="font-semibold text-slate-900">
            {renderValue(info.getValue())}
          </span>
        ),
      },
      {
        accessorKey: "status",
        header: "Status",
        cell: (info) => renderValue(info.getValue()),
      },
      {
        accessorKey: "conformanceVerdict",
        header: "Conformance",
        cell: (info) => {
          const val = info.getValue();
          return val ? <VerdictBadge verdict={val} /> : "-";
        },
      },
      {
        accessorKey: "routeAuthorization",
        header: "Route auth",
        cell: (info) => renderValue(info.getValue()),
      },
      {
        accessorKey: "priority",
        header: "Priority",
        cell: (info) => renderValue(info.getValue()),
      },
      {
        accessorKey: "complexity",
        header: "Complexity",
        cell: (info) => renderValue(info.getValue()),
      },
      {
        accessorKey: "elapsedMinutes",
        header: "Elapsed (min)",
        cell: (info) => renderValue(info.getValue()),
      },
      {
        accessorKey: "longestWaitMinutes",
        header: "Longest wait (min)",
        cell: (info) => renderValue(info.getValue()),
      },
      {
        accessorKey: "longestWaitBeforeActivity",
        header: "Wait before",
        cell: (info) => renderValue(info.getValue()),
      },
    ],
    []
  );

  const table = useReactTable({
    data: cases,
    columns,
    state: {
      sorting,
      globalFilter,
    },
    onSortingChange: setSorting,
    onGlobalFilterChange: setGlobalFilter,
    globalFilterFn: (row, columnId, filterValue) => {
      const caseId = String(row.original.caseId ?? "").toLowerCase();
      return caseId.includes(String(filterValue).toLowerCase());
    },
    getCoreRowModel: getCoreRowModel(),
    getSortedRowModel: getSortedRowModel(),
    getFilteredRowModel: getFilteredRowModel(),
  });

  return (
    <Card className="bg-white border-neutral-200 shadow-none overflow-hidden">
      <CardContent className="p-0">
        {/* Table header bar with title and caseId text filter */}
        <div className="p-4 border-b border-neutral-200 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold text-slate-900 tracking-tight">
              Cases ({cases.length})
            </h2>
            <p className="text-xs text-slate-400">
              Click any case row to inspect path sequence and execution steps.
            </p>
          </div>

          <div className="relative w-full sm:w-64">
            <Search className="w-4 h-4 absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
            <input
              type="text"
              value={globalFilter ?? ""}
              onChange={(e) => setGlobalFilter(e.target.value)}
              placeholder="Filter by Case ID..."
              className="w-full pl-9 pr-3 py-1.5 text-xs rounded-lg border border-neutral-200 bg-neutral-50/50 focus:bg-white focus:outline-none focus:ring-1 focus:ring-blue-500 focus:border-blue-500 transition-colors"
            />
          </div>
        </div>

        {/* Table */}
        <div className="overflow-x-auto">
          <Table>
            <TableHeader className="bg-neutral-50/75 border-b border-neutral-200">
              {table.getHeaderGroups().map((headerGroup) => (
                <TableRow key={headerGroup.id} className="hover:bg-transparent">
                  <TableHead className="w-8 px-3"></TableHead>
                  {headerGroup.headers.map((header) => {
                    const isSorted = header.column.getIsSorted();
                    return (
                      <TableHead
                        key={header.id}
                        onClick={header.column.getToggleSortingHandler()}
                        className="cursor-pointer select-none text-xs font-semibold text-slate-600 hover:text-slate-900 py-3 whitespace-nowrap"
                      >
                        <div className="flex items-center gap-1.5">
                          {flexRender(
                            header.column.columnDef.header,
                            header.getContext()
                          )}
                          {isSorted === "asc" ? (
                            <ArrowUp className="w-3.5 h-3.5 text-blue-600" />
                          ) : isSorted === "desc" ? (
                            <ArrowDown className="w-3.5 h-3.5 text-blue-600" />
                          ) : (
                            <ArrowUpDown className="w-3 h-3 text-slate-300 opacity-0 group-hover:opacity-100 hover:opacity-100" />
                          )}
                        </div>
                      </TableHead>
                    );
                  })}
                </TableRow>
              ))}
            </TableHeader>
            <TableBody>
              {table.getRowModel().rows.length === 0 ? (
                <TableRow>
                  <TableCell
                    colSpan={columns.length + 1}
                    className="h-24 text-center text-xs text-slate-500"
                  >
                    No matching cases found.
                  </TableCell>
                </TableRow>
              ) : (
                table.getRowModel().rows.map((row) => {
                  const caseItem = row.original;
                  const rowId = caseItem.caseId || row.id;
                  const isExpanded = expandedRows.has(rowId);

                  return (
                    <React.Fragment key={row.id}>
                      <TableRow
                        onClick={() => toggleRow(rowId)}
                        className={`cursor-pointer transition-colors border-b border-neutral-100 text-xs ${
                          isExpanded
                            ? "bg-blue-50/40 hover:bg-blue-50/60"
                            : "hover:bg-neutral-50"
                        }`}
                      >
                        <TableCell className="w-8 px-3 text-slate-400">
                          {isExpanded ? (
                            <ChevronDown className="w-4 h-4 text-slate-600" />
                          ) : (
                            <ChevronRight className="w-4 h-4 text-slate-400" />
                          )}
                        </TableCell>
                        {row.getVisibleCells().map((cell) => (
                          <TableCell key={cell.id} className="py-3 text-slate-700 whitespace-nowrap">
                            {flexRender(
                              cell.column.columnDef.cell,
                              cell.getContext()
                            )}
                          </TableCell>
                        ))}
                      </TableRow>

                      {/* Expanded detail panel */}
                      {isExpanded && (
                        <TableRow className="bg-neutral-50/70 hover:bg-neutral-50/70 border-b border-neutral-200">
                          <TableCell
                            colSpan={columns.length + 1}
                            className="p-5"
                          >
                            <div className="space-y-4">
                              {/* Path sequence chips */}
                              <div>
                                <p className="text-[11px] font-semibold text-slate-600 uppercase tracking-wider mb-2">
                                  Process Path
                                </p>
                                {caseItem.path && caseItem.path.length > 0 ? (
                                  <div className="flex flex-wrap items-center gap-2">
                                    {caseItem.path.map((node, nodeIdx) => (
                                      <React.Fragment key={nodeIdx}>
                                        <span className="px-2.5 py-1 text-xs font-medium rounded-md bg-white border border-neutral-200 text-slate-800 shadow-none">
                                          {node}
                                        </span>
                                        {nodeIdx < caseItem.path.length - 1 && (
                                          <ArrowRight className="w-3.5 h-3.5 text-slate-400 shrink-0" />
                                        )}
                                      </React.Fragment>
                                    ))}
                                  </div>
                                ) : (
                                  <p className="text-xs text-slate-400 italic">
                                    No path recorded
                                  </p>
                                )}
                              </div>

                              {/* Steps table */}
                              <div>
                                <p className="text-[11px] font-semibold text-slate-600 uppercase tracking-wider mb-2">
                                  Steps ({caseItem.steps?.length ?? 0})
                                </p>
                                {caseItem.steps && caseItem.steps.length > 0 ? (
                                  <div className="rounded-lg border border-neutral-200 bg-white overflow-hidden">
                                    <table className="w-full text-left text-xs">
                                      <thead className="bg-neutral-50 border-b border-neutral-200 text-slate-600 font-semibold">
                                        <tr>
                                          <th className="py-2 px-3">#</th>
                                          <th className="py-2 px-3">Activity</th>
                                          <th className="py-2 px-3">Started</th>
                                          <th className="py-2 px-3">Completed</th>
                                          <th className="py-2 px-3">Paired</th>
                                        </tr>
                                      </thead>
                                      <tbody className="divide-y divide-neutral-100">
                                        {caseItem.steps.map((step, sIdx) => (
                                          <tr key={sIdx} className="hover:bg-neutral-50/50">
                                            <td className="py-2 px-3 font-mono text-slate-400">
                                              {step.stepInstance ?? sIdx + 1}
                                            </td>
                                            <td className="py-2 px-3 font-medium text-slate-800">
                                              {renderValue(step.activity)}
                                            </td>
                                            <td className="py-2 px-3 text-slate-600 font-mono text-[11px]">
                                              {formatTimestamp(step.startedAt)}
                                            </td>
                                            <td className="py-2 px-3 text-slate-600 font-mono text-[11px]">
                                              {formatTimestamp(step.completedAt)}
                                            </td>
                                            <td className="py-2 px-3">
                                              {step.paired ? (
                                                <Badge
                                                  variant="outline"
                                                  className="bg-emerald-50 text-emerald-700 border-emerald-200 text-[10px] font-semibold px-1.5 py-0"
                                                >
                                                  Yes
                                                </Badge>
                                              ) : (
                                                <Badge
                                                  variant="outline"
                                                  className="bg-slate-100 text-slate-600 border-slate-200 text-[10px] font-semibold px-1.5 py-0"
                                                >
                                                  No
                                                </Badge>
                                              )}
                                            </td>
                                          </tr>
                                        ))}
                                      </tbody>
                                    </table>
                                  </div>
                                ) : (
                                  <p className="text-xs text-slate-400 italic">
                                    No steps recorded
                                  </p>
                                )}
                              </div>
                            </div>
                          </TableCell>
                        </TableRow>
                      )}
                    </React.Fragment>
                  );
                })
              )}
            </TableBody>
          </Table>
        </div>
      </CardContent>
    </Card>
  );
}
