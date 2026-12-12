// Lots à relire (tâche P12) : un dossier du PC (tools/communaute-lot) contient une recette reformulée
// par fichier (recettes/<id>.json) et la photo de la source pour référence (images/<id>.jpg, jamais
// publiée). On l'ouvre avec l'API d'accès aux fichiers du navigateur (Chrome ou Edge) : la console lit,
// enregistre les retouches dans le fichier, puis publie une recette à la fois par la fonction « admin ».
// Rien ne quitte le PC tant qu'on n'a pas cliqué « Publier ».
import { useEffect, useMemo, useState } from "react";
import {
  checkContent, DIET_FLAGS, DIFFICULTIES, ingredientsFromText, ingredientsToText, type LotFile, type LotStatus,
  type PublicContent, sourceKey, stepsFromText, stepsToText,
} from "@shared/lot.ts";
import { api, errorText, type FamilyCandidate } from "../api.ts";
import { Badge, fmtDate, Panel } from "../ui.tsx";

interface Entry {
  name: string;
  file: LotFile;
}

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

async function readEntries(dir: FileSystemDirectoryHandle): Promise<Entry[]> {
  const recipes = await dir.getDirectoryHandle("recettes");
  const entries: Entry[] = [];
  const handles = (recipes as unknown as { values(): AsyncIterable<FileSystemHandle> }).values();
  for await (const handle of handles) {
    if (handle.kind !== "file" || !handle.name.endsWith(".json")) continue;
    try {
      const file = JSON.parse(await (await (handle as FileSystemFileHandle).getFile()).text()) as LotFile;
      if (file.format === "mijote-lot/1") entries.push({ name: handle.name, file });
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

export function Lots() {
  const [dir, setDir] = useState<FileSystemDirectoryHandle | null>(null);
  const [entries, setEntries] = useState<Entry[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [filter, setFilter] = useState<LotStatus | "TOUT">("A_RELIRE");
  const [search, setSearch] = useState("");
  const [selected, setSelected] = useState<string | null>(null);

  const open = async () => {
    setError(null);
    try {
      const handle = await picker()!({ id: "mijote-lot", mode: "readwrite" });
      const list = await readEntries(handle);
      if (list.length === 0) throw new Error("Aucune recette : choisis le dossier du lot (celui qui contient « recettes »).");
      setDir(handle);
      setEntries(list);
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

  const save = async (entry: Entry) => {
    await writeEntry(dir!, entry);
    setEntries((list) => list.map((e) => (e.name === entry.name ? entry : e)));
  };
  /** Recette suivante encore à traiter (dans la liste affichée). */
  const next = () => {
    const i = shown.findIndex((e) => e.name === selected);
    const after = [...shown.slice(i + 1), ...shown.slice(0, Math.max(0, i))]
      .find((e) => e.file.status === "A_RELIRE" || e.file.status === "MODIFIEE");
    if (after) setSelected(after.name);
  };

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
          <button className={`btn${dir ? "" : " primary"}`} onClick={open}>{dir ? "Ouvrir un autre lot" : "Ouvrir le dossier du lot"}</button>
        </div>
      </div>
      {error && <p className="error">{error}</p>}
      {!dir ? (
        <Panel title="Comment ça marche">
          <ol className="help">
            <li>Le lot est un dossier du PC préparé par <code>tools/communaute-lot</code> : <code>recettes/</code> (une recette
              par fichier) et <code>images/</code> (photo de la source, pour comparer : elle n'est jamais publiée).</li>
            <li>Ouvre ce dossier : le navigateur demande l'autorisation de le lire et d'y écrire.</li>
            <li>Relis chaque recette, retouche-la si besoin (« Enregistrer » écrit dans le fichier), puis « Publier » :
              elle part dans la Communauté sous ton compte, vérifiée. Republier ajoute une version à la même publication.</li>
          </ol>
        </Panel>
      ) : (
        <div className="lots">
          <aside className="lot-side">
            <input placeholder="Chercher un titre" value={search} onChange={(e) => setSearch(e.target.value)} />
            <div className="seg wrap">
              {FILTERS.map((f) => (
                <button key={f.id} className={f.id === filter ? "on" : ""} onClick={() => setFilter(f.id)}>
                  {f.label} <span className="mono">{counts[f.id] ?? 0}</span>
                </button>
              ))}
            </div>
            <ul className="lot-list">
              {shown.map((e) => (
                <li key={e.name}>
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
          {current ? <LotEditor key={current.name} dir={dir} entry={current} onSave={save} onNext={next} /> : <div />}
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
  };
}

function LotEditor({ dir, entry, onSave, onNext }: {
  dir: FileSystemDirectoryHandle;
  entry: Entry;
  onSave: (entry: Entry) => Promise<void>;
  onNext: () => void;
}) {
  const { file } = entry;
  const [form, setForm] = useState<Form>(() => formOf(file.content));
  const [image, setImage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ text: string; tone: "ok" | "error" } | null>(null);
  const [candidates, setCandidates] = useState<FamilyCandidate[] | null>(null);
  const [familyId, setFamilyId] = useState<string | null>(null);
  const [familyTitle, setFamilyTitle] = useState(file.content.title);

  useEffect(() => {
    let url: string | null = null;
    let alive = true;
    (async () => {
      try {
        const images = await dir.getDirectoryHandle("images");
        const blob = await (await images.getFileHandle(file.source.image ?? `${file.source.id}.jpg`)).getFile();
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
  const dirty = JSON.stringify(content) !== JSON.stringify(file.content);
  const set = (patch: Partial<Form>) => setForm((f) => ({ ...f, ...patch }));

  const run = async (action: () => Promise<string | null>) => {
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

  const save = () => run(async () => {
    await onSave({ ...entry, file: { ...file, content, status: file.status === "ECARTEE" ? "ECARTEE" : "MODIFIEE" } });
    return "Enregistré dans le fichier.";
  });
  const setStatus = (status: LotStatus) => run(async () => {
    await onSave({ ...entry, file: { ...file, content: dirty ? content : file.content, status } });
    if (status === "ECARTEE") onNext();
    return null;
  });
  const findFamilies = () => run(async () => {
    const list = await api.communityCandidates(content.title);
    setCandidates(list);
    return list.length === 0 ? "Aucun plat proche : la recette créera un nouveau plat." : null;
  });
  const publish = () => run(async () => {
    const again = file.published !== null;
    if (!window.confirm(again
      ? `Publier une nouvelle version de « ${content.title} » ? Elle remplace la version actuelle dans la Communauté.`
      : `Publier « ${content.title} » dans la Communauté, sous ton compte ? Elle sera visible par tous.`)) return null;
    // La retouche est d'abord écrite dans le fichier : rien n'est perdu si la publication échoue.
    if (dirty) await onSave({ ...entry, file: { ...file, content, status: "MODIFIEE" } });
    const res = await api.communityImport({
      source_key: sourceKey(file),
      family_id: again ? null : familyId,
      family_title: again ? null : (familyId ? null : familyTitle.trim() || null),
      ai_score: file.review.score,
      content,
    });
    await onSave({ ...entry, file: { ...file, content: res.content, status: "PUBLIEE",
      published: { variant_id: res.variant_id, version_id: res.version_id, status: res.status, at: new Date().toISOString() } } });
    onNext();
    return null;
  });

  return (
    <div className="lot-editor">
      <section className="panel stack">
        <div className="row spread">
          <div className="badges">
            <Badge tone={STATUS[file.status].tone}>{STATUS[file.status].label}</Badge>
            <Badge>{file.source.category ?? "sans catégorie"}</Badge>
            <Badge tone={file.review.score < 0.9 ? "warn" : undefined}>relecture {file.review.score}</Badge>
            {file.published && <Badge tone="ok">{file.published.status} · {fmtDate(file.published.at)}</Badge>}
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
        <div className="muted small">{content.ingredients.length} ingrédient(s) · {content.steps.length} étape(s)
          {content.steps.some((s) => s.timer_seconds) ? ` · ${content.steps.filter((s) => s.timer_seconds).length} minuteur(s)` : ""}</div>
      </section>

      {file.published === null && (
        <section className="panel stack">
          <div className="row spread">
            <h2>Plat</h2>
            <button className="btn" disabled={busy} onClick={findFamilies}>Chercher les plats proches</button>
          </div>
          <p className="muted small">Une recette se range sous un plat (par exemple « Crêpes »). Choisis un plat existant
            s'il s'agit du même, sinon un nouveau plat est créé.</p>
          {candidates?.map((c) => (
            <label key={c.id} className="check">
              <input type="radio" name="family" checked={familyId === c.id} onChange={() => setFamilyId(c.id)} />
              {c.title} <span className="muted mono">{Math.round(c.similarity * 100)} % · {c.variant_count} version(s)</span>
            </label>
          ))}
          <label className="check">
            <input type="radio" name="family" checked={familyId === null} onChange={() => setFamilyId(null)} />
            Nouveau plat :
            <input className="inline" value={familyTitle} disabled={familyId !== null}
              onChange={(e) => setFamilyTitle(e.target.value)} />
          </label>
        </section>
      )}

      <section className="panel stack lot-actions">
        {problems.length > 0 && (
          <ul className="problems">{problems.map((p) => <li key={p} className="error small">{p}</li>)}</ul>
        )}
        {message && <p className={message.tone === "error" ? "error" : "ok-text"}>{message.text}</p>}
        <div className="row">
          <button className="btn primary" disabled={busy || problems.length > 0} onClick={publish}>
            {file.published ? "Publier une nouvelle version" : "Publier"}
          </button>
          <button className="btn" disabled={busy || !dirty} onClick={save}>Enregistrer</button>
          <button className="btn" disabled={busy || !dirty} onClick={() => setForm(formOf(file.content))}>Annuler les retouches</button>
          {file.status === "ECARTEE"
            ? <button className="btn" disabled={busy} onClick={() => setStatus(file.published ? "PUBLIEE" : "A_RELIRE")}>Remettre à relire</button>
            : file.published === null && <button className="btn danger" disabled={busy} onClick={() => setStatus("ECARTEE")}>Écarter</button>}
          <button className="btn" disabled={busy} onClick={onNext}>Suivante</button>
        </div>
      </section>
    </div>
  );
}
