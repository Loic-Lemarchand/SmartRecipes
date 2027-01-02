# web/ — sites de Faitout

- `site/` : site public et espace connecté → Cloudflare Pages `smartrecipes` (`npm run build:site`, sortie `dist/site`).
- `admin/` : console d'administration → projet Cloudflare Pages séparé, derrière Cloudflare Access (`npm run build:admin`, sortie `dist/admin`).
- `shared/` : client Supabase, polices, logo, règles communes (tests : `deno test shared/`).

Local : `deno task dev:site` / `deno task dev:admin` (voir `docs/site-web.md`).
