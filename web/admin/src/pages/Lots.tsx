// Lots à relire (tâche P12) : un dossier du PC (tools/communaute-lot) contient une recette reformulée
// par fichier (recettes/<id>.json) et la photo de la source pour référence (images/<id>.jpg, jamais
// publiée). On l'ouvre avec l'API d'accès aux fichiers du navigateur (Chrome ou Edge) : la console lit,
// enregistre les retouches dans le fichier, puis publie par la fonction « admin », une recette ou
// toutes les recettes cochées. Pas de fenêtre de confirmation (demandé le 2026-12-13) : « Publier »
// publie. Raccourcis clavier : voir SHORTCUTS. Rien ne quitte le PC tant qu'on n'a pas publié.
import { useEffect, useMemo, useRef, useState } from "react";
import {
  checkContent, DIET_FLAGS, DIFFICULTIES, ingredientsFromText, ingredientsToText, type LotFamily, type LotFile,
  type LotStatus, pickFamily, type PublicContent, sourceKey, stepsFromText, stepsToText,
  isLotFormat, LOT_FORMAT,
} from "@shared/lot.ts";
import { api, errorText, type FamilyCandidate } from "../api.ts";
import { Badge, fmtDate, Panel } from "../ui.tsx";

interface Entry {
  name: string;
  file: LotFile;
}

/** Actions de la recette ouverte, appelées par les raccourcis et avant une action groupée. */
interface EditorActions {
  publish(): void;
  discard(): void;
  restore(): void;
  save(): void;
  /** Écrit les retouches non enregistrées (avant une action groupée). */
  flush(): Promise<void>;
}

type Flash = { text: string; tone: "ok" | "error" };

type Picker = (options?: { id?: string; mode?: "read" | "readwrite" }) => Promise<FileSystemDirectoryHandle>;
const picker = (): Picker | undefined => (window as unknown as { showDirectoryPicker?: Picker }).showDirectoryPicker;

const STATUS: Record<LotStatus, { label: string; tone?: "ok" | "warn" | "danger" | "info" }> = {
  A_RELIRE: { label: "à relire" },
  MODIFIEE: { label: "retouchée", tone: "info" },
  PUBLIEE: { label: "publiée", tone: "ok" },
  ECARTEE: { label: "écartée", tone: "warn" },
};
const FILTERS: { id: LotStatus | "TOUT"; label: string }[] = [
  { id: "TOUT", label: "Tout" },
  { id: "A_RELIRE", label: "À relire" },
  { id: "MODIFIEE", label: "Retouchées" },
  { id: "PUBLIEE", label: "Publiées" },
  { id: "ECARTEE", label: "Écartées" },
];
const DIET_LABELS: Record<string, string> = {
  VEGETARIAN: "végétarien", VEGAN: "végan", GLUTEN_FREE: "sans gluten", LACTOSE_FREE: "sans lactose",
  NUT_FREE: "sans fruits à coque", PORK_FREE: "sans porc",
};
const DIFFICULTY_LABELS: Record<string, string> = { EASY: "facile", MEDIUM: "moyenne", HARD: "difficile" };

/** Raccourcis (hors champ de saisie, sauf Ctrl+S et Ctrl+Entrée). */
const SHORTCUTS: [string, string][] = [
  ["J ou ↓", "recette suivante dans la liste"],
  ["K ou ↑", "recette précédente"],
  ["N", "prochaine recette à traiter"],
  ["P ou Ctrl+Entrée", "publier la recette ouverte"],
  ["E", "écarter la recette ouverte"],
  ["R", "remettre à relire (recette écartée)"],
  ["Ctrl+S", "enregistrer les retouches"],
  ["X ou Espace", "cocher ou décocher la recette ouverte"],
  ["Maj+clic", "cocher toute une plage"],
  ["A", "cocher toutes les recettes affichées (ou les décocher)"],
  ["Maj+P", "publier les recettes cochées"],
  ["Maj+E", "écarter les recettes cochées"],
  ["/", "chercher un titre"],
  ["Échap", "quitter le champ de saisie"],
  ["?", "afficher ou masquer cette aide"],
];

async function readEntries(dir: FileSystemDirectoryHandle): Promise<Entry[]> {
  const recipes = await dir.getDirectoryHandle("recettes");
  const entries: Entry[] = [];
  const handles = (recipes as unknown as { values(): AsyncIterable<FileSystemHandle> }).values();
  for await (const handle of handles) {
    if (handle.kind !== "file" || !handle.name.endsWith(".json")) continue;
    try {
      const file = JSON.parse(await (await (handle as FileSystemFileHandle).getFile()).text()) as LotFile;
      if (isLotFormat(file.format)) entries.push({ name: handle.name, file: { ...file, format: LOT_FORMAT } });
    } catch { /* fichier illisible : ignoré */ }
  }
  return entries.sort((a, b) =>
    (a.file.source.category ?? "").localeCompare(b.file.source.category ?? "", "fr") ||
    a.file.content.title.localeCompare(b.file.content.title, "fr"));
}

async function writeEntry(dir: FileSystemDirectoryHandle, entry: Entry): Promise<void> {
  const recipes = await dir.getDirectoryHandle("recettes");
  const handle = await recipes.getFileHandle(entry.name);
  const out = await handle.createWritable();
  await out.write(JSON.stringify(entry.file, null, 2) + "\n");
  await out.close();
}

/** Publie [content] et renvoie le fichier marqué « publiée ». Une nouvelle version garde son plat. */
async function publishFile(file: LotFile, content: PublicContent, family: LotFamily | null): Promise<LotFile> {
  const again = file.published !== null;
  const res = await api.communityImport({
    source_key: sourceKey(file),
    family_id: again ? null : family?.id ?? null,
    family_title: again || family?.id ? null : family?.title.trim() || null,
    ai_score: file.review.score,
    content,
  });
  return {
    ...file, content: res.content, status: "PUBLIEE", family: family ?? file.family ?? null,
    published: { variant_id: res.variant_id, version_id: res.version_id, status: res.status, at: new Date().toISOString() },
  };
}

/** Plat choisi, sinon le plat existant de même nom, sinon un nouveau plat. */
async function familyFor(file: LotFile, chosen: LotFamily | null, title: string): Promise<LotFamily> {
  return chosen ?? file.family ?? pickFamily(title, await api.communityCandidates(title));
}

export function Lots() {
  const [dir, setDir] = useState<FileSystemDirectoryHandle | null>(null);
  const [entries, setEntries] = useState<Entry[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [filter, setFilter] = useState<LotStatus | "TOUT">("A_RELIRE");
  const [search, setSearch] = useState("");
  const [selected, setSelected] = useState<string | null>(null);
  const [checked, setChecked] = useState<Set<string>>(new Set());
  const [anchor, setAnchor] = useState<string | null>(null);
  const [flash, setFlash] = useState<Flash | null>(null);
  const [bulk, setBulk] = useState<{ label: string; done: number; total: number } | null>(null);
  const [bulkErrors, setBulkErrors] = useState<string[]>([]);
  const [help, setHelp] = useState(false);
  const entriesRef = useRef<Entry[]>([]);
  const editorRef = useRef<EditorActions | null>(null);
  const stopRef = useRef(false);
  const searchRef = useRef<HTMLInputElement>(null);
  const listRef = useRef<HTMLUListElement>(null);
  const keyRef = useRef<(e: KeyboardEvent) => void>(() => {});
  entriesRef.current = entries;

  const open = async () => {
    setError(null);
    try {
      const handle = await picker()!({ id: "faitout-lot", mode: "readwrite" });
      const list = await readEntries(handle);
      if (list.length === 0) throw new Error("Aucune recette : choisis le dossier du lot (celui qui contient « recettes »).");
      setDir(handle);
      setEntries(list);
      setChecked(new Set());
      setSelected(list.find((e) => e.file.status === "A_RELIRE")?.name ?? list[0].name);
    } catch (e) {
      if ((e as Error).name === "AbortError") return;
      setError((e as Error).name === "NotFoundError"
        ? "Ce dossier n'a pas de sous-dossier « recettes » : choisis le dossier du lot."
        : errorText(e));
    }
  };

  const counts = useMemo(() => {
    const c: Record<string, number> = { TOUT: entries.length };
    for (const e of entries) c[e.file.status] = (c[e.file.status] ?? 0) + 1;
    return c;
  }, [entries]);
  const words = search.trim().toLowerCase();
  const shown = entries.filter((e) => (filter === "TOUT" || e.file.status === filter) &&
    (!words || `${e.file.content.title} ${e.file.source.title} ${e.file.source.category ?? ""}`.toLowerCase().includes(words)));
  const current = entries.find((e) => e.name === selected) ?? null;
  const allShownChecked = shown.length > 0 && shown.every((e) => checked.has(e.name));
  const someShownChecked = shown.some((e) => checked.has(e.name));

  const say = (text: string, tone: Flash["tone"] = "ok") => setFlash({ text, tone });
  useEffect(() => {
    if (!flash || flash.tone === "error") return;
    const timer = setTimeout(() => setFlash(null), 6000);
    return () => clearTimeout(timer);
  }, [flash]);

  const save = async (entry: Entry) => {
    await writeEntry(dir!, entry);
    entriesRef.current = entriesRef.current.map((e) => (e.name === entry.name ? entry : e));
    setEntries((list) => list.map((e) => (e.name === entry.name ? entry : e)));
    // Publiée ou écartée : plus rien à faire dessus, elle sort de la sélection.
    if (entry.file.status === "PUBLIEE" || entry.file.status === "ECARTEE") {
      setChecked((set) => {
        if (!set.has(entry.name)) return set;
        const next = new Set(set);
        next.delete(entry.name);
        return next;
      });
    }
  };
  /** Recette suivante encore à traiter (dans la liste affichée). */
  const next = () => {
    const i = shown.findIndex((e) => e.name === selected);
    const after = [...shown.slice(i + 1), ...shown.slice(0, Math.max(0, i))]
      .find((e) => e.file.status === "A_RELIRE" || e.file.status === "MODIFIEE");
    if (after) setSelected(after.name);
  };
  const move = (delta: number) => {
    if (shown.length === 0) return;
    const i = shown.findIndex((e) => e.name === selected);
    const target = i < 0 ? 0 : Math.min(shown.length - 1, Math.max(0, i + delta));
    setSelected(shown[target].name);
  };
  useEffect(() => {
    if (!selected) return;
    listRef.current?.querySelector(`[data-name="${CSS.escape(selected)}"]`)?.scrollIntoView({ block: "nearest" });
  }, [selected]);

  const toggleCheck = (name: string, range: boolean) => {
    setChecked((set) => {
      const next = new Set(set);
      const on = !set.has(name);
      const from = range && anchor ? shown.findIndex((e) => e.name === anchor) : -1;
      const to = shown.findIndex((e) => e.name === name);
      const names = from >= 0 && to >= 0
        ? shown.slice(Math.min(from, to), Math.max(from, to) + 1).map((e) => e.name)
        : [name];
      for (const n of names) if (on) next.add(n); else next.delete(n);
      return next;
    });
    setAnchor(name);
  };
  const checkAll = () => setChecked((set) => {
    const next = new Set(set);
    for (const e of shown) if (allShownChecked) next.delete(e.name); else next.add(e.name);
    return next;
  });

  /** Action sur toutes les recettes cochées, une à la fois ; un texte = recette laissée de côté. */
  const runBulk = async (label: string, act: (e: Entry) => Promise<Entry | string | null>) => {
    if (bulk || checked.size === 0) return;
    try {
      await editorRef.current?.flush();
    } catch (e) {
      say(`Recette ouverte non enregistrée : ${errorText(e)}`, "error");
      return;
    }
    const names = entriesRef.current.filter((e) => checked.has(e.name)).map((e) => e.name);
    stopRef.current = false;
    setBulkErrors([]);
    const errors: string[] = [];
    let done = 0;
    for (let i = 0; i < names.length && !stopRef.current; i++) {
      setBulk({ label, done: i, total: names.length });
      const entry = entriesRef.current.find((e) => e.name === names[i]);
      if (!entry) continue;
      try {
        const out = await act(entry);
        if (typeof out === "string") {
          errors.push(`${entry.file.content.title} : ${out}`);
          continue;
        }
        if (out) await save(out);
        done++;
        setChecked((set) => {
          const next = new Set(set);
          next.delete(entry.name);
          return next;
        });
      } catch (e) {
        errors.push(`${entry.file.content.title} : ${errorText(e)}`);
      }
    }
    setBulk(null);
    setBulkErrors(errors);
    say(`${label} : ${done} sur ${names.length}${stopRef.current ? " (arrêté)" : ""}` +
      (errors.length ? `, ${errors.length} laissée(s) de côté.` : "."), errors.length ? "error" : "ok");
  };
  const bulkPublish = () => runBulk("Publication", async ({ name, file }) => {
    if (file.status === "ECARTEE") return "écartée, pas publiée";
    if (file.published) return "déjà publiée (ouvre-la pour publier une nouvelle version)";
    const problems = checkContent(file.content);
    if (problems.length > 0) return problems[0];
    return { name, file: await publishFile(file, file.content, await familyFor(file, null, file.content.title)) };
  });
  const bulkDiscard = () => runBulk("Écartées", async ({ name, file }) => {
    if (file.published) return "déjà publiée";
    return file.status === "ECARTEE" ? null : { name, file: { ...file, status: "ECARTEE" } };
  });
  const bulkRestore = () => runBulk("Remises à relire", async ({ name, file }) =>
    file.status !== "ECARTEE" ? null : { name, file: { ...file, status: file.published ? "PUBLIEE" : "A_RELIRE" } });

  // Raccourcis : le gestionnaire est remplacé à chaque rendu (il voit l'état courant), enregistré une fois.
  useEffect(() => {
    keyRef.current = (ev: KeyboardEvent) => {
      if (!dir) return;
      const t = ev.target as HTMLElement | null;
      const type = t?.tagName === "INPUT" ? (t as HTMLInputElement).type : "";
      const field = !!t && (t.isContentEditable || t.tagName === "TEXTAREA" || t.tagName === "SELECT" ||
        (t.tagName === "INPUT" && !["checkbox", "radio", "button"].includes(type)));
      const mod = ev.ctrlKey || ev.metaKey;
      const ed = editorRef.current;
      const handled = () => {
        ev.preventDefault();
        ev.stopPropagation();
      };
      if (mod && ev.key.toLowerCase() === "s") return (handled(), ed?.save());
      if (mod && ev.key === "Enter") return (handled(), ed?.publish());
      if (ev.key === "Escape") {
        if (field) (handled(), t!.blur());
        else if (help) (handled(), setHelp(false));
        return;
      }
      if (field || mod || ev.altKey || bulk) return;
      // Espace sur un bouton ou une case : comportement normal du navigateur.
      if (ev.key === " " && (t?.tagName === "BUTTON" || type === "checkbox" || type === "radio")) return;
      // Maj+lettre : la touche peut arriver en minuscule (verrouillage majuscules, certains claviers).
      const key = ev.shiftKey && ev.key.length === 1 ? ev.key.toUpperCase() : ev.key;
      switch (key) {
        case "j": case "ArrowDown": move(1); break;
        case "k": case "ArrowUp": move(-1); break;
        case "n": next(); break;
        case "p": ed?.publish(); break;
        case "e": ed?.discard(); break;
        case "r": ed?.restore(); break;
        case "x": case " ": if (selected) toggleCheck(selected, false); break;
        case "a": checkAll(); break;
        case "P": void bulkPublish(); break;
        case "E": void bulkDiscard(); break;
        case "/": searchRef.current?.focus(); break;
        case "?": setHelp((h) => !h); break;
        default: return;
      }
      handled();
    };
  });
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => keyRef.current(e);
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  if (!picker()) {
    return (
      <div className="page">
        <div className="page-head"><h1>Lots à relire</h1></div>
        <p className="error">Ce navigateur ne sait pas ouvrir un dossier du PC : utilise Chrome ou Edge.</p>
      </div>
    );
  }

  return (
    <div className="page wide">
      <div className="page-head">
        <h1>Lots à relire</h1>
        <div className="row">
          {dir && <span className="muted mono small">{dir.name} · {entries.length} recette(s)</span>}
          {dir && <button className="btn" onClick={() => setHelp((h) => !h)}>Raccourcis <kbd>?</kbd></button>}
          <button className={`btn${dir ? "" : " primary"}`} onClick={open}>{dir ? "Ouvrir un autre lot" : "Ouvrir le dossier du lot"}</button>
        </div>
      </div>
      {error && <p className="error">{error}</p>}
      {help && (
        <Panel title="Raccourcis clavier">
          <dl className="shortcuts">
            {SHORTCUTS.map(([keys, what]) => (
              <div key={keys}><dt><kbd>{keys}</kbd></dt><dd>{what}</dd></div>
            ))}
          </dl>
        </Panel>
      )}
      {!dir ? (
        <Panel title="Comment ça marche">
          <ol className="help">
            <li>Le lot est un dossier du PC préparé par <code>tools/communaute-lot</code> : <code>recettes/</code> (une recette
              par fichier) et <code>images/</code> (photo de la source, pour comparer : elle n'est jamais publiée).</li>
            <li>Ouvre ce dossier : le navigateur demande l'autorisation de le lire et d'y écrire.</li>
            <li>Relis chaque recette, retouche-la si besoin (« Enregistrer » écrit dans le fichier), puis « Publier » :
              elle part tout de suite dans la Communauté sous ton compte, vérifiée. Republier ajoute une version à la
              même publication.</li>
            <li>Pour aller vite : coche plusieurs recettes (Maj+clic pour une plage) et publie-les ou écarte-les d'un
              coup. Les raccourcis clavier sont listés sous « Raccourcis » (touche <kbd>?</kbd>).</li>
          </ol>
        </Panel>
      ) : (
        <div className="lots">
          <aside className="lot-side">
            <input ref={searchRef} placeholder="Chercher un titre ( / )" value={search} onChange={(e) => setSearch(e.target.value)} />
            <div className="seg wrap">
              {FILTERS.map((f) => (
                <button key={f.id} className={f.id === filter ? "on" : ""} onClick={() => setFilter(f.id)}>
                  {f.label} <span className="mono">{counts[f.id] ?? 0}</span>
                </button>
              ))}
            </div>
            {bulk ? (
              <div className="bulk">
                <span className="small">{bulk.label} {bulk.done + 1}/{bulk.total}…</span>
                <progress max={bulk.total} value={bulk.done} />
                <button className="btn" onClick={() => (stopRef.current = true)}>Arrêter</button>
              </div>
            ) : checked.size > 0 && (
              <div className="bulk">
                <span className="small"><b>{checked.size}</b> cochée(s)</span>
                <div className="row">
                  <button className="btn primary" onClick={bulkPublish} title="Maj+P">Publier</button>
                  <button className="btn danger" onClick={bulkDiscard} title="Maj+E">Écarter</button>
                  <button className="btn" onClick={bulkRestore}>Remettre à relire</button>
                  <button className="btn" onClick={() => setChecked(new Set())}>Décocher</button>
                </div>
              </div>
            )}
            {bulkErrors.length > 0 && (
              <ul className="problems bulk-errors">
                {bulkErrors.map((e) => <li key={e} className="error small">{e}</li>)}
              </ul>
            )}
            <label className="check small lot-all">
              <input type="checkbox" checked={allShownChecked} disabled={shown.length === 0}
                ref={(el) => { if (el) el.indeterminate = someShownChecked && !allShownChecked; }}
                onChange={checkAll} />
              Tout cocher ({shown.length} affichée(s)) <kbd>A</kbd>
            </label>
            <ul className="lot-list" ref={listRef}>
              {shown.map((e) => (
                <li key={e.name} data-name={e.name} className={checked.has(e.name) ? "checked" : ""}>
                  <input type="checkbox" checked={checked.has(e.name)} readOnly aria-label={`Cocher ${e.file.content.title}`}
                    onClick={(ev) => toggleCheck(e.name, ev.shiftKey)} />
                  <button className={e.name === selected ? "on" : ""} onClick={() => setSelected(e.name)}>
                    <span className="ellipsis">{e.file.content.title}</span>
                    <span className="lot-meta">
                      <span className="muted small">{e.file.source.category ?? "—"}</span>
                      <Badge tone={STATUS[e.file.status].tone}>{STATUS[e.file.status].label}</Badge>
                    </span>
                  </button>
                </li>
              ))}
              {shown.length === 0 && <li className="muted small pad">Rien ici.</li>}
            </ul>
          </aside>
          <div className="lot-main">
            {flash && <p className={`flash ${flash.tone}`} onClick={() => setFlash(null)}>{flash.text}</p>}
            {current
              ? <LotEditor key={`${current.name}|${current.file.published?.version_id ?? ""}`} dir={dir} entry={current}
                  actions={editorRef} onSave={save} onNext={next} onDone={say} />
              : <div />}
          </div>
        </div>
      )}
    </div>
  );
}

interface Form {
  title: string;
  description: string;
  servings: string;
  prep: string;
  cook: string;
  total: string;
  difficulty: string;
  cuisine: string;
  tags: string;
  diets: string[];
  ingredients: string;
  steps: string;
  notes: string;
}

const formOf = (c: PublicContent): Form => ({
  title: c.title,
  description: c.description ?? "",
  servings: c.servings?.toString() ?? "",
  prep: c.prep_time?.toString() ?? "",
  cook: c.cook_time?.toString() ?? "",
  total: c.total_time?.toString() ?? "",
  difficulty: c.difficulty ?? "",
  cuisine: c.cuisine ?? "",
  tags: c.tags.join(", "),
  diets: c.diet_flags,
  ingredients: ingredientsToText(c.ingredients),
  steps: stepsToText(c.steps),
  notes: c.notes ?? "",
});

const int = (s: string): number | null => (/^\s*\d+\s*$/.test(s) ? Number(s) : s.trim() ? NaN : null);

function contentOf(form: Form, base: PublicContent): PublicContent {
  return {
    ...base,
    title: form.title.trim(),
    description: form.description.trim() || null,
    servings: int(form.servings),
    prep_time: int(form.prep),
    cook_time: int(form.cook),
    total_time: int(form.total),
    difficulty: form.difficulty || null,
    cuisine: form.cuisine.trim() || null,
    tags: [...new Set(form.tags.split(",").map((t) => t.trim().toLowerCase()).filter(Boolean))],
    diet_flags: DIET_FLAGS.filter((f) => form.diets.includes(f)),
    ingredients: ingredientsFromText(form.ingredients),
    steps: stepsFromText(form.steps),
    notes: form.notes.trim() || null,
  };
}

/** Choix du plat : automatique (même nom, sinon nouveau), nouveau plat, ou un plat existant (son id). */
type FamilyChoice = "auto" | "new" | string;

function LotEditor({ dir, entry, actions, onSave, onNext, onDone }: {
  dir: FileSystemDirectoryHandle;
  entry: Entry;
  actions: React.RefObject<EditorActions | null>;
  onSave: (entry: Entry) => Promise<void>;
  onNext: () => void;
  onDone: (text: string) => void;
}) {
  const { file } = entry;
  const [form, setForm] = useState<Form>(() => formOf(file.content));
  const [image, setImage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ text: string; tone: "ok" | "error" } | null>(null);
  const [candidates, setCandidates] = useState<FamilyCandidate[] | null>(null);
  const [choice, setChoice] = useState<FamilyChoice>(() => file.family ? file.family.id ?? "new" : "auto");
  const [newTitle, setNewTitle] = useState(() => (file.family && !file.family.id ? file.family.title : file.content.title));

  useEffect(() => {
    let url: string | null = null;
    let alive = true;
    (async () => {
      try {
        const images = await dir.getDirectoryHandle("images");
        // L'outil écrit « images/<id>.jpg » (chemin depuis le dossier du lot) : on cherche dans images/.
        const name = (file.source.image ?? `${file.source.id}.jpg`).replace(/^images\//, "");
        const blob = await (await images.getFileHandle(name)).getFile();
        url = URL.createObjectURL(blob);
        if (alive) setImage(url);
      } catch { /* pas de photo */ }
    })();
    return () => {
      alive = false;
      if (url) URL.revokeObjectURL(url);
    };
  }, [dir, file.source.id, file.source.image]);

  const content = contentOf(form, file.content);
  const problems = [
    ...[["portions", form.servings], ["préparation", form.prep], ["cuisson", form.cook], ["total", form.total]]
      .filter(([, v]) => Number.isNaN(int(v))).map(([k]) => `${k} : un nombre entier`),
    // Un nombre illisible est signalé une fois (au-dessus), pas une seconde fois par checkContent.
    ...checkContent({
      ...content,
      servings: Number.isNaN(content.servings) ? null : content.servings,
      prep_time: Number.isNaN(content.prep_time) ? null : content.prep_time,
      cook_time: Number.isNaN(content.cook_time) ? null : content.cook_time,
      total_time: Number.isNaN(content.total_time) ? null : content.total_time,
    }),
  ];
  // Plat existant déjà retenu : proposé même avant une nouvelle recherche.
  const families: { id: string; title: string; similarity: number | null; variant_count: number | null }[] = [
    ...(file.family?.id && !candidates?.some((c) => c.id === file.family!.id)
      ? [{ id: file.family.id, title: file.family.title, similarity: null, variant_count: null }]
      : []),
    ...(candidates ?? []),
  ];
  const family: LotFamily | null = choice === "auto"
    ? null
    : choice === "new"
    ? { id: null, title: newTitle.trim() || content.title }
    : { id: choice, title: families.find((f) => f.id === choice)?.title ?? "" };
  const dirty = JSON.stringify(content) !== JSON.stringify(file.content) ||
    (!file.published && JSON.stringify(family) !== JSON.stringify(file.family ?? null));
  const set = (patch: Partial<Form>) => setForm((f) => ({ ...f, ...patch }));

  const run = async (action: () => Promise<string | null>) => {
    if (busy) return;
    setBusy(true);
    setMessage(null);
    try {
      const done = await action();
      if (done) setMessage({ text: done, tone: "ok" });
    } catch (e) {
      setMessage({ text: errorText(e), tone: "error" });
    } finally {
      setBusy(false);
    }
  };

  const edited = (): Entry => ({
    ...entry,
    file: { ...file, content, family: file.published ? file.family : family, status: file.status === "ECARTEE" ? "ECARTEE" : file.status === "PUBLIEE" ? "PUBLIEE" : "MODIFIEE" },
  });
  const save = () => run(async () => {
    if (!dirty) return null;
    if (problems.some((p) => p.includes("nombre entier"))) throw new Error("Corrige d'abord les nombres.");
    await onSave(edited());
    return "Enregistré dans le fichier.";
  });
  const setStatus = (status: LotStatus) => run(async () => {
    await onSave({ ...entry, file: { ...(dirty ? edited().file : file), status } });
    if (status === "ECARTEE") {
      onDone(`« ${content.title} » écartée.`);
      onNext();
    }
    return null;
  });
  const discard = () => {
    if (file.published) setMessage({ text: "Déjà publiée : elle ne peut plus être écartée ici.", tone: "error" });
    else if (file.status !== "ECARTEE") void setStatus("ECARTEE");
  };
  const restore = () => {
    if (file.status === "ECARTEE") void setStatus(file.published ? "PUBLIEE" : "A_RELIRE");
  };
  const findFamilies = () => run(async () => {
    const list = await api.communityCandidates(content.title);
    setCandidates(list);
    return list.length === 0 ? "Aucun plat proche : la recette créera un nouveau plat." : null;
  });
  const publish = () => run(async () => {
    if (problems.length > 0) throw new Error(`À corriger avant de publier : ${problems[0]}`);
    // La retouche est d'abord écrite dans le fichier : rien n'est perdu si la publication échoue.
    if (dirty) await onSave(edited());
    const published = await publishFile(file, content, file.published ? null : await familyFor(file, family, content.title));
    await onSave({ ...entry, file: published });
    onDone(`« ${content.title} » publiée${file.published ? " (nouvelle version)" : ""}.`);
    onNext();
    return null;
  });

  // Les raccourcis et les actions groupées passent par ici (fonctions du rendu courant).
  useEffect(() => {
    actions.current = {
      publish: () => void publish(),
      discard,
      restore,
      save: () => void save(),
      flush: async () => {
        if (dirty && !problems.some((p) => p.includes("nombre entier"))) await onSave(edited());
      },
    };
  });
  useEffect(() => () => {
    actions.current = null;
  }, [actions]);

  return (
    <div className="lot-editor">
      <section className="panel stack">
        <div className="row spread">
          <div className="badges">
            <Badge tone={STATUS[file.status].tone}>{STATUS[file.status].label}</Badge>
            <Badge>{file.source.category ?? "sans catégorie"}</Badge>
            <Badge tone={file.review.score < 0.9 ? "warn" : undefined}>relecture {file.review.score}</Badge>
            {file.published && <Badge tone="ok">{file.published.status} · {fmtDate(file.published.at)}</Badge>}
            {dirty && <Badge tone="info">retouches non enregistrées</Badge>}
          </div>
          <span className="muted small mono">{entry.name}</span>
        </div>
        <div className="lot-source">
          {image ? <img src={image} alt="" /> : <div className="lot-noimg muted small">pas de photo</div>}
          <div className="stack small">
            <div>Source : {file.source.url
              ? <a href={file.source.url} target="_blank" rel="noreferrer noopener">{file.source.title}</a>
              : file.source.title}{file.source.chef ? ` · ${file.source.chef}` : ""}</div>
            <div className="muted">La photo sert à comparer : elle n'est pas publiée.</div>
            {file.review.notes.length > 0 && (
              <ul className="notes">{file.review.notes.map((n) => <li key={n}>{n}</li>)}</ul>
            )}
          </div>
        </div>
      </section>

      <section className="panel stack">
        <label>Titre<input value={form.title} onChange={(e) => set({ title: e.target.value })} /></label>
        <label>Description<textarea rows={4} value={form.description} onChange={(e) => set({ description: e.target.value })} /></label>
        <div className="lot-grid">
          <label>Portions<input inputMode="numeric" value={form.servings} onChange={(e) => set({ servings: e.target.value })} /></label>
          <label>Préparation (min)<input inputMode="numeric" value={form.prep} onChange={(e) => set({ prep: e.target.value })} /></label>
          <label>Cuisson (min)<input inputMode="numeric" value={form.cook} onChange={(e) => set({ cook: e.target.value })} /></label>
          <label>Total (min)<input inputMode="numeric" value={form.total} onChange={(e) => set({ total: e.target.value })} /></label>
          <label>Difficulté
            <select value={form.difficulty} onChange={(e) => set({ difficulty: e.target.value })}>
              <option value="">—</option>
              {DIFFICULTIES.map((d) => <option key={d} value={d}>{DIFFICULTY_LABELS[d]}</option>)}
            </select>
          </label>
          <label>Cuisine<input value={form.cuisine} onChange={(e) => set({ cuisine: e.target.value })} /></label>
        </div>
        <label>Étiquettes (séparées par des virgules)<input value={form.tags} onChange={(e) => set({ tags: e.target.value })} /></label>
        <div className="row">
          {DIET_FLAGS.map((f) => (
            <label key={f} className="check">
              <input type="checkbox" checked={form.diets.includes(f)}
                onChange={(e) => set({ diets: e.target.checked ? [...form.diets, f] : form.diets.filter((x) => x !== f) })} />
              {DIET_LABELS[f]}
            </label>
          ))}
        </div>
        <label>Ingrédients : une ligne chacun, « ## Groupe » pour un groupe, « | note », « - sel » sans quantité, « {"{poignée}"} » unité libre
          <textarea className="mono" rows={Math.min(24, form.ingredients.split("\n").length + 2)} value={form.ingredients}
            spellCheck={false} onChange={(e) => set({ ingredients: e.target.value })} />
        </label>
        <label>Étapes : une ligne chacune, minuteur en fin de ligne « [10 min] », « [1 h 30] », « [45 s] »
          <textarea rows={Math.min(24, form.steps.split("\n").length * 2 + 2)} value={form.steps}
            onChange={(e) => set({ steps: e.target.value })} />
        </label>
        <label>Notes de la recette : conseils, variantes, conservation (hors des étapes)
          <textarea rows={4} maxLength={4000} value={form.notes} onChange={(e) => set({ notes: e.target.value })} />
        </label>
        <div className="muted small">{content.ingredients.length} ingrédient(s) · {content.steps.length} étape(s)
          {content.steps.some((s) => s.timer_seconds) ? ` · ${content.steps.filter((s) => s.timer_seconds).length} minuteur(s)` : ""}</div>
      </section>

      {file.published === null && (
        <section className="panel stack">
          <div className="row spread">
            <h2>Plat</h2>
            <button className="btn" disabled={busy} onClick={findFamilies}>Chercher les plats proches</button>
          </div>
          <p className="muted small">Une recette se range sous un plat (par exemple « Crêpes »). « Automatique » la range
            sous un plat existant du même nom (ou très proche), sinon crée un nouveau plat : c'est aussi ce que fait la
            publication groupée.</p>
          <label className="check">
            <input type="radio" name="family" checked={choice === "auto"} onChange={() => setChoice("auto")} />
            Automatique
          </label>
          {families.map((c) => (
            <label key={c.id} className="check">
              <input type="radio" name="family" checked={choice === c.id} onChange={() => setChoice(c.id)} />
              {c.title} {c.similarity !== null && (
                <span className="muted mono">{Math.round(c.similarity * 100)} % · {c.variant_count} version(s)</span>
              )}
            </label>
          ))}
          <label className="check">
            <input type="radio" name="family" checked={choice === "new"} onChange={() => setChoice("new")} />
            Nouveau plat :
            <input className="inline" value={newTitle} disabled={choice !== "new"}
              onChange={(e) => setNewTitle(e.target.value)} />
          </label>
        </section>
      )}

      <section className="panel stack lot-actions">
        {problems.length > 0 && (
          <ul className="problems">{problems.map((p) => <li key={p} className="error small">{p}</li>)}</ul>
        )}
        {message && <p className={message.tone === "error" ? "error" : "ok-text"}>{message.text}</p>}
        <div className="row">
          <button className="btn primary" disabled={busy || problems.length > 0} onClick={publish} title="P ou Ctrl+Entrée">
            {file.published ? "Publier une nouvelle version" : "Publier"} <kbd>P</kbd>
          </button>
          <button className="btn" disabled={busy || !dirty} onClick={save} title="Ctrl+S">Enregistrer</button>
          <button className="btn" disabled={busy || !dirty} onClick={() => setForm(formOf(file.content))}>Annuler les retouches</button>
          {file.status === "ECARTEE"
            ? <button className="btn" disabled={busy} onClick={restore} title="R">Remettre à relire <kbd>R</kbd></button>
            : file.published === null && <button className="btn danger" disabled={busy} onClick={discard} title="E">Écarter <kbd>E</kbd></button>}
          <button className="btn" disabled={busy} onClick={onNext} title="N">Suivante <kbd>N</kbd></button>
        </div>
      </section>
    </div>
  );
}
