import { Link } from "react-router-dom";
import { api } from "../api.ts";
import { DayBars, fmtInt, fmtUsd, Loading, Panel, Stat, useLoad } from "../ui.tsx";

export function Dashboard() {
  const { data: d, error, reload } = useLoad(api.dashboard, []);
  if (!d) return <Loading error={error} />;
  const versions = d.community.versions;
  return (
    <div className="page">
      <div className="page-head">
        <h1>Tableau de bord</h1>
        <button className="btn" onClick={reload}>Actualiser</button>
      </div>
      <div className="stats">
        <Stat label="Comptes" value={fmtInt(d.users.accounts)} hint={`+${d.users.new_7d} sur 7 j · +${d.users.new_30d} sur 30 j`} />
        <Stat label="Actifs 7 j" value={fmtInt(d.users.active_7d)} hint="session utilisée" />
        <Stat label="Invités" value={fmtInt(d.users.guests)} hint="sans compte" />
        <Stat label="Recettes" value={fmtInt(d.recipes.total)}
          hint={`${fmtInt(d.recipes.imported)} importées · ${fmtInt(d.recipes.created)} créées · +${d.recipes.new_7d} sur 7 j`} />
        <Stat label="Coût IA 30 j" value={fmtUsd(d.ai.cost_30d)} hint={`${fmtInt(d.ai.calls_30d)} appels · ${fmtInt(d.ai.calls_today)} aujourd'hui`} />
        <Stat label="Familles / groupes" value={`${fmtInt(d.households.families)} / ${fmtInt(d.households.groups)}`}
          hint={`${fmtInt(d.households.members)} membres`} />
      </div>

      <div className="grid-2">
        <Panel title="Inscriptions par jour (30 j)">
          <DayBars label="Inscriptions" points={d.signups_30d.map((p) => ({ day: p.day, value: p.n }))} format={fmtInt} />
        </Panel>
        <Panel title="Coût IA par jour (30 j)">
          <DayBars label="Coût IA" points={d.ai_30d.map((p) => ({ day: p.day, value: Number(p.cost) }))} format={fmtUsd} />
        </Panel>
      </div>

      <div className="stats">
        <Stat label="Signalements Communauté" value={fmtInt(d.community.open_reports)}
          tone={d.community.open_reports > 0 ? "warn" : undefined}
          hint={<Link to="/communaute">ouvrir</Link>} />
        <Stat label="Signalements IA" value={fmtInt(d.ai.open_reports)} tone={d.ai.open_reports > 0 ? "warn" : undefined}
          hint={<Link to="/ia">ouvrir</Link>} />
        <Stat label="Recettes publiées" value={fmtInt(d.community.variants)} hint={`${fmtInt(d.community.hidden)} masquées`} />
        <Stat label="Versions à relire" value={fmtInt((versions.UNVERIFIED ?? 0) + (versions.AI_REVIEW ?? 0))}
          hint={`${fmtInt(versions.VERIFIED ?? 0)} vérifiées`} />
        <Stat label="Suspendus" value={fmtInt(d.users.suspended)} hint={<Link to="/utilisateurs?filtre=suspended">voir</Link>} />
        <Stat label="Images IA 30 j" value={fmtInt(d.ai.images_30d)} />
      </div>
    </div>
  );
}
