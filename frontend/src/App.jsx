import React from "react";
import { BrowserRouter, Routes, Route, Navigate } from "react-router-dom";
import { AppLayout } from "@/components/layout/AppLayout";
import { DiscoverPage } from "@/pages/DiscoverPage";
import { DashboardPage } from "@/pages/DashboardPage";
import { AnalysisProvider } from "@/context/AnalysisContext";

export default function App() {
  return (
    <AnalysisProvider>
    <BrowserRouter>
      <Routes>
        <Route element={<AppLayout />}>
          <Route path="/" element={<Navigate to="/discover" replace />} />
          <Route path="/discover" element={<DiscoverPage />} />
          <Route path="/dashboard" element={<DashboardPage />} />
          <Route path="*" element={<Navigate to="/discover" replace />} />
        </Route>
      </Routes>
    </BrowserRouter>
    </AnalysisProvider>
  );
}
