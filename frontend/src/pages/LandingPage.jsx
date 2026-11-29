import React from "react";
import { Link } from "react-router-dom";
import {
  Activity,
  ArrowRight,
  FileSpreadsheet,
  GitBranch,
  ScanSearch,
  ShieldCheck,
  Timer,
  UploadCloud,
  Workflow,
} from "lucide-react";

const FEATURES = [
  {
    icon: Workflow,
    title: "Reconstructs the real process",
    text: "Builds the path every case actually took from your event log, step by step, with how many cases followed each transition.",
  },
  {
    icon: ShieldCheck,
    title: "Checks it against the SOP",
    text: "Compares each case with the permitted routes in your workbook and flags missing steps, repeated steps and incomplete cases.",
  },
  {
    icon: Timer,
    title: "Finds where work waits",
    text: "Measures the wait between steps so the slow handoffs stand out, including the wait before the first step.",
  },
  {
    icon: ScanSearch,
    title: "Explains, with evidence",
    text: "Every finding points to the sheet and row it came from, and says what the data does not show. No guesses.",
  },
];

const STEPS = [
  { icon: UploadCloud, title: "Upload", text: "Drop in your operational workbook (.xlsx) with Cases, Event_Log and SOP sheets." },
  { icon: GitBranch, title: "Analyse", text: "FlowLens rebuilds each case, checks conformance and measures every wait." },
  { icon: FileSpreadsheet, title: "Review", text: "Read the dashboard: verdicts, findings with evidence, and a map of where the process slows down." },
];

function HeroGraphic() {
  const nodes = [
    { x: 30, y: 40, t: "Intake" },
    { x: 150, y: 110, t: "Design" },
    { x: 270, y: 40, t: "Build" },
    { x: 390, y: 110, t: "QA" },
    { x: 510, y: 40, t: "Release" },
  ];
  return (
    <svg viewBox="0 0 620 190" className="w-full h-auto" role="img" aria-label="Illustration of a process map">
      {nodes.slice(0, -1).map((n, i) => {
        const m = nodes[i + 1];
        const hot = i === 2;
        return (
          <path
            key={i}
            d={`M ${n.x + 70} ${n.y + 18} C ${n.x + 110} ${n.y + 18}, ${m.x - 40} ${m.y + 18}, ${m.x} ${m.y + 18}`}
            fill="none"
            stroke={hot ? "#fb7185" : "#93c5fd"}
            strokeWidth={hot ? 5 : 3}
            strokeLinecap="round"
          />
        );
      })}
      {nodes.map((n) => (
        <g key={n.t}>
          <rect x={n.x} y={n.y} width="70" height="36" rx="10" fill="#fff" fillOpacity="0.95" />
          <text x={n.x + 35} y={n.y + 23} textAnchor="middle" fontSize="13" fontWeight="600" fill="#0f172a">
            {n.t}
          </text>
        </g>
      ))}
      <text x="415" y="168" fontSize="11" fill="#fecdd3" textAnchor="middle">
        long wait
      </text>
    </svg>
  );
}

export function LandingPage() {
  return (
    <div className="fl-landing min-h-screen bg-white text-slate-900">
      <header className="fl-lhead absolute top-0 inset-x-0 z-10">
        <div className="max-w-6xl mx-auto px-6 h-16 flex items-center justify-between">
          <div className="flex items-center gap-2.5 text-white">
            <div className="w-8 h-8 rounded-lg bg-white/15 border border-white/25 flex items-center justify-center">
              <Activity className="w-5 h-5" />
            </div>
            <span className="font-semibold text-lg tracking-tight">FlowLens</span>
          </div>
          <Link
            to="/discover"
            className="text-sm font-medium text-white/90 hover:text-white border border-white/30 hover:border-white/60 rounded-lg px-4 py-1.5 transition-colors"
          >
            Open app
          </Link>
        </div>
      </header>

      <section className="fl-hero relative overflow-hidden bg-gradient-to-br from-slate-950 via-indigo-950 to-blue-900 text-white">
        <div className="absolute -top-32 -right-32 w-[28rem] h-[28rem] rounded-full bg-blue-500/20 blur-3xl" />
        <div className="absolute -bottom-40 -left-24 w-[26rem] h-[26rem] rounded-full bg-indigo-500/20 blur-3xl" />
        <div className="relative max-w-6xl mx-auto px-6 pt-32 pb-24 grid lg:grid-cols-2 gap-12 items-center">
          <div>
            <span className="inline-block text-xs font-semibold tracking-wider uppercase text-blue-200 bg-white/10 border border-white/15 rounded-full px-3 py-1 mb-5">
              Process discovery from your own workbook
            </span>
            <h1 className="text-4xl sm:text-5xl font-bold tracking-tight leading-[1.1]">
              See how work <span className="text-blue-300">actually</span> happens.
            </h1>
            <p className="mt-5 text-lg text-blue-100/90 max-w-xl leading-relaxed">
              Upload an operational workbook. FlowLens rebuilds every case, checks it against your SOP, and shows
              where the process deviates and where it waits.
            </p>
            <div className="mt-8 flex flex-wrap items-center gap-3">
              <Link
                to="/discover"
                className="fl-cta inline-flex items-center gap-2 bg-white text-slate-900 font-semibold rounded-xl px-6 py-3 hover:bg-blue-50 transition-colors shadow-lg shadow-black/20"
              >
                Get started <ArrowRight className="w-4 h-4" />
              </Link>
              <a href="#how" className="text-sm font-medium text-blue-100 hover:text-white px-3 py-3">
                How it works
              </a>
            </div>
          </div>
          <div className="fl-hero-card rounded-2xl bg-white/5 border border-white/15 backdrop-blur-sm p-6 shadow-2xl">
            <HeroGraphic />
            <p className="text-xs text-blue-200/80 mt-2">Illustration. Your own data builds the real map.</p>
          </div>
        </div>
      </section>

      <section className="max-w-6xl mx-auto px-6 py-20">
        <h2 className="text-2xl sm:text-3xl font-bold tracking-tight text-center">What FlowLens finds</h2>
        <p className="text-slate-500 text-center mt-2 max-w-2xl mx-auto">
          Everything is calculated from the workbook you upload, and every result points back to its source rows.
        </p>
        <div className="mt-10 grid sm:grid-cols-2 lg:grid-cols-4 gap-5">
          {FEATURES.map((f) => {
            const Icon = f.icon;
            return (
              <div key={f.title} className="rounded-2xl border border-slate-200 bg-white p-6 shadow-sm hover:shadow-md transition-shadow">
                <div className="w-10 h-10 rounded-xl bg-blue-50 text-blue-700 flex items-center justify-center mb-4">
                  <Icon className="w-5 h-5" />
                </div>
                <h3 className="font-semibold text-slate-900 mb-1.5">{f.title}</h3>
                <p className="text-sm text-slate-500 leading-relaxed">{f.text}</p>
              </div>
            );
          })}
        </div>
      </section>

      <section id="how" className="fl-how bg-slate-50 border-y border-slate-200">
        <div className="max-w-6xl mx-auto px-6 py-20">
          <h2 className="text-2xl sm:text-3xl font-bold tracking-tight text-center">How it works</h2>
          <div className="mt-10 grid md:grid-cols-3 gap-6">
            {STEPS.map((s, i) => {
              const Icon = s.icon;
              return (
                <div key={s.title} className="relative rounded-2xl bg-white border border-slate-200 p-6 shadow-sm">
                  <span className="absolute -top-3 -left-3 w-8 h-8 rounded-full bg-blue-700 text-white text-sm font-bold flex items-center justify-center shadow">
                    {i + 1}
                  </span>
                  <Icon className="w-6 h-6 text-blue-700 mb-3" />
                  <h3 className="font-semibold mb-1">{s.title}</h3>
                  <p className="text-sm text-slate-500 leading-relaxed">{s.text}</p>
                </div>
              );
            })}
          </div>
          <div className="text-center mt-12">
            <Link
              to="/discover"
              className="inline-flex items-center gap-2 bg-blue-700 text-white font-semibold rounded-xl px-6 py-3 hover:bg-blue-800 transition-colors"
            >
              Get started <ArrowRight className="w-4 h-4" />
            </Link>
          </div>
        </div>
      </section>

      <footer className="py-8 text-center text-xs text-slate-400">FlowLens. Process discovery and conformance review.</footer>
    </div>
  );
}
