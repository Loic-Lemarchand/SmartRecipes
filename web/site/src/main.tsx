import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter, Route, Routes } from "react-router-dom";
import { I18nProvider } from "./i18n.tsx";
import { Layout } from "./Layout.tsx";
import { Home } from "./pages/Home.tsx";
import { Join } from "./pages/Join.tsx";
import { Reset } from "./pages/Reset.tsx";
import { Confirmed } from "./pages/Confirmed.tsx";
import { AppSoon, NotFound } from "./pages/Simple.tsx";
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
            <Route path="/app/*" element={<AppSoon />} />
            <Route path="*" element={<NotFound />} />
          </Routes>
        </Layout>
      </BrowserRouter>
    </I18nProvider>
  </StrictMode>,
);
