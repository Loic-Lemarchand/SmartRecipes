import { useState } from "react";
import { api } from "../api.ts";
import { Badge, ConfirmButton, fmtDate, Loading, Panel, useLoad } from "../ui.tsx";

const REASONS: Record<string, string> = {
  COPYRIGHT: "droits d'auteur",
  INAPPROPRIATE: "inapproprié",
  DANGEROUS: "dangereux",
  SPAM: "spam",
  OTHER: "autre",
};

const CONFIG_HELP: Record<string, string> = {
  publish_tiers: "Limites de publication selon la confiance (nombre maximum par fenêtre d'heures).",
  verification: "Vérification : approbations nécessaires, poids, score IA minimum, signalements avant masquage.",
  reviewers: "Qui peut relire : ancienneté du compte (jours) et nombre de recettes.",
};

export function Community() {
  const reports = useLoad(api.reports, []);
  const config = useLoad(api.communityConfig, []);
  return (
    <div className="page">
      <div className="page-head"><h1>Communauté</h1></div>
      <Panel title="Signalements et publications masquées" actions={<button className="btn" onClick={reports.reload}>Actualiser</button>}>
        {!reports.data ? <Loading error={reports.error} /> : reports.data.length === 0 ? <p className="muted">Rien à traiter.</p> : (
          <div className="table-wrap">
            <table className="table">
              <thead><tr><th>Recette publiée</th><th>Auteur</th><th>Signalements</th><th>Dernière note</th><th>Date</th><th /></tr></thead>
              <tbody>
                {reports.data.map((r) => (
                  <tr key={r.variant_id}>
                    <td><strong>{r.title}</strong><div className="muted small">{r.family_title}</div></td>
                    <td>{r.author_pseudo ?? "—"}</td>
                    <td><div className="badges">
                      {r.hidden && <Badge tone="warn">masquée</Badge>}
                      {r.open_reports > 0 && <Badge tone="danger">{r.open_reports} ouvert(s)</Badge>}
                      {r.reasons.map((x) => <Badge key={x}>{REASONS[x] ?? x}</Badge>)}
                    </div></td>
                    <td className="small">{r.last_note ?? <span className="muted">—</span>}</td>
                    <td className="mono small">{fmtDate(r.last_report_at)}</td>
                    <td>
                      <ConfirmButton label={r.hidden ? "Rétablir" : "Masquer"} danger={!r.hidden}
                        confirm={r.hidden ? "Rétablir cette publication ? Ses signalements ouverts seront clos."
                          : "Masquer cette publication ? Ses signalements ouverts seront clos."}
                        onConfirm={async () => { await api.setHidden(r.variant_id, !r.hidden); reports.reload(); }} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Panel>
      <Panel title="Réglages">
        {!config.data ? <Loading error={config.error} /> : (
          <div className="stack">
            {Object.entries(config.data).map(([key, value]) => (
              <ConfigEditor key={key} name={key} value={value} onSaved={config.reload} />
            ))}
          </div>
        )}
      </Panel>
    </div>
  );
}

function ConfigEditor({ name, value, onSaved }: { name: string; value: unknown; onSaved: () => void }) {
  const original = JSON.stringify(value, null, 2);
  const [text, setText] = useState(original);
  let parsed: unknown = undefined;
  let invalid = false;
  try {
    parsed = JSON.parse(text);
  } catch {
    invalid = true;
  }
  return (
    <div className="config">
      <div className="config-head">
        <code className="mono">{name}</code>
        <span className="muted small">{CONFIG_HELP[name] ?? ""}</span>
      </div>
      <textarea className="mono" rows={Math.min(12, original.split("\n").length + 1)} value={text}
        onChange={(e) => setText(e.target.value)} spellCheck={false} />
      <div className="row">
        {invalid && <span className="error small">JSON invalide</span>}
        <ConfirmButton label="Enregistrer" disabled={invalid || text === original}
          confirm={`Enregistrer le réglage « ${name} » ? L'ancienne valeur est gardée dans le journal.`}
          onConfirm={async () => { await api.setCommunityConfig(name, parsed); onSaved(); }} />
      </div>
    </div>
  );
}
