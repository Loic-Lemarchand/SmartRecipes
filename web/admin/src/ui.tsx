// Petits composants de la console.
import { useEffect, useState, type ReactNode } from "react";
import { errorText } from "./api.ts";

export const fmtDate = (iso: string | null | undefined) =>
  iso ? new Date(iso).toLocaleString("fr-FR", { dateStyle: "short", timeStyle: "short" }) : "—";
export const fmtDay = (iso: string) => new Date(iso).toLocaleDateString("fr-FR", { day: "numeric", month: "short" });
export const fmtUsd = (n: number | null | undefined) =>
  (n ?? 0).toLocaleString("fr-FR", { style: "currency", currency: "USD", maximumFractionDigits: 2 });
export const fmtInt = (n: number | null | undefined) => (n ?? 0).toLocaleString("fr-FR");

/** Charge une donnée, avec état d'erreur et rechargement. */
export function useLoad<T>(load: () => Promise<T>, deps: unknown[]): {
  data: T | null; error: string | null; reload: () => void;
} {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [tick, setTick] = useState(0);
  useEffect(() => {
    let alive = true;
    setError(null);
    load().then((d) => alive && setData(d), (e) => alive && setError(errorText(e)));
    return () => {
      alive = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, tick]);
  return { data, error, reload: () => setTick((t) => t + 1) };
}

export function Panel({ title, actions, children }: { title: string; actions?: ReactNode; children: ReactNode }) {
  return (
    <section className="panel">
      <header className="panel-head">
        <h2>{title}</h2>
        {actions}
      </header>
      {children}
    </section>
  );
}

export function Stat({ label, value, hint, tone }: { label: string; value: ReactNode; hint?: ReactNode; tone?: "warn" }) {
  return (
    <div className={`stat${tone === "warn" ? " warn" : ""}`}>
      <div className="stat-label">{label}</div>
      <div className="stat-value mono">{value}</div>
      {hint && <div className="stat-hint">{hint}</div>}
    </div>
  );
}

export function Loading({ error }: { error?: string | null }) {
  return error ? <p className="error">{error}</p> : <p className="muted mono">chargement…</p>;
}

export function Badge({ children, tone }: { children: ReactNode; tone?: "ok" | "warn" | "danger" | "info" }) {
  return <span className={`badge ${tone ?? ""}`}>{children}</span>;
}

/**
 * Barres d'une seule série (une valeur par jour), avec infobulle au survol. Pas de légende : le titre
 * du panneau nomme la série. Couleur : --data (validée sur le fond sombre).
 */
export function DayBars({ points, format, label }: {
  points: { day: string; value: number }[];
  format: (n: number) => string;
  label: string;
}) {
  const [hover, setHover] = useState<number | null>(null);
  const W = 360, H = 130, PAD_B = 16, PAD_T = 10;
  const max = Math.max(1, ...points.map((p) => p.value));
  const slot = W / Math.max(1, points.length);
  const barW = Math.max(2, slot - 2); // 2 px d'écart entre barres
  const y = (v: number) => H - PAD_B - (v / max) * (H - PAD_B - PAD_T);
  const total = points.reduce((s, p) => s + p.value, 0);
  return (
    <figure className="chart">
      <svg viewBox={`0 0 ${W} ${H}`} role="img" aria-label={`${label} : ${format(total)} sur la période`}
        onMouseLeave={() => setHover(null)}>
        <line x1="0" x2={W} y1={H - PAD_B} y2={H - PAD_B} className="axis" />
        <text x="0" y={PAD_T + 4} className="tick">{format(max)}</text>
        {points.map((p, i) => {
          const top = y(p.value);
          const h = H - PAD_B - top;
          const x = i * slot + 1;
          const r = Math.min(4, barW / 2, h);
          return (
            <g key={p.day} onMouseEnter={() => setHover(i)}>
              <rect x={i * slot} y={PAD_T} width={slot} height={H - PAD_T} fill="transparent" />
              {p.value > 0 && (
                <path className={`bar${hover === i ? " on" : ""}`}
                  d={`M${x},${H - PAD_B} V${top + r} Q${x},${top} ${x + r},${top} H${x + barW - r} Q${x + barW},${top} ${x + barW},${top + r} V${H - PAD_B} Z`} />
              )}
            </g>
          );
        })}
        {points.length > 0 && (
          <>
            <text x="0" y={H - 4} className="tick">{fmtDay(points[0].day)}</text>
            <text x={W} y={H - 4} className="tick" textAnchor="end">{fmtDay(points[points.length - 1].day)}</text>
          </>
        )}
      </svg>
      <figcaption className="chart-tip mono">
        {hover !== null && points[hover]
          ? `${fmtDay(points[hover].day)} · ${format(points[hover].value)}`
          : `total ${format(total)}`}
      </figcaption>
    </figure>
  );
}

/** Bouton qui demande une confirmation explicite avant une action. */
export function ConfirmButton({ label, confirm, danger, onConfirm, disabled }: {
  label: string; confirm: string; danger?: boolean; disabled?: boolean; onConfirm: () => Promise<void>;
}) {
  const [busy, setBusy] = useState(false);
  return (
    <button className={`btn${danger ? " danger" : ""}`} disabled={busy || disabled}
      onClick={async () => {
        if (!window.confirm(confirm)) return;
        setBusy(true);
        try {
          await onConfirm();
        } catch (e) {
          window.alert(errorText(e));
        } finally {
          setBusy(false);
        }
      }}>
      {busy ? "…" : label}
    </button>
  );
}
