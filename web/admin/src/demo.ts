// Données fictives pour regarder la console en local sans base (compilation de développement seulement,
// sans .env.local). Jamais incluses dans un build de production : main.tsx ne charge ce fichier qu'en DEV.
import { api, type Dashboard, type UserDetail, type UserRow } from "./api.ts";

const days = (n: number, f: (i: number) => number) =>
  Array.from({ length: n }, (_, i) => {
    const d = new Date();
    d.setDate(d.getDate() - (n - 1 - i));
    return { day: d.toISOString().slice(0, 10), v: f(i) };
  });

const dashboard: Dashboard = {
  users: { accounts: 128, guests: 41, new_7d: 9, new_30d: 37, suspended: 1, active_7d: 63 },
  signups_30d: days(30, (i) => Math.round(1 + Math.abs(Math.sin(i / 3)) * 3)).map((p) => ({ day: p.day, n: p.v })),
  recipes: { total: 2318, created: 412, imported: 1870, forked: 36, new_7d: 141 },
  ai: { calls_today: 23, calls_30d: 1204, cost_30d: 4.82, images_30d: 77, open_reports: 2 },
  ai_30d: days(30, (i) => 0.05 + Math.abs(Math.cos(i / 4)) * 0.3).map((p) => ({ day: p.day, calls: 40, cost: p.v })),
  community: { variants: 54, hidden: 2, open_reports: 3, versions: { VERIFIED: 40, UNVERIFIED: 9, AI_REVIEW: 1 } },
  households: { families: 12, groups: 5, members: 39 },
};

const user = (i: number): UserRow => ({
  id: `00000000-0000-4000-8000-${String(i).padStart(12, "0")}`,
  email: i % 7 === 0 ? null : `personne${i}@exemple.fr`,
  pseudo: i % 3 === 0 ? null : `Cuisinier${i}`,
  role: i === 1 ? "admin" : "user",
  is_anonymous: i % 7 === 0,
  created_at: new Date(Date.now() - i * 86400000).toISOString(),
  last_sign_in_at: new Date(Date.now() - i * 3600000).toISOString(),
  last_active_at: new Date(Date.now() - i * 1800000).toISOString(),
  suspended_at: i === 4 ? new Date().toISOString() : null,
  banned_until: null,
  recipes: (i * 7) % 40,
  ai_calls_30d: (i * 5) % 30,
  total: 20,
});

const detail = (id: string): UserDetail => ({
  ...user(2),
  id,
  email_confirmed_at: new Date().toISOString(),
  providers: ["email"],
  sessions: 2,
  language: "fr",
  counts: { recipes: 14, imported: 11, collections: 3, shopping_items: 22, cooked: 8, devices: 1,
    community_variants: 1, reports_against: 0, families: 1, groups: 0 },
  ai: { today: 3, images_today: 0, calls_30d: 41, cost_30d: 0.21, cost_total: 0.88 },
  audit: [{ action: "user.reset_ai_quota", at: new Date().toISOString(), details: {} }],
});

export function installDemo(): void {
  const ok = () => Promise.resolve();
  Object.assign(api, {
    whoami: () => Promise.resolve(true),
    dashboard: () => Promise.resolve(dashboard),
    users: () => Promise.resolve(Array.from({ length: 20 }, (_, i) => user(i + 1))),
    user: (id: string) => Promise.resolve(detail(id)),
    setSuspended: ok, resetAiQuota: ok, signOutUser: () => Promise.resolve(1), setHidden: ok,
    setCommunityConfig: ok, aiReportDone: ok, account: ok,
    communityCandidates: () => Promise.resolve([{ id: "f1", title: "Crêpes", similarity: 0.72, variant_count: 3 }]),
    communityImport: (b: { content: unknown }) =>
      Promise.resolve({ variant_id: "v-demo", version_id: "w-demo", status: "VERIFIED", content: b.content }),
    reports: () => Promise.resolve([{ variant_id: "v1", family_title: "Tarte aux pommes", title: "Tarte fine aux pommes",
      author_pseudo: "Mamie", hidden: false, open_reports: 2, reasons: ["COPYRIGHT"], last_note: "Copiée d'un blog",
      last_report_at: new Date().toISOString() }]),
    communityConfig: () => Promise.resolve({ verification: { min_approvals: 3, weight_ratio: 2, ai_min_score: 0.6, report_hide_count: 3 },
      reviewers: { min_account_days: 7, min_own_recipes: 3 } }),
    aiUsage: () => Promise.resolve([
      { day: dashboard.ai_30d[0].day, provider: "gemini", fn: "parse-recipe", calls: 900, images: 0, cost_usd: 2.1 },
      { day: dashboard.ai_30d[0].day, provider: "gemini", fn: "recipe-ai", calls: 250, images: 77, cost_usd: 2.5 },
      { day: dashboard.ai_30d[0].day, provider: "deepseek", fn: "parse-recipe", calls: 54, images: 0, cost_usd: 0.22 },
    ]),
    aiReports: () => Promise.resolve([{ id: "r1", user_id: user(3).id, kind: "RECIPE", reason: "WRONG",
      excerpt: "Cuire 3 heures à 250 °C", note: "La cuisson est fausse", status: "OPEN", created_at: new Date().toISOString() }]),
    audit: () => Promise.resolve([{ id: 1, created_at: new Date().toISOString(), admin_email: "admin@exemple.fr",
      action: "user.suspend", target_user: user(4).id, target_email: user(4).email, details: { note: "spam" } }]),
  });
}
