import React from "react";
import { Card, CardContent } from "@/components/ui/card";

export function SummaryCards({ summary, findingsCount }) {
  const cards = [
    {
      label: "Total cases",
      value: summary?.totalCases ?? "-",
      textColor: "text-slate-900",
    },
    {
      label: "Completed",
      value: summary?.completedCases ?? "-",
      textColor: "text-emerald-600",
    },
    {
      label: "Open",
      value: summary?.openCases ?? "-",
      textColor: "text-amber-600",
    },
    {
      label: "Findings",
      value: findingsCount ?? "-",
      textColor: "text-blue-600",
    },
  ];

  return (
    <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
      {cards.map((card, idx) => (
        <Card key={idx} className="bg-white border-neutral-200 shadow-none">
          <CardContent className="p-5">
            <p className="text-xs font-medium text-slate-500 mb-1">
              {card.label}
            </p>
            <p className={`text-2xl font-bold tracking-tight ${card.textColor}`}>
              {card.value}
            </p>
          </CardContent>
        </Card>
      ))}
    </div>
  );
}
