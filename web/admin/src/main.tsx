import "@shared/renamed-storage.ts";
import { StrictMode, type ReactNode } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter, NavLink, Navigate, Route, Routes } from "react-router-dom";
import { supabaseMissing } from "@shared/supabase.ts";
import { Gate } from "./Gate.tsx";
import { Ai } from "./pages/Ai.tsx";
import { Audit } from "./pages/Audit.tsx";
import { Community } from "./pages/Community.tsx";
import { Dashboard } from "./pages/Dashboard.tsx";
import { Lots } from "./pages/Lots.tsx";
import { UserDetailPage } from "./pages/UserDetail.tsx";
import { Users } from "./pages/Users.tsx";
import "./styles.css";

const NAV = [
  { to: "/", label: "Tableau de bord", key: "01" },
  { to: "/utilisateurs", label: "Utilisateurs", key: "02" },
  { to: "/communaute", label: "Communauté", key: "03" },
  { to: "/lots", label: "Lots à relire", key: "04" },
  { to: "/ia", label: "IA", key: "05" },
  { to: "/journal", label: "Journal", key: "06" },
];

function Console({ email, signOut, demo }: { email: string; signOut: () => void; demo?: boolean }) {
  return (
    <div className="shell">
      <aside className="side">
        <div className="side-brand"><span className="mark">F</span><span className="mono">faitout/console</span></div>
        <nav>
          {NAV.map((n) => (
            <NavLink key={n.to} to={n.to} end={n.to === "/"}>
              <span className="mono key">{n.key}</span>{n.label}
            </NavLink>
          ))}
        </nav>
        <div className="side-foot">
          {demo && <div className="badge warn">données fictives</div>}
          <div className="mono small muted ellipsis" title={email}>{email}</div>
          <button className="btn" onClick={signOut}>Se déconnecter</button>
        </div>
      </aside>
      <main className="main">
        <Routes>
          <Route path="/" element={<Dashboard />} />
          <Route path="/utilisateurs" element={<Users />} />
          <Route path="/utilisateurs/:id" element={<UserDetailPage />} />
          <Route path="/communaute" element={<Community />} />
          <Route path="/lots" element={<Lots />} />
          <Route path="/ia" element={<Ai />} />
          <Route path="/journal" element={<Audit />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
    </div>
  );
}

function render(node: ReactNode) {
  createRoot(document.getElementById("root")!).render(
    <StrictMode>
      <BrowserRouter>{node}</BrowserRouter>
    </StrictMode>,
  );
}

if (supabaseMissing && import.meta.env.DEV) {
  // Aperçu local sans base : données fictives (demo.ts n'est jamais dans un build de production).
  const { installDemo } = await import("./demo.ts");
  installDemo();
  render(<Console email="démo" signOut={() => undefined} demo />);
} else if (supabaseMissing) {
  render(<p className="empty mono">// configuration manquante : VITE_SUPABASE_URL et VITE_SUPABASE_ANON_KEY</p>);
} else {
  render(<Gate>{(email, signOut) => <Console email={email} signOut={signOut} />}</Gate>);
}
