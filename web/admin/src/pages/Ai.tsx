import { useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { api } from "../api.ts";
import { Badge, ConfirmButton, fmtDate, fmtInt, fmtUsd, Loading, Panel, useLoad } from "../ui.tsx";

const KINDS: Record<string, string> = {
  ILLUSTRATION: "illustration", RECIPE: "recette", ANSWER: "réponse", FRIDGE: "frigo", OTHER: "autre",
};
const REASONS: Record<string, string> = { OFFENSIVE: "choquant", DANGEROUS: "dangereux", WRONG: "faux", OTHER: "autre" };

export function Ai() {
  const [days, setDays] = useState(30);
  const usage = useLoad(() => api.aiUsage(days), [days]);
  const [status, setStatus] = useState<"OPEN" | "DONE">("OPEN");
  const reports = useLoad(() => api.aiReports(status), [status]);

  const byProvider = useMemo(() => {
    const m = new Map<string, { provider: string; fn: string; calls: number; images: number; cost: number }>();
    for (const r of usage.data ?? []) {
      const k = `${r.provider}/${r.fn}`;
      const cur = m.get(k) ?? { provider: r.provider, fn: r.fn, calls: 0, images: 0, cost: 0 };
      cur.calls += Number(r.calls);
      cur.images += Number(r.images);
      cur.cost += Number(r.cost_usd);
      m.set(k, cur);
    }
    return [...m.values()].sort((a, b) => b.cost - a.cost);
  }, [usage.data]);
  const total = byProvider.reduce((s, r) => s + r.cost, 0);

  return (
    <div className="page">
      <div className="page-head"><h1>IA</h1></div>
      <Panel title="Usage par fournisseur et fonction" actions={
        <div className="seg">
          {[7, 30, 90].map((d) => <button key={d} className={d === days ? "on" : ""} onClick={() => setDays(d)}>{d} j</button>)}
        </div>
      }>
        {!usage.data ? <Loading error={usage.error} /> : (
          <table className="table">
            <thead><tr><th>Fournisseur</th><th>Fonction</th><th className="num">Appels</th><th className="num">Images</th><th className="num">Coût</th></tr></thead>
            <tbody>
              {byProvider.map((r) => (
                <tr key={`${r.provider}/${r.fn}`}>
                  <td className="mono">{r.provider}</td><td className="mono">{r.fn}</td>
                  <td className="num mono">{fmtInt(r.calls)}</td><td className="num mono">{fmtInt(r.images)}</td>
                  <td className="num mono">{fmtUsd(r.cost)}</td>
                </tr>
              ))}
            </tbody>
            <tfoot><tr><td colSpan={4}>Total</td><td className="num mono">{fmtUsd(total)}</td></tr></tfoot>
          </table>
        )}
      </Panel>
      <Panel title="Signalements de réponses IA" actions={
        <div className="seg">
          <button className={status === "OPEN" ? "on" : ""} onClick={() => setStatus("OPEN")}>Ouverts</button>
          <button className={status === "DONE" ? "on" : ""} onClick={() => setStatus("DONE")}>Traités</button>
        </div>
      }>
        <p className="muted small">L'extrait est celui que l'utilisateur a choisi d'envoyer avec son signalement.</p>
        {!reports.data ? <Loading error={reports.error} /> : reports.data.length === 0 ? <p className="muted">Aucun.</p> : (
          <table className="table">
            <thead><tr><th>Date</th><th>Type</th><th>Extrait et note</th><th>Compte</th><th /></tr></thead>
            <tbody>
              {reports.data.map((r) => (
                <tr key={r.id}>
                  <td className="mono small">{fmtDate(r.created_at)}</td>
                  <td><div className="badges"><Badge>{KINDS[r.kind] ?? r.kind}</Badge><Badge tone="warn">{REASONS[r.reason] ?? r.reason}</Badge></div></td>
                  <td className="small">
                    {r.excerpt && <blockquote className="excerpt">{r.excerpt}</blockquote>}
                    {r.note && <div>{r.note}</div>}
                  </td>
                  <td>{r.user_id ? <Link to={`/utilisateurs/${r.user_id}`} className="mono small">fiche</Link> : "—"}</td>
                  <td>{r.status === "OPEN" && (
                    <ConfirmButton label="Traité" confirm="Marquer ce signalement comme traité ?"
                      onConfirm={async () => { await api.aiReportDone(r.id); reports.reload(); }} />
                  )}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Panel>
    </div>
  );
}
