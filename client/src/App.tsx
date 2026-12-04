import { lazy, Suspense } from "react";
import { Routes, Route } from "react-router-dom";
import './App.css'

import Home from "./components/pages/Home"
import AnalyticsPing from "./components/analytics/AnalyticsPing";
import Stats from "./components/pages/Stats";
import Projects from "./components/pages/Projects";
import Status from "./components/pages/Status";

// Loaded on demand: the dashboard and its charts stay out of the other pages' bundle.
const Memorycard = lazy(() => import("./components/pages/Memorycard"));

function App() {
  return (
    <>
      <AnalyticsPing />  {/* Mounting the analytics component once, inside the Router context → useLocation works and resends API ping whenever the page is changed*/}

      <Routes>
        <Route path="/" element={<Home />} />
        <Route path="/stats" element={<Stats/>} />
        <Route path="/projects" element={<Projects/>} />
        <Route path="/status" element={<Status/>} />
        <Route path="/memorycard/*" element={<Suspense fallback={null}><Memorycard/></Suspense>} />
      </Routes>
    </>
  )
}

export default App
