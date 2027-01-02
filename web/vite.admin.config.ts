// Administration de Faitout (site-web.md §5) : site séparé, jamais lié depuis le site public.
import { fileURLToPath } from "node:url";
import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

const here = (p: string) => fileURLToPath(new URL(p, import.meta.url));

export default defineConfig({
  root: here("./admin"),
  envDir: here("."),
  publicDir: here("./admin/public"),
  resolve: { alias: { "@shared": here("./shared") } },
  plugins: [react()],
  build: { outDir: here("./dist/admin"), emptyOutDir: true, sourcemap: false },
  server: { port: 5174 },
});
