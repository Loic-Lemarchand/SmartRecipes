import "@shared/renamed-storage.ts";
import { lazy, StrictMode, Suspense } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter, Route, Routes } from "react-router-dom";
import { I18nProvider } from "./i18n.tsx";
import { Layout } from "./Layout.tsx";
import { Home } from "./pages/Home.tsx";
import { Join } from "./pages/Join.tsx";
import { Reset } from "./pages/Reset.tsx";
import { Confirmed } from "./pages/Confirmed.tsx";
import { NotFound } from "./pages/Simple.tsx";
// Espace connecté chargé à part : l'accueil et les pages de lien restent légers.
const AppShell = lazy(() => import("./app/AppShell.tsx").then((m) => ({ default: m.AppShell })));
import "./styles.css";

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <I18nProvider>
      <BrowserRouter>
        <Layout>
          <Routes>
            <Route path="/" element={<Home />} />
            <Route path="/join/:code" element={<Join />} />
            <Route path="/app/reset" element={<Reset />} />
            <Route path="/app/confirmed" element={<Confirmed />} />
            <Route path="/app/*" element={<Suspense fallback={null}><AppShell /></Suspense>} />
            <Route path="*" element={<NotFound />} />
          </Routes>
        </Layout>
      </BrowserRouter>
    </I18nProvider>
  </StrictMode>,
);
