// Cuisine en cours et minuteurs (W8, site-web.md §3 bis), comme KitchenEngine dans l'application :
// une recette en cours (étape, portions), plusieurs minuteurs en parallèle, indépendants de l'étape
// affichée et de la page. L'état vit dans le navigateur (localStorage, par compte) : un
// rechargement ne perd ni l'étape ni les minuteurs. La progression est écrite dans
// user_recipe_state (cooking_active / cooking_step / cooking_servings, 2 s après le dernier
// changement) pour être reprise sur le téléphone ; « Terminer » ajoute un cook_event.
// Alarme : bips (Web Audio), titre de l'onglet, notification du navigateur si elle est permise.
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { useNavigate } from "react-router-dom";
import {
  addMinute, finished, formatClock, isStepTimer, type KitchenTimer, mostUrgent, remainingSeconds, running, startFreeTimer,
  startTimer, toggleTimer,
} from "@shared/kitchen.ts";
import { markCooked, patchRecipeState } from "./detail.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";

export interface CookingSession {
  recipeId: string;
  title: string;
  step: number;
  servings: number | null;
}

interface Stored {
  session: CookingSession | null;
  timers: KitchenTimer[];
}

export interface Kitchen {
  session: CookingSession | null;
  panelOpen: boolean;
  timers: KitchenTimer[];
  now: number;
  start: (recipeId: string, title: string, step: number, servings: number | null) => void;
  goTo: (step: number) => void;
  open: () => void;
  minimize: () => void;
  /** Fin de la cuisine ; `cooked` : « Terminer la recette » (compteur), sinon « Arrêter ». */
  finish: (cooked: boolean) => Promise<void>;
  /** [label] : minuteur libre (assistant), en plus de celui de l'étape ; sans : celui de l'étape. */
  startTimer: (recipeId: string, title: string, step: number, seconds: number, label?: string) => void;
  /** Cuisiner pour [servings] personnes (quantités du panneau recalculées). */
  setServings: (servings: number) => void;
  toggleTimer: (id: string) => void;
  addMinute: (id: string) => void;
  stopTimer: (id: string) => void;
  timerFor: (recipeId: string, step: number) => KitchenTimer | null;
  /** Message à montrer (notifications refusées, échec d'écriture). */
  notice: string | null;
  clearNotice: () => void;
}

const KitchenContext = createContext<Kitchen | null>(null);

export function useKitchen(): Kitchen {
  const kitchen = useContext(KitchenContext);
  if (!kitchen) throw new Error("KitchenProvider manquant");
  return kitchen;
}

const PROGRESS_DELAY = 2000;
const BEEP_EVERY = 2000;

function read(key: string): Stored {
  try {
    const raw = localStorage.getItem(key);
    const value = raw ? JSON.parse(raw) as Stored : null;
    if (value && Array.isArray(value.timers)) return { session: value.session ?? null, timers: value.timers };
  } catch {
    // Valeur abîmée : on repart de zéro.
  }
  return { session: null, timers: [] };
}

// ---------------------------------------------------------------------------------------------
// Alarme

let audio: AudioContext | null = null;

/** Prépare le son pendant un geste de l'utilisateur (les navigateurs l'exigent). */
function unlockAudio() {
  try {
    audio ??= new AudioContext();
    if (audio.state === "suspended") void audio.resume();
  } catch {
    audio = null;
  }
}

function beep() {
  if (!audio) return;
  const start = audio.currentTime;
  for (let i = 0; i < 3; i++) {
    const osc = audio.createOscillator();
    const gain = audio.createGain();
    osc.frequency.value = 880;
    const t = start + i * 0.25;
    gain.gain.setValueAtTime(0.0001, t);
    gain.gain.exponentialRampToValueAtTime(0.3, t + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, t + 0.18);
    osc.connect(gain).connect(audio.destination);
    osc.start(t);
    osc.stop(t + 0.2);
  }
  navigator.vibrate?.([200, 100, 200]);
}

function notify(title: string, body: string, tag: string) {
  if (typeof Notification === "undefined" || Notification.permission !== "granted") return;
  try {
    new Notification(title, { body, tag, requireInteraction: true });
  } catch {
    // Android : une notification de page demande un service worker ; le son et le titre suffisent.
  }
}

// ---------------------------------------------------------------------------------------------

export function KitchenProvider({ children }: { children: ReactNode }) {
  const { db, user } = useSession();
  const { t } = useText();
  const key = `faitout.kitchen.${user.id}`;
  const [stored, setStored] = useState<Stored>(() => read(key));
  const [panelOpen, setPanelOpen] = useState(false);
  const [now, setNow] = useState(() => Date.now());
  const [notice, setNotice] = useState<string | null>(null);
  const pending = useRef<ReturnType<typeof setTimeout> | null>(null);
  const notified = useRef(new Set<string>());

  useEffect(() => {
    localStorage.setItem(key, JSON.stringify(stored));
  }, [key, stored]);

  // Un autre onglet a changé la cuisine : on suit.
  useEffect(() => {
    const onStorage = (e: StorageEvent) => e.key === key && setStored(read(key));
    addEventListener("storage", onStorage);
    return () => removeEventListener("storage", onStorage);
  }, [key]);

  // Horloge : une seconde tant qu'un minuteur existe (décompte en temps absolu).
  const hasTimers = stored.timers.length > 0;
  useEffect(() => {
    if (!hasTimers) return;
    setNow(Date.now());
    const id = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, [hasTimers]);

  // Alarme : bips tant qu'un minuteur est terminé, notification une fois par fin.
  const ringing = stored.timers.filter((x) => finished(x, now));
  const isRinging = ringing.length > 0;
  useEffect(() => {
    for (const x of ringing) {
      const id = `${x.id}@${x.endsAt}`;
      if (notified.current.has(id)) continue;
      notified.current.add(id);
      notify(t("timer.notifTitle", { title: x.recipeTitle }), isStepTimer(x) ? t("timer.notifBody", { n: x.stepIndex + 1 }) : x.label ?? "", x.id);
    }
  });
  useEffect(() => {
    if (!isRinging) return;
    beep();
    const id = setInterval(beep, BEEP_EVERY);
    const title = document.title;
    document.title = `⏰ ${t("timer.finished")}`;
    return () => {
      clearInterval(id);
      document.title = title;
    };
  }, [isRinging]);

  // Progression écrite 2 s après le dernier changement (CookingProgressDebouncer).
  const writeProgress = useCallback((session: CookingSession | null, previous: string | null) => {
    if (pending.current) clearTimeout(pending.current);
    pending.current = null;
    if (previous && previous !== session?.recipeId) {
      patchRecipeState(db, user.id, previous, { cooking_active: false, cooking_step: null, cooking_servings: null })
        .catch(() => {});
    }
    if (!session) return;
    pending.current = setTimeout(() => {
      pending.current = null;
      patchRecipeState(db, user.id, session.recipeId, {
        cooking_active: true, cooking_step: session.step, cooking_servings: session.servings,
      }).catch(() => {});
    }, PROGRESS_DELAY);
  }, [db, user.id]);

  // Onglet fermé ou rechargé pendant l'attente : la dernière étape part tout de suite.
  const lastSession = useRef(stored.session);
  lastSession.current = stored.session;
  useEffect(() => {
    const flush = () => {
      const session = lastSession.current;
      if (!pending.current || !session) return;
      clearTimeout(pending.current);
      pending.current = null;
      patchRecipeState(db, user.id, session.recipeId, {
        cooking_active: true, cooking_step: session.step, cooking_servings: session.servings,
      }).catch(() => {});
    };
    addEventListener("pagehide", flush);
    return () => removeEventListener("pagehide", flush);
  }, [db, user.id]);

  const update = useCallback((change: (s: Stored) => Stored) => setStored((s) => change(s)), []);

  const kitchen = useMemo<Kitchen>(() => {
    const changeTimer = (id: string, f: (x: KitchenTimer) => KitchenTimer | null) =>
      update((s) => ({
        ...s,
        timers: s.timers.flatMap((x) => {
          if (x.id !== id) return [x];
          const next = f(x);
          return next ? [next] : [];
        }),
      }));
    return {
      session: stored.session,
      panelOpen,
      timers: stored.timers,
      now,
      start(recipeId, title, step, servings) {
        const session = { recipeId, title, step, servings };
        const previous = stored.session?.recipeId ?? null;
        update((s) => ({ ...s, session }));
        setPanelOpen(true);
        writeProgress(session, previous);
      },
      goTo(step) {
        const current = stored.session;
        if (!current || current.step === step) return;
        const session = { ...current, step };
        update((s) => ({ ...s, session }));
        writeProgress(session, null);
      },
      setServings(servings) {
        const current = stored.session;
        if (!current || current.servings === servings) return;
        const session = { ...current, servings };
        update((s) => ({ ...s, session }));
        writeProgress(session, null);
      },
      open: () => setPanelOpen(true),
      minimize: () => setPanelOpen(false),
      async finish(cooked) {
        const session = stored.session;
        if (!session) return;
        if (pending.current) clearTimeout(pending.current);
        pending.current = null;
        update((s) => ({ session: null, timers: s.timers.filter((x) => x.recipeId !== session.recipeId) }));
        setPanelOpen(false);
        if (cooked) {
          await markCooked(db, user.id, session.recipeId);
        } else {
          await patchRecipeState(db, user.id, session.recipeId, {
            cooking_active: false, cooking_step: null, cooking_servings: null,
          }).catch(() => {});
        }
      },
      startTimer(recipeId, title, step, seconds, label) {
        unlockAudio();
        if (typeof Notification !== "undefined" && Notification.permission === "default") {
          void Notification.requestPermission().then((p) => p === "denied" && setNotice(t("timer.notifDenied")));
        }
        const timer = label === undefined
          ? startTimer(recipeId, title, step, seconds, Date.now())
          : startFreeTimer(recipeId, title, step, seconds, label.trim() || t("timer.free"), Date.now());
        update((s) => ({ ...s, timers: [...s.timers.filter((x) => x.id !== timer.id), timer] }));
        setNow(Date.now());
      },
      toggleTimer: (id) => {
        unlockAudio();
        changeTimer(id, (x) => toggleTimer(x, Date.now()));
      },
      addMinute: (id) => changeTimer(id, (x) => addMinute(x, Date.now())),
      stopTimer: (id) => changeTimer(id, () => null),
      timerFor: (recipeId, step) =>
        stored.timers.find((x) => x.recipeId === recipeId && x.stepIndex === step && isStepTimer(x)) ?? null,
      notice,
      clearNotice: () => setNotice(null),
    };
  }, [stored, panelOpen, now, notice, update, writeProgress, db, user.id, t]);

  return <KitchenContext.Provider value={kitchen}>{children}<KitchenBar /></KitchenContext.Provider>;
}

// ---------------------------------------------------------------------------------------------
// Pastilles de minuteur et mini-barre

export function TimerPill({ timer, now, onClick, onToggle }: {
  timer: KitchenTimer;
  now: number;
  onClick?: () => void;
  onToggle: () => void;
}) {
  const { t } = useText();
  const done = finished(timer, now);
  return (
    <span className={done ? "timer-pill done" : "timer-pill"}>
      <button type="button" className="timer-pill-main" onClick={onClick} disabled={!onClick}>
        <span>{isStepTimer(timer) ? t("cook.step", { n: timer.stepIndex + 1 }) : timer.label}</span>
        <strong>{done ? t("timer.done") : formatClock(remainingSeconds(timer, now))}</strong>
      </button>
      {!done && (
        <button type="button" className="timer-pill-toggle" onClick={onToggle}
          aria-label={running(timer) ? t("timer.pause") : t("timer.resume")}>
          {running(timer) ? "⏸" : "▶"}
        </button>
      )}
    </span>
  );
}

/** Mini-barre (CookingMiniBar) : la cuisine ou un minuteur continue quand le panneau est replié. */
function KitchenBar() {
  const kitchen = useKitchen();
  const navigate = useNavigate();
  const { t } = useText();
  const { session, timers, now, panelOpen } = kitchen;
  if (panelOpen || (!session && timers.length === 0)) return null;
  const urgent = mostUrgent(timers, now);
  const goTo = (recipeId: string) => navigate(`/app/recipes/${recipeId}`, { state: { cook: true } });
  const ringing = timers.filter((x) => finished(x, now));
  return (
    <div className={ringing.length ? "kitchen-bar ringing" : "kitchen-bar"} role="region" aria-label={t("cook.title")}>
      <div className="wrap kitchen-bar-inner">
        {session && (
          <button type="button" className="kitchen-bar-session" onClick={() => goTo(session.recipeId)} aria-label={t("cook.open")}>
            <span className="muted small">🍳 {session.title}</span>
            <strong>{t("cook.step", { n: session.step + 1 })}</strong>
          </button>
        )}
        <div className="kitchen-bar-timers">
          {ringing.map((x) => (
            <span key={x.id} className="timer-pill done">
              <button type="button" className="timer-pill-main" onClick={() => goTo(x.recipeId)}>
                <span>{x.recipeTitle} · {isStepTimer(x) ? t("cook.step", { n: x.stepIndex + 1 }) : x.label}</span>
                <strong>{t("timer.done")}</strong>
              </button>
              <button type="button" className="timer-pill-toggle" onClick={() => kitchen.addMinute(x.id)}>{t("timer.addMinute")}</button>
              <button type="button" className="timer-pill-toggle" onClick={() => kitchen.stopTimer(x.id)}>{t("timer.stopAlarm")}</button>
            </span>
          ))}
          {urgent && !finished(urgent, now) && (
            <TimerPill timer={urgent} now={now} onClick={() => goTo(urgent.recipeId)} onToggle={() => kitchen.toggleTimer(urgent.id)} />
          )}
          {timers.length - ringing.length > 1 && (
            <span className="muted small">+{timers.length - ringing.length - 1}</span>
          )}
        </div>
      </div>
    </div>
  );
}
