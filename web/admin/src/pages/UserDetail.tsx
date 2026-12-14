import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { api, errorText } from "../api.ts";
import { Badge, ConfirmButton, fmtDate, fmtInt, fmtUsd, Loading, Panel, Stat, useLoad } from "../ui.tsx";

const COUNT_LABELS: Record<string, string> = {
  recipes: "Recettes",
  imported: "dont importées",
  collections: "Collections",
  shopping_items: "Articles de courses",
  cooked: "Recettes cuisinées",
  devices: "Montres liées",
  community_variants: "Publications Communauté",
  reports_against: "Signalements reçus (ouverts)",
  families: "Familles",
  groups: "Groupes",
};

const ACTION_LABELS: Record<string, string> = {
  "user.suspend": "Suspendu de la Communauté",
  "user.unsuspend": "Suspension levée",
  "user.block": "Connexion bloquée",
  "user.unblock": "Connexion débloquée",
  "user.reset_password": "E-mail de réinitialisation envoyé",
  "user.delete": "Compte supprimé",
  "user.sign_out": "Déconnecté de tous les appareils",
  "user.reset_ai_quota": "Quota IA du jour remis à zéro",
  "community.hide": "Publication masquée",
  "community.unhide": "Publication rétablie",
  "ai.report_done": "Signalement IA traité",
};
export const actionLabel = (a: string) => ACTION_LABELS[a] ?? a;

export function UserDetailPage() {
  const { id = "" } = useParams();
  const navigate = useNavigate();
  const { data: u, error, reload } = useLoad(() => api.user(id), [id]);
  const [deleteEmail, setDeleteEmail] = useState("");
  const [note, setNote] = useState("");
  if (!u) return <Loading error={error} />;

  const isAdmin = u.role === "admin";
  const blocked = !!u.banned_until && new Date(u.banned_until) > new Date();
  const done = async (p: Promise<unknown>) => {
    await p;
    reload();
  };

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <Link to="/utilisateurs" className="muted small">← Utilisateurs</Link>
          <h1 className="mono">{u.email ?? (u.is_anonymous ? "invité" : u.id)}</h1>
          <div className="badges">
            {isAdmin && <Badge tone="info">admin</Badge>}
            {u.is_anonymous && <Badge>invité</Badge>}
            {u.suspended_at && <Badge tone="warn">suspendu le {fmtDate(u.suspended_at)}</Badge>}
            {blocked && <Badge tone="danger">connexion bloquée</Badge>}
            {!u.is_anonymous && !u.email_confirmed_at && <Badge>e-mail non confirmé</Badge>}
          </div>
        </div>
      </div>

      <div className="stats">
        <Stat label="Pseudo" value={u.pseudo ?? "—"} />
        <Stat label="Inscription" value={fmtDate(u.created_at)} hint={`connexion : ${(u.providers ?? []).join(", ") || "—"}`} />
        <Stat label="Dernière activité" value={fmtDate(u.last_active_at ?? u.last_sign_in_at)} hint={`${u.sessions} session(s)`} />
        <Stat label="IA aujourd'hui" value={fmtInt(u.ai.today)} hint={`${fmtInt(u.ai.images_today)} image(s)`} />
        <Stat label="IA 30 j" value={fmtInt(u.ai.calls_30d)} hint={`${fmtUsd(u.ai.cost_30d)} · total ${fmtUsd(u.ai.cost_total)}`} />
        <Stat label="Langue" value={u.language ?? "—"} />
      </div>

      <div className="grid-2">
        <Panel title="Activité (chiffres seulement)">
          <p className="muted small">Le contenu des recettes privées n'est jamais affiché ici.</p>
          <table className="table compact">
            <tbody>
              {Object.entries(COUNT_LABELS).map(([k, label]) => (
                <tr key={k}><td>{label}</td><td className="num mono">{fmtInt(u.counts[k])}</td></tr>
              ))}
            </tbody>
          </table>
        </Panel>

        <Panel title="Actions">
          {isAdmin ? <p className="muted">Aucune action possible sur un administrateur.</p> : (
            <div className="actions">
              <div className="action">
                <div>
                  <strong>Communauté</strong>
                  <p className="muted small">Suspendre masque ses publications et l'empêche de publier, noter ou signaler.</p>
                  {!u.suspended_at && (
                    <input className="search" placeholder="motif (facultatif, gardé dans le journal)" value={note}
                      onChange={(e) => setNote(e.target.value)} maxLength={500} />
                  )}
                </div>
                <ConfirmButton
                  label={u.suspended_at ? "Lever la suspension" : "Suspendre"}
                  confirm={u.suspended_at ? "Lever la suspension ? Les publications masquées ne reviennent pas d'office."
                    : "Suspendre ce compte de la Communauté et masquer ses publications ?"}
                  danger={!u.suspended_at}
                  onConfirm={() => done(api.setSuspended(u.id, !u.suspended_at, note || null))} />
              </div>
              <div className="action">
                <div>
                  <strong>Connexion</strong>
                  <p className="muted small">Bloquer empêche toute connexion (téléphone, montre, web) ; ses données restent.</p>
                </div>
                <div className="row">
                  <ConfirmButton label={blocked ? "Débloquer" : "Bloquer"} danger={!blocked}
                    confirm={blocked ? "Débloquer la connexion ?" : "Bloquer la connexion de ce compte et le déconnecter ?"}
                    onConfirm={() => done((async () => {
                      await api.account({ action: blocked ? "unblock" : "block", user_id: u.id });
                      if (!blocked) await api.signOutUser(u.id);
                    })())} />
                  <ConfirmButton label="Déconnecter partout" confirm="Fermer toutes ses sessions ?"
                    onConfirm={() => done(api.signOutUser(u.id))} />
                </div>
              </div>
              <div className="action">
                <div>
                  <strong>Aide</strong>
                  <p className="muted small">E-mail de réinitialisation envoyé à l'adresse du compte.</p>
                </div>
                <div className="row">
                  <ConfirmButton label="Mot de passe oublié" disabled={!u.email}
                    confirm="Envoyer un e-mail de réinitialisation du mot de passe ?"
                    onConfirm={() => done(api.account({ action: "reset_password", user_id: u.id }))} />
                  <ConfirmButton label="Remettre le quota IA à zéro" confirm="Remettre à zéro le quota IA du jour ?"
                    onConfirm={() => done(api.resetAiQuota(u.id))} />
                </div>
              </div>
              <div className="action danger-zone">
                <div>
                  <strong>Supprimer le compte</strong>
                  <p className="muted small">Définitif : recettes, photos, listes, tout. Tape l'adresse du compte pour confirmer.</p>
                  <input className="search mono" placeholder={u.email ?? "pas d'adresse"} value={deleteEmail}
                    onChange={(e) => setDeleteEmail(e.target.value)} disabled={!u.email} />
                </div>
                <ConfirmButton label="Supprimer" danger
                  disabled={!u.email || deleteEmail.trim().toLowerCase() !== (u.email ?? "").toLowerCase()}
                  confirm="Supprimer définitivement ce compte et toutes ses données ? Impossible à annuler."
                  onConfirm={async () => {
                    try {
                      await api.account({ action: "delete", user_id: u.id, confirm_email: deleteEmail });
                      navigate("/utilisateurs");
                    } catch (e) {
                      throw new Error(errorText(e));
                    }
                  }} />
              </div>
            </div>
          )}
        </Panel>
      </div>

      <Panel title="Journal pour ce compte">
        {u.audit.length === 0 ? <p className="muted">Aucune action.</p> : (
          <table className="table compact">
            <tbody>
              {u.audit.map((a, i) => (
                <tr key={i}>
                  <td className="mono small">{fmtDate(a.at)}</td>
                  <td>{actionLabel(a.action)}</td>
                  <td className="muted small mono">{Object.keys(a.details).length ? JSON.stringify(a.details) : ""}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Panel>
    </div>
  );
}
