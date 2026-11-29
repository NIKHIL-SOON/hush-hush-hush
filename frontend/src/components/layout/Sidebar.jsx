import React from "react";
import { NavLink } from "react-router-dom";
import { Sparkles, LayoutDashboard, Activity } from "lucide-react";
import { cn } from "@/lib/utils";

const NAV_ITEMS = [
  {
    icon: Sparkles,
    label: "Discover",
    path: "/discover",
  },
  {
    icon: LayoutDashboard,
    label: "Dashboard",
    path: "/dashboard",
  },
];

export function Sidebar() {
  return (
    <aside className="fl-sidebar w-64 border-r border-slate-800 bg-slate-950 flex flex-col shrink-0 min-h-screen">
      {/* Brand header */}
      <div className="h-16 px-6 border-b border-slate-800 flex items-center gap-3">
        <div className="w-8 h-8 rounded-lg bg-gradient-to-br from-blue-500 to-indigo-600 text-white flex items-center justify-center shrink-0">
          <Activity className="w-5 h-5" />
        </div>
        <span className="font-semibold text-lg text-white tracking-tight">
          FlowLens
        </span>
      </div>

      {/* Navigation items list */}
      <nav className="p-4 space-y-1 flex-1">
        {NAV_ITEMS.map((item) => {
          const Icon = item.icon;
          return (
            <NavLink
              key={item.path}
              to={item.path}
              className={({ isActive }) =>
                cn(
                  "flex items-center justify-between px-3 py-2.5 rounded-lg text-sm font-medium transition-colors",
                  isActive
                    ? "bg-blue-600/20 text-white ring-1 ring-blue-500/40"
                    : "text-slate-400 hover:text-white hover:bg-white/5"
                )
              }
            >
              <div className="flex items-center gap-3">
                <Icon className="w-4 h-4 shrink-0" />
                <span>{item.label}</span>
              </div>
              {item.badge && (
                <span className="text-[11px] font-medium px-2 py-0.5 rounded-full bg-neutral-100 text-slate-500 border border-neutral-200">
                  {item.badge}
                </span>
              )}
            </NavLink>
          );
        })}
      </nav>
    </aside>
  );
}
