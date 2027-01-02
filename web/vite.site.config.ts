// Site public et espace connecté de Faitout (site-web.md §2 et §3).
import { cpSync, existsSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { defineConfig, type Plugin } from "vite";
import react from "@vitejs/plugin-react";

const here = (p: string) => fileURLToPath(new URL(p, import.meta.url));

/** Reprend les pages légales de docs/site (source unique, aussi embarquée dans l'application). */
function legalPages(): Plugin {
  return {
    name: "faitout-legal-pages",
    apply: "build",
    closeBundle() {
      const src = here("../docs/site/");
      const out = here("./dist/site/");
      if (!existsSync(src)) throw new Error("docs/site introuvable : les pages légales manquent");
      for (const part of ["en", "fr", "style.css"]) cpSync(src + part, out + part, { recursive: true });
    },
  };
}

export default defineConfig({
  root: here("./site"),
  envDir: here("."),
  publicDir: here("./site/public"),
  resolve: { alias: { "@shared": here("./shared") } },
  plugins: [react(), legalPages()],
  build: { outDir: here("./dist/site"), emptyOutDir: true },
  // Le dictionnaire des rayons est lu dans le module shared de l'application (source unique).
  server: { port: 5173, fs: { allow: [here("..")] } },
});
