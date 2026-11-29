import React, { useMemo } from "react";
import ReactFlow, { Background, Controls, MarkerType } from "reactflow";
import "reactflow/dist/style.css";
import { buildTransitions } from "@/lib/dashboardData";

const RED_OVER_MINUTES = 120;
const PER_ROW = 5;

// Left-to-right on the first row, right-to-left on the next, so consecutive steps stay adjacent.
function snake(i) {
  const row = Math.floor(i / PER_ROW);
  const col = i % PER_ROW;
  return { x: (row % 2 ? PER_ROW - 1 - col : col) * 320, y: row * 200 };
}

export default function ProcessMap({ result }) {
  const { nodes, edges, loops } = useMemo(() => {
    const { edges: tr, activities } = buildTransitions(result);
    const maxCount = Math.max(1, ...tr.map((e) => e.count));
    const nodes = activities.map((a, i) => ({
      id: a,
      position: snake(i),
      data: { label: a },
      style: {
        border: "1px solid #cbd5e1",
        borderRadius: 10,
        background: "#fff",
        padding: "8px 12px",
        fontSize: 13,
        fontWeight: 600,
        minWidth: 120,
        textAlign: "center",
      },
    }));
    const flowEdges = tr
      .filter((e) => e.from !== e.to)
      .map((e) => {
        const red = e.avg > RED_OVER_MINUTES;
        const color = red ? "#e11d48" : "#64748b";
        return {
          id: `${e.from}->${e.to}`,
          source: e.from,
          target: e.to,
          label: `${e.count} cases · avg ${e.avg}m`,
          labelStyle: { fontSize: 12, fill: red ? "#be123c" : "#334155", fontWeight: 600 },
          labelBgStyle: { fill: "#fff", fillOpacity: 0.9 },
          style: { stroke: color, strokeWidth: 1.5 + (4.5 * e.count) / maxCount },
          markerEnd: { type: MarkerType.ArrowClosed, color, width: 5, height: 5 },
        };
      });
    return { nodes, edges: flowEdges, loops: tr.filter((e) => e.from === e.to) };
  }, [result]);

  if (nodes.length === 0) {
    return <p className="text-sm text-slate-500">No step-to-step transitions in this run.</p>;
  }

  return (
    <div className="space-y-3">
      <div className="h-[520px] border border-neutral-200 rounded-xl bg-white">
        <ReactFlow nodes={nodes} edges={edges} fitView fitViewOptions={{ padding: 0.12 }} nodesConnectable={false} proOptions={{ hideAttribution: true }}>
          <Background />
          <Controls showInteractive={false} />
        </ReactFlow>
      </div>
      <p className="text-xs text-slate-500">
        Arrows show steps that follow each other. Thicker means more cases. Red means the average wait is over {RED_OVER_MINUTES} minutes. Waits before the first step are not drawn.
      </p>
      {loops.length > 0 && (
        <ul className="text-xs text-slate-600 space-y-0.5">
          {loops.map((l) => (
            <li key={l.from}>
              Repeated step: {l.from} followed by {l.from} in {l.count} cases, avg wait {l.avg}m.
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
