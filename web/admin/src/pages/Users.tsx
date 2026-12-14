import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { api, type UserFilter } from "../api.ts";
import { Badge, fmtDate, fmtInt, Loading, useLoad } from "../ui.tsx";

const PAGE = 50;
const FILTERS: { id: UserFilter; label: string }[] = [
  { id: "all", label: "Tous" },
  { id: "accounts", label: "Comptes" },
  { id: "guests", label: "Invités" },
  { id: "suspended", label: "Suspendus ou bloqués" },
  { id: "admins", label: "Administrateurs" },
];

export function Users() {
  const [params, setParams] = useSearchParams();
  const filter = (params.get("filtre") as UserFilter | null) ?? "accounts";
  const search = params.get("q") ?? "";
  const page = Number(params.get("page") ?? "0");
  const [draft, setDraft] = useState(search);
  const navigate = useNavigate();
  const { data, error } = useLoad(() => api.users(search, filter, PAGE, page * PAGE), [search, filter, page]);
  const total = data?.[0]?.total ?? 0;
  const set = (next: Record<string, string>) => setParams({ filtre: filter, q: search, page: "0", ...next });

  return (
    <div className="page">
      <div className="page-head">
        <h1>Utilisateurs</h1>
        <span className="muted mono">{fmtInt(total)} résultat(s)</span>
      </div>
      <div className="toolbar">
        <form onSubmit={(e) => { e.preventDefault(); set({ q: draft.trim() }); }}>
          <input className="search" placeholder="e-mail, pseudo ou identifiant" value={draft}
            onChange={(e) => setDraft(e.target.value)} />
        </form>
        <div className="seg">
          {FILTERS.map((f) => (
            <button key={f.id} className={f.id === filter ? "on" : ""} onClick={() => set({ filtre: f.id })}>{f.label}</button>
          ))}
        </div>
      </div>
      {!data ? <Loading error={error} /> : (
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>E-mail</th><th>Pseudo</th><th>État</th><th className="num">Recettes</th>
                <th className="num">IA 30 j</th><th>Inscrit</th><th>Dernière activité</th>
              </tr>
            </thead>
            <tbody>
              {data.map((u) => (
                <tr key={u.id} className="clickable" onClick={() => navigate(`/utilisateurs/${u.id}`)}>
                  <td className="mono">
                    <Link to={`/utilisateurs/${u.id}`} onClick={(e) => e.stopPropagation()}>
                      {u.email ?? (u.is_anonymous ? "invité" : "—")}
                    </Link>
                  </td>
                  <td>{u.pseudo ?? <span className="muted">—</span>}</td>
                  <td><div className="badges">
                    {u.role === "admin" && <Badge tone="info">admin</Badge>}
                    {u.is_anonymous && <Badge>invité</Badge>}
                    {u.suspended_at && <Badge tone="warn">suspendu</Badge>}
                    {u.banned_until && new Date(u.banned_until) > new Date() && <Badge tone="danger">bloqué</Badge>}
                  </div></td>
                  <td className="num mono">{fmtInt(u.recipes)}</td>
                  <td className="num mono">{fmtInt(u.ai_calls_30d)}</td>
                  <td className="mono small">{fmtDate(u.created_at)}</td>
                  <td className="mono small">{fmtDate(u.last_active_at ?? u.last_sign_in_at)}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {data.length === 0 && <p className="muted pad">Aucun utilisateur.</p>}
        </div>
      )}
      <div className="pager">
        <button className="btn" disabled={page === 0} onClick={() => set({ page: String(page - 1) })}>← Précédents</button>
        <span className="muted mono">page {page + 1} / {Math.max(1, Math.ceil(total / PAGE))}</span>
        <button className="btn" disabled={(page + 1) * PAGE >= total} onClick={() => set({ page: String(page + 1) })}>Suivants →</button>
      </div>
    </div>
  );
}
