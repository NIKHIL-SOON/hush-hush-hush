import React from "react";
import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  Legend,
  Pie,
  PieChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { Card, CardContent } from "@/components/ui/card";
import { VERDICT_ORDER } from "@/lib/dashboardData";

const VERDICT_COLORS = {
  CONFORMS: "#10b981",
  DEVIATION: "#e11d48",
  INVESTIGATE: "#f59e0b",
  INCOMPLETE: "#94a3b8",
};

function ChartCard({ title, children }) {
  return (
    <Card className="bg-white border-slate-200 rounded-2xl shadow-sm">
      <CardContent className="p-5">
        <p className="text-sm font-semibold text-slate-900 mb-3 flex items-center gap-2"><span className="w-1.5 h-4 rounded-full bg-blue-600" />{title}</p>
        <div className="h-64">{children}</div>
      </CardContent>
    </Card>
  );
}

export function FindingsByTypeChart({ groups }) {
  const data = groups.map(([kind, list]) => ({ kind: kind.replace(/_/g, " "), count: list.length }));
  return (
    <ChartCard title="Findings by type">
      {data.length === 0 ? (
        <p className="text-sm text-slate-500">No findings.</p>
      ) : (
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={data} margin={{ top: 8, right: 8, left: -16, bottom: 0 }}>
            <CartesianGrid strokeDasharray="3 3" vertical={false} />
            <XAxis dataKey="kind" tick={{ fontSize: 11 }} />
            <YAxis allowDecimals={false} tick={{ fontSize: 11 }} />
            <Tooltip />
            <Bar dataKey="count" fill="#1d4ed8" radius={[6, 6, 0, 0]} maxBarSize={72} />
          </BarChart>
        </ResponsiveContainer>
      )}
    </ChartCard>
  );
}

export function VerdictDonut({ counts }) {
  const data = VERDICT_ORDER.map((v) => ({ name: v, value: counts[v] || 0 })).filter((d) => d.value > 0);
  return (
    <ChartCard title="Cases by verdict">
      {data.length === 0 ? (
        <p className="text-sm text-slate-500">No verdicts.</p>
      ) : (
        <ResponsiveContainer width="100%" height="100%">
          <PieChart>
            <Pie data={data} dataKey="value" nameKey="name" innerRadius={55} outerRadius={85} paddingAngle={2}>
              {data.map((d) => (
                <Cell key={d.name} fill={VERDICT_COLORS[d.name]} />
              ))}
            </Pie>
            <Tooltip />
            <Legend wrapperStyle={{ fontSize: 12 }} />
          </PieChart>
        </ResponsiveContainer>
      )}
    </ChartCard>
  );
}
