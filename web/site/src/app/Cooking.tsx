// Panneau du mode cuisine (W8, site-web.md §3 bis), comme CookingPanel dans l'application : une
// étape en grand (boutons, flèches du clavier ou glisser), ingrédients de l'étape avec leur
// quantité, minuteur de l'étape (pause, +1 min, alarme) et pastilles des autres minuteurs,
// assistant IA (mode IA avancée), mains libres (reconnaissance vocale du navigateur) et
// « Terminer la recette ». L'écran reste allumé tant que le panneau est ouvert (Wake Lock).
import { useEffect, useRef, useState } from "react";
import {
  finished, formatClock, ingredientsInStep, type KitchenTimer, parseVoice, progress, remainingSeconds, running,
  stepSeconds, type VoiceCommand,
} from "@shared/kitchen.ts";
import { FunctionError, type Ingredient, type Recipe } from "./data.ts";
import { askAssistant } from "./detail.ts";
import { type Kitchen, TimerPill } from "./kitchen.tsx";
import { aiError, ReportAiButton } from "./RecipeParts.tsx";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";

const SWIPE = 60;

export function CookingPanel({ recipe, kitchen, heavyAi, line, onFinished }: {
  recipe: Recipe;
  kitchen: Kitchen;
  heavyAi: boolean;
  /** Ligne d'ingrédient avec la quantité aux portions choisies. */
  line: (i: Ingredient) => string;
  onFinished: (message: string) => void;
}) {
  const { t } = useText();
  const session = kitchen.session!;
  const steps = [...recipe.steps].sort((a, b) => a.position - b.position);
  const count = steps.length;
  const index = Math.min(Math.max(session.step, 0), count - 1);
  const step = steps[index];
  const [handsFree, setHandsFree] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const touch = useRef<number | null>(null);

  const goTo = (n: number) => kitchen.goTo(Math.min(Math.max(n, 0), count - 1));
  const startStepTimer = (n: number): boolean => {
    const seconds = stepSeconds(steps[n]);
    if (!seconds) return false;
    if (!kitchen.timerFor(recipe.id, n)) kitchen.startTimer(recipe.id, recipe.title, n, seconds);
    return true;
  };
  const finish = async (cooked: boolean) => {
    try {
      await kitchen.finish(cooked);
      if (cooked) onFinished(t("cook.finished"));
    } catch {
      onFinished(t("cook.finishFailed"));
    }
  };

  useWakeLock();

  // Clavier : ← → pour changer d'étape, Échap pour replier (pas pendant la saisie).
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      if (target && (target.tagName === "INPUT" || target.tagName === "TEXTAREA")) return;
      if (e.key === "ArrowRight") goTo(index + 1);
      else if (e.key === "ArrowLeft") goTo(index - 1);
      else if (e.key === "Escape") kitchen.minimize();
    };
    addEventListener("keydown", onKey);
    return () => removeEventListener("keydown", onKey);
  });

  // Rien à faire défiler derrière le panneau.
  useEffect(() => {
    const previous = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.body.style.overflow = previous;
    };
  }, []);

  const voice = useHandsFree(handsFree, (command, speak) => {
    if (command === "NEXT") goTo(index + 1);
    else if (command === "PREVIOUS") goTo(index - 1);
    else if (command === "REPEAT") speak(step.text);
    else if (!startStepTimer(index)) speak(t("handsFree.noTimer"));
  }, (problem) => {
    setHandsFree(false);
    setMessage(t(problem === "denied" ? "handsFree.denied" : "handsFree.unavailable"));
  });
  // Mains libres : chaque étape affichée est lue à voix haute.
  useEffect(() => {
    if (handsFree) voice.speak(step.text);
  }, [handsFree, index]);

  const toggleHandsFree = () => {
    if (handsFree) setHandsFree(false);
    else if (!voice.available) setMessage(t("handsFree.unavailable"));
    else {
      setMessage(null);
      setHandsFree(true);
    }
  };

  const seconds = stepSeconds(step);
  const timer = kitchen.timerFor(recipe.id, index);
  const others = kitchen.timers.filter((x) => !(x.recipeId === recipe.id && x.stepIndex === index));
  const found = ingredientsInStep(step.text, recipe.ingredients);
  // À la première étape, si aucun nom n'est cité, toute la liste en « Mise en place » plutôt que rien.
  const miseEnPlace = index === 0 && found.length === 0;
  const stepIngredients = miseEnPlace ? recipe.ingredients : found;
  const isLast = index === count - 1;
  const notice = message ?? kitchen.notice;

  return (
    <div className="cooking" role="dialog" aria-modal="true" aria-label={t("cook.title")}
      onTouchStart={(e) => (touch.current = e.touches[0].clientX)}
      onTouchEnd={(e) => {
        if (touch.current === null) return;
        const dx = e.changedTouches[0].clientX - touch.current;
        touch.current = null;
        if (Math.abs(dx) > SWIPE) goTo(index + (dx < 0 ? 1 : -1));
      }}>
      <div className="cooking-inner">
        <header className="cooking-head">
          <button className="btn ghost small" type="button" onClick={kitchen.minimize} aria-label={t("cook.collapse")}>⌄ {t("cook.collapse")}</button>
          <div className="cooking-title">
            <span className="muted small">{recipe.title}</span>
            <strong>{t("cook.stepOf", { n: index + 1, count })}</strong>
          </div>
          <button className={handsFree ? "btn small primary" : "btn ghost small"} type="button" aria-pressed={handsFree} onClick={toggleHandsFree}>
            {handsFree ? "🎙" : "🎙︎"} {t("handsFree.label")}
          </button>
          <button className="btn ghost small" type="button" onClick={() => void finish(false)}>{t("cook.stop")}</button>
        </header>
        {handsFree && (
          <p className="small cooking-hint">{t("handsFree.on")} <span className="muted">{t("handsFree.privacy")}</span></p>
        )}
        {notice && (
          <p className="notice small" role="status">
            {notice}{" "}
            <button className="link-btn small" type="button" onClick={() => {
              setMessage(null);
              kitchen.clearNotice();
            }}>✕</button>
          </p>
        )}

        <div className="cooking-progress" role="group" aria-label={t("cook.title")}>
          {steps.map((s, i) => (
            <button key={s.id} type="button" className={i <= index ? "on" : undefined} onClick={() => goTo(i)}
              aria-label={t("cook.goToStep", { n: i + 1 })} aria-current={i === index ? "step" : undefined} />
          ))}
        </div>
        {others.length > 0 && (
          <div className="cooking-timers">
            {others.map((x) => (
              <TimerPill key={x.id} timer={x} now={kitchen.now}
                onClick={x.recipeId === recipe.id ? () => goTo(x.stepIndex) : undefined}
                onToggle={() => kitchen.toggleTimer(x.id)} />
            ))}
          </div>
        )}

        <div className="cooking-step" aria-live="polite">
          <p className="cooking-text">{step.text}</p>
          {timer
            ? <TimerCard timer={timer} now={kitchen.now} kitchen={kitchen} />
            : seconds && (
              <button className="btn primary cooking-timer-start" type="button" onClick={() => startStepTimer(index)}>
                ⏱ {t("timer.start", { t: formatClock(seconds) })}
              </button>
            )}
          {stepIngredients.length > 0 && (
            <div className="cooking-ingredients">
              <h3>{t(miseEnPlace ? "cook.miseEnPlace" : "cook.forThisStep")}</h3>
              <ul>
                {stepIngredients.map((i) => <li key={i.id}>{line(i)}</li>)}
              </ul>
            </div>
          )}
        </div>

        {heavyAi && <Assistant recipe={recipe} stepIndex={index} />}

        <footer className="cooking-foot">
          <button className="btn ghost" type="button" disabled={index === 0} onClick={() => goTo(index - 1)} aria-label={t("cook.previous")}>←</button>
          <button className="btn primary" type="button" onClick={() => (isLast ? void finish(true) : goTo(index + 1))}>
            {isLast ? t("cook.finish") : `${t("cook.next")} →`}
          </button>
        </footer>
        <p className="muted small cooking-keys">{t("cook.keyboard")}</p>
      </div>
    </div>
  );
}

function TimerCard({ timer, now, kitchen }: { timer: KitchenTimer; now: number; kitchen: Kitchen }) {
  const { t } = useText();
  const done = finished(timer, now);
  return (
    <div className={done ? "timer-card done" : "timer-card"}>
      <div className="timer-card-top">
        <div>
          <p className="muted small">{done ? t("timer.finished") : running(timer) ? t("timer.label") : t("timer.paused")}</p>
          <p className="timer-clock">{formatClock(remainingSeconds(timer, now))}</p>
        </div>
        {!done && (
          <button className="btn ghost timer-toggle" type="button" onClick={() => kitchen.toggleTimer(timer.id)}
            aria-label={running(timer) ? t("timer.pause") : t("timer.resume")}>
            {running(timer) ? "⏸" : "▶"}
          </button>
        )}
      </div>
      <div className="timer-bar"><span style={{ width: `${Math.round(progress(timer, now) * 100)}%` }} /></div>
      <div className="btn-row">
        <button className="btn ghost small" type="button" onClick={() => kitchen.addMinute(timer.id)}>{t("timer.addMinute")}</button>
        <button className="btn ghost small" type="button" onClick={() => kitchen.stopTimer(timer.id)}>
          ■ {done ? t("timer.stopAlarm") : t("timer.stop")}
        </button>
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------------------------
// Assistant (mode IA avancée) : question libre sur l'étape affichée

const SUGGESTIONS = ["substitute", "done", "ahead", "keep"] as const;

function Assistant({ recipe, stepIndex }: { recipe: Recipe; stepIndex: number }) {
  const { t, lang } = useText();
  const { db } = useSession();
  const [open, setOpen] = useState(false);
  const [question, setQuestion] = useState("");
  const [asked, setAsked] = useState<string | null>(null);
  const [answer, setAnswer] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [asking, setAsking] = useState(false);
  const [reported, setReported] = useState<string | null>(null);

  const ask = async () => {
    const text = question.trim();
    if (text.length < 2 || asking) return;
    setAsking(true);
    setAsked(text);
    setQuestion("");
    setAnswer(null);
    setError(null);
    try {
      setAnswer(await askAssistant(db, recipe, text, stepIndex, lang));
    } catch (e) {
      setError(aiError(e instanceof FunctionError ? e.code : "NETWORK", t));
    }
    setAsking(false);
  };
  const close = () => {
    setOpen(false);
    setAsked(null);
    setAnswer(null);
    setError(null);
    setQuestion("");
  };

  if (!open) {
    return <button className="link-btn cooking-ask" type="button" onClick={() => setOpen(true)}>✨ {t("assistant.prompt")}</button>;
  }
  return (
    <div className="assistant">
      {asked && (
        <div className="assistant-answer">
          <p><strong>{asked}</strong></p>
          {asking && <p className="muted" role="status">{t("assistant.thinking")}</p>}
          {answer && (
            <>
              <p className="muted small">{t("assistant.answer")}</p>
              <p>{answer}</p>
              <ReportAiButton kind="ANSWER" recipe={recipe} excerpt={`${asked} — ${answer}`} onDone={setReported} />
              {reported && <span className="muted small"> {reported}</span>}
            </>
          )}
          {error && <p className="notice small">{error}</p>}
        </div>
      )}
      {!asked && (
        <p className="chips">
          {SUGGESTIONS.map((s) => (
            <button key={s} className="chip" type="button" onClick={() => setQuestion(t(`assistant.suggest.${s}`))}>
              {t(`assistant.suggest.${s}`)}
            </button>
          ))}
        </p>
      )}
      <form className="assistant-form" onSubmit={(e) => {
        e.preventDefault();
        void ask();
      }}>
        <input value={question} maxLength={500} placeholder={t("assistant.placeholder")} aria-label={t("assistant.prompt")}
          onChange={(e) => setQuestion(e.target.value)} />
        <button className="btn primary small" type="submit" disabled={asking || question.trim().length < 2}>{t("assistant.send")}</button>
        <button className="btn ghost small" type="button" onClick={close} aria-label={t("assistant.close")}>✕</button>
      </form>
    </div>
  );
}

// ---------------------------------------------------------------------------------------------
// Écran allumé et mains libres

/** Garde l'écran allumé tant que le composant est affiché (repris au retour sur l'onglet). */
function useWakeLock() {
  useEffect(() => {
    const api = (navigator as Navigator & { wakeLock?: { request(type: "screen"): Promise<{ release(): Promise<void> }> } }).wakeLock;
    if (!api) return;
    let lock: { release(): Promise<void> } | null = null;
    let alive = true;
    const take = () => {
      if (document.visibilityState !== "visible") return;
      api.request("screen").then((l) => {
        if (alive) lock = l;
        else void l.release();
      }).catch(() => {});
    };
    take();
    document.addEventListener("visibilitychange", take);
    return () => {
      alive = false;
      document.removeEventListener("visibilitychange", take);
      void lock?.release().catch(() => {});
    };
  }, []);
}

interface Recognition {
  lang: string;
  continuous: boolean;
  interimResults: boolean;
  maxAlternatives: number;
  onresult: ((e: { resultIndex: number; results: ArrayLike<ArrayLike<{ transcript: string }> & { isFinal: boolean }> }) => void) | null;
  onerror: ((e: { error: string }) => void) | null;
  onend: (() => void) | null;
  start(): void;
  abort(): void;
}

function recognitionClass(): (new () => Recognition) | null {
  const w = globalThis as unknown as { SpeechRecognition?: new () => Recognition; webkitSpeechRecognition?: new () => Recognition };
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null;
}

/**
 * Mains libres (HandsFreeSession) : écoute continue des commandes et lecture des étapes. L'écoute
 * s'interrompt pendant la lecture pour ne pas s'entendre elle-même.
 */
function useHandsFree(
  enabled: boolean,
  onCommand: (command: VoiceCommand, speak: (text: string) => void) => void,
  onProblem: (problem: "denied" | "unavailable") => void,
) {
  const { lang } = useText();
  const latest = useRef({ onCommand, onProblem });
  latest.current = { onCommand, onProblem };
  const control = useRef<{ speak: (text: string) => void }>({ speak: () => {} });
  const Klass = recognitionClass();

  useEffect(() => {
    if (!enabled || !Klass) return;
    let active = true;
    let speaking = false;
    let listening = false;
    let restart: ReturnType<typeof setTimeout> | null = null;
    const recognizer = new Klass();
    recognizer.lang = lang === "fr" ? "fr-FR" : "en-US";
    recognizer.continuous = true;
    recognizer.interimResults = false;
    recognizer.maxAlternatives = 3;

    const listen = () => {
      if (!active || speaking || listening) return;
      try {
        recognizer.start();
        listening = true;
      } catch {
        // Déjà en écoute.
      }
    };
    const listenLater = (ms = 300) => {
      if (restart) clearTimeout(restart);
      restart = setTimeout(listen, ms);
    };
    const speak = (text: string) => {
      if (!("speechSynthesis" in globalThis)) return;
      speaking = true;
      recognizer.abort();
      speechSynthesis.cancel();
      const utterance = new SpeechSynthesisUtterance(text);
      utterance.lang = recognizer.lang;
      utterance.onend = utterance.onerror = () => {
        speaking = false;
        listenLater();
      };
      speechSynthesis.speak(utterance);
    };
    control.current = { speak };

    recognizer.onresult = (e) => {
      for (let i = e.resultIndex; i < e.results.length; i++) {
        const result = e.results[i];
        if (!result.isFinal) continue;
        const heard = Array.from({ length: result.length }, (_, k) => result[k].transcript);
        const command = parseVoice(heard);
        if (command) latest.current.onCommand(command, speak);
      }
    };
    recognizer.onerror = (e) => {
      if (e.error === "not-allowed" || e.error === "service-not-allowed") {
        active = false;
        latest.current.onProblem(e.error === "not-allowed" ? "denied" : "unavailable");
      }
    };
    // Silence, fin de phrase ou coupure : on réécoute.
    recognizer.onend = () => {
      listening = false;
      if (active && !speaking) listenLater();
    };
    listen();
    return () => {
      active = false;
      if (restart) clearTimeout(restart);
      recognizer.onend = null;
      recognizer.abort();
      if ("speechSynthesis" in globalThis) speechSynthesis.cancel();
      control.current = { speak: () => {} };
    };
  }, [enabled, lang, Klass]);

  return { available: Klass !== null, speak: (text: string) => control.current.speak(text) };
}
