import { useState } from "react";
import { Link } from "react-router-dom";
import { api, type AuditRow } from "../api.ts";
import { fmtDate, Loading, Panel, useLoad } from "../ui.tsx";
import { actionLabel } from "./UserDetail.tsx";

const PAGE = 100;

export function Audit() {
  const first = useLoad(() => api.audit(PAGE, null), []);
  const [more, setMore] = useState<AuditRow[]>([]);
  const rows = [...(first.data ?? []), ...more];
  const last = rows[rows.length - 1];
  return (
    <div className="page">
      <div className="page-head"><h1>Journal</h1></div>
      <Panel title="Toutes les actions d'administration (non modifiable)">
        {!first.data ? <Loading error={first.error} /> : rows.length === 0 ? <p className="muted">Aucune action.</p> : (
          <table className="table">
            <thead><tr><th>Date</th><th>Action</th><th>Compte visé</th><th>Détails</th><th>Par</th></tr></thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.id}>
                  <td className="mono small">{fmtDate(r.created_at)}</td>
                  <td>{actionLabel(r.action)}</td>
                  <td className="mono small">
                    {r.target_user ? <Link to={`/utilisateurs/${r.target_user}`}>{r.target_email ?? r.target_user.slice(0, 8)}</Link> : "—"}
                  </td>
                  <td className="mono small muted">{Object.keys(r.details ?? {}).length ? JSON.stringify(r.details) : ""}</td>
                  <td className="mono small">{r.admin_email ?? "—"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
        {first.data && first.data.length === PAGE && last && (
          <button className="btn" onClick={async () => setMore([...more, ...await api.audit(PAGE, last.id)])}>Plus ancien</button>
        )}
      </Panel>
    </div>
  );
}
