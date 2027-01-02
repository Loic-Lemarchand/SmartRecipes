// Écran « Importer une recette » (W10), comme l'application : lien, texte, photos, vidéo, fichier.
// Le lien, le texte, les photos d'une même recette et la vidéo ouvrent l'éditeur pré-rempli pour
// vérifier avant d'enregistrer. « Une recette par photo » et le fichier enregistrent directement.
// Plusieurs recettes dans la source : un menu (cuissons.tsx) demande lesquelles importer.
import { useMemo, useState, type FormEvent } from "react";
import { Link, useNavigate } from "react-router-dom";
import { ArchiveError, fingerprint, readArchive, type SharedRecipe } from "@shared/archive.ts";
import { foreignText, readForeign } from "@shared/foreign.ts";
import { tagsByFrequency } from "@shared/library.ts";
import { joinTexts } from "@shared/several.ts";
import type { ParsedRecipe } from "./data.ts";
import {
  imagePart, importError, type ImportError, type ImagePart, MAX_IMAGES, readImages, readText, readUrl, saveShared, sentText,
  TEXT_MAX, TEXT_MIN, VIDEO_FRAMES, videoFrames,
} from "./importing.ts";
import { CuissonList, useCuissons } from "./cuissons.tsx";
import { fromParsed } from "./RecipeEdit.tsx";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { useShared } from "./ui.tsx";

type Tab = "link" | "text" | "photos" | "video" | "file";
const TABS: Tab[] = ["link", "text", "photos", "video", "file"];

interface Saved {
  id: string;
  title: string;
}

export function RecipeImport() {
  const { t } = useText();
  const [tab, setTab] = useState<Tab>("link");
  return (
    <div className="import">
      <p><Link to="/app/recipes">← {t("nav.recipes")}</Link></p>
      <h1>{t("import.title")}</h1>
      <CuissonList />
      <div className="segmented" role="tablist" aria-label={t("import.title")}>
        {TABS.map((x) => (
          <button key={x} type="button" role="tab" aria-selected={tab === x} className={tab === x ? "on" : undefined}
            onClick={() => setTab(x)}>{t(`import.tab.${x}`)}</button>
        ))}
      </div>
      <div role="tabpanel">
        {tab === "link" && <LinkImport />}
        {tab === "text" && <TextImport />}
        {tab === "photos" && <PhotoImport />}
        {tab === "video" && <VideoImport />}
        {tab === "file" && <FileImport />}
      </div>
    </div>
  );
}

/**
 * Ouvre l'éditeur avec la recette lue, pour vérifier avant d'enregistrer. `localSource` : texte
 * analysé sans IA, gardé pour « Améliorer avec l'IA ».
 */
function useReview() {
  const navigate = useNavigate();
  const { lang } = useText();
  return (parsed: ParsedRecipe, localSource?: string) =>
    navigate("/app/recipes/new", { state: { imported: fromParsed(parsed, lang), localSource } });
}

function useKnownTags(): string[] {
  const { recipes } = useShared();
  return useMemo(() => (recipes.status === "ready" ? tagsByFrequency(recipes.data.map((r) => r.tags)) : []), [recipes]);
}

function ErrorLine({ error }: { error: ImportError | null }) {
  const { t } = useText();
  if (!error) return null;
  return <p className="error" role="alert">{t(error === "invalidUrl" ? "import.invalidUrl" : `import.err.${error}`)}</p>;
}

// ---------------------------------------------------------------------------------------------

function LinkImport() {
  const { t, lang } = useText();
  const { db } = useSession();
  const cuissons = useCuissons();
  const review = useReview();
  const [url, setUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ImportError | null>(null);
  const [started, setStarted] = useState(0);
  const valid = () => {
    const ok = /^https?:\/\/\S+\.\S+/i.test(url.trim());
    if (!ok) setError("invalidUrl");
    return ok;
  };
  const background = () => {
    if (!valid()) return;
    cuissons.start("LINK", url.trim());
    setUrl("");
    setError(null);
    setStarted((n) => n + 1);
  };
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const address = url.trim();
    if (!valid()) return;
    setBusy(true);
    setError(null);
    try {
      const reading = await readUrl(db, address, lang);
      if (reading.kind === "one") return review(reading.recipe);
      cuissons.offer("LINK", address, reading.choices);
      setUrl("");
      setStarted(0);
      setBusy(false);
    } catch (failure) {
      setError(importError(failure));
      setBusy(false);
    }
  };
  return (
    <form className="form" onSubmit={submit} noValidate>
      <p className="lead">{t("import.lead")}</p>
      <label>
        {t("import.url")}
        <input type="url" inputMode="url" placeholder="https://" value={url} onChange={(e) => setUrl(e.target.value)} />
      </label>
      <ErrorLine error={error} />
      <Started count={started} />
      <div className="btn-row">
        <button className="btn primary" type="submit" disabled={busy}>{t(busy ? "import.busy" : "import.submit")}</button>
        <button className="btn ghost" type="button" disabled={busy} onClick={background}>{t("import.background")}</button>
      </div>
      <p className="muted small">{t("import.backgroundDetail")}</p>
    </form>
  );
}

function TextImport() {
  const { t, lang } = useText();
  const { db } = useSession();
  const cuissons = useCuissons();
  const review = useReview();
  const known = useKnownTags();
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ImportError | null>(null);
  const [started, setStarted] = useState(0);
  const tooShort = text.trim().length < TEXT_MIN;
  const background = () => {
    if (tooShort) return;
    cuissons.start("TEXT", sentText(text));
    setText("");
    setError(null);
    setStarted((n) => n + 1);
  };
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (tooShort) return;
    setBusy(true);
    setError(null);
    try {
      const reading = await readText(db, text, lang, known);
      if (reading.kind === "one") return review(reading.recipe, reading.local ? text.trim() : undefined);
      cuissons.offer("TEXT", sentText(text), reading.choices);
      setText("");
      setStarted(0);
      setBusy(false);
    } catch (failure) {
      setError(importError(failure));
      setBusy(false);
    }
  };
  return (
    <form className="form" onSubmit={submit} noValidate>
      <p className="lead">{t("import.textLead")}</p>
      <label>
        {t("import.textLabel")}
        <textarea rows={12} value={text} maxLength={TEXT_MAX} onChange={(e) => setText(e.target.value)} placeholder={t("import.textPlaceholder")} />
      </label>
      <ErrorLine error={error} />
      <Started count={started} />
      <div className="btn-row">
        <button className="btn primary" type="submit" disabled={busy || tooShort}>{t(busy ? "import.reading" : "import.analyze")}</button>
        <button className="btn ghost" type="button" disabled={busy || tooShort} onClick={background}>{t("import.background")}</button>
        <Link className="btn ghost" to="/app/recipes/new">{t("import.typeInstead")}</Link>
      </div>
      <p className="muted small">{t("import.backgroundDetail")}</p>
    </form>
  );
}

// ---------------------------------------------------------------------------------------------
// Photos

interface Picked {
  key: string;
  file: File;
  preview: string;
}

function PhotoImport() {
  const { t, tn, lang } = useText();
  const { db } = useSession();
  const cuissons = useCuissons();
  const review = useReview();
  const known = useKnownTags();
  const [picked, setPicked] = useState<Picked[]>([]);
  const [onePerPhoto, setOnePerPhoto] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<ImportError | "unreadable" | null>(null);
  const [started, setStarted] = useState(0);

  const add = (files: FileList | null) => {
    if (!files) return;
    const next = [...picked];
    for (const file of Array.from(files)) {
      if (!file.type.startsWith("image/") || next.length >= MAX_IMAGES) continue;
      next.push({ key: crypto.randomUUID(), file, preview: URL.createObjectURL(file) });
    }
    setPicked(next);
  };
  const remove = (key: string) => {
    const gone = picked.find((p) => p.key === key);
    if (gone) URL.revokeObjectURL(gone.preview);
    setPicked(picked.filter((p) => p.key !== key));
  };

  const clear = () => {
    picked.forEach((p) => URL.revokeObjectURL(p.preview));
    setPicked([]);
  };

  const parts = async (files: File[]): Promise<ImagePart[] | null> => {
    try {
      return await Promise.all(files.map(imagePart));
    } catch {
      setError("unreadable");
      return null;
    }
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!picked.length) return;
    setError(null);
    setStarted(0);
    if (!onePerPhoto) {
      setBusy(t("import.reading"));
      const images = await parts(picked.map((p) => p.file));
      if (!images) return setBusy(null);
      try {
        const reading = await readImages(db, images, lang, known);
        if (reading.kind === "one") return review(reading.recipe);
        cuissons.offer("IMAGES", "", reading.choices, images);
        clear();
      } catch (failure) {
        setError(importError(failure));
      }
      setBusy(null);
      return;
    }
    // Une recette par photo : une cuisson par photo, enregistrée directement (comme l'application).
    setBusy(t("import.reading"));
    let missed = 0;
    for (const p of picked) {
      const images = await parts([p.file]);
      if (images) cuissons.start("IMAGES", "", images);
      else missed++;
    }
    setBusy(null);
    if (missed) setError("unreadable");
    setStarted(picked.length - missed);
    clear();
  };

  return (
    <form className="form" onSubmit={submit} noValidate>
      <p className="lead">{t("import.photosLead")}</p>
      {picked.length > 0 && (
        <ul className="thumbs">
          {picked.map((p, i) => (
            <li key={p.key}>
              <img src={p.preview} alt={t("import.photoN", { n: i + 1 })} />
              <button type="button" className="icon" aria-label={t("import.removePhoto", { n: i + 1 })} onClick={() => remove(p.key)}>×</button>
            </li>
          ))}
        </ul>
      )}
      {picked.length < MAX_IMAGES && (
        <label className="btn ghost file-pick">
          📷 {t(picked.length ? "import.addPhotos" : "import.choosePhotos")}
          <input type="file" accept="image/*" multiple onChange={(e) => {
            add(e.target.files);
            e.target.value = "";
          }} />
        </label>
      )}
      <p className="muted small">{t("import.photosMax", { n: MAX_IMAGES })}</p>
      {picked.length > 1 && (
        <label className="check">
          <input type="checkbox" checked={onePerPhoto} onChange={(e) => setOnePerPhoto(e.target.checked)} />
          <span>{t("import.onePerPhoto")}<br /><span className="muted small">{t("import.onePerPhotoDetail")}</span></span>
        </label>
      )}
      {error === "unreadable" ? <p className="error" role="alert">{t("import.unreadable")}</p> : <ErrorLine error={error} />}
      {busy && <p className="muted" role="status">{busy}</p>}
      <Started count={started} />
      <button className="btn primary" type="submit" disabled={!!busy || picked.length === 0}>
        {onePerPhoto && picked.length > 1 ? tn("import.analyzeEach", picked.length) : t("import.analyze")}
      </button>
    </form>
  );
}

/** Imports lancés en cuisson : la liste en tête de l'écran les suit. */
function Started({ count }: { count: number }) {
  const { t, tn } = useText();
  if (!count) return null;
  return (
    <p className="notice small" role="status">
      {tn("import.started", count)} <Link to="/app/recipes">{t("import.startedLibrary")}</Link>
    </p>
  );
}

function Results({ saved, failed }: { saved: Saved[]; failed: number }) {
  const { t, tn } = useText();
  if (!saved.length && !failed) return null;
  return (
    <div className="card import-results" role="status">
      {saved.length > 0 && <p><strong>{tn("import.saved", saved.length)}</strong></p>}
      <ul>
        {saved.map((s) => <li key={s.id}><Link to={`/app/recipes/${s.id}`}>{s.title}</Link></li>)}
      </ul>
      {failed > 0 && <p className="notice small">{tn("import.failedCount", failed)}</p>}
      {saved.length > 0 && <p className="muted small">{t("import.savedHint")}</p>}
    </div>
  );
}

// ---------------------------------------------------------------------------------------------
// Vidéo

function VideoImport() {
  const { t, lang } = useText();
  const { db } = useSession();
  const cuissons = useCuissons();
  const review = useReview();
  const known = useKnownTags();
  const [file, setFile] = useState<File | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<ImportError | "unreadableVideo" | null>(null);
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!file) return;
    setError(null);
    setBusy(t("import.extracting"));
    let frames: ImagePart[];
    try {
      frames = await videoFrames(file);
    } catch {
      setError("unreadableVideo");
      setBusy(null);
      return;
    }
    setBusy(t("import.reading"));
    try {
      const reading = await readImages(db, frames, lang, known);
      if (reading.kind === "one") return review(reading.recipe);
      cuissons.offer("IMAGES", "", reading.choices, frames);
      setFile(null);
    } catch (failure) {
      setError(importError(failure));
    }
    setBusy(null);
  };
  return (
    <form className="form" onSubmit={submit} noValidate>
      <p className="lead">{t("import.videoLead")}</p>
      <label className="btn ghost file-pick">
        🎬 {file ? file.name : t("import.chooseVideo")}
        <input type="file" accept="video/*" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
      </label>
      <p className="muted small">{t("import.videoDetail", { n: VIDEO_FRAMES })}</p>
      {error === "unreadableVideo" ? <p className="error" role="alert">{t("import.unreadableVideo")}</p> : <ErrorLine error={error} />}
      {busy && <p className="muted" role="status">{busy}</p>}
      <button className="btn primary" type="submit" disabled={!!busy || !file}>{t("import.analyze")}</button>
    </form>
  );
}

// ---------------------------------------------------------------------------------------------
// Fichier .smartrecipes

interface Row {
  index: number;
  shared: SharedRecipe;
  duplicate: boolean;
}

function FileImport() {
  const { t, tn } = useText();
  const { db, user } = useSession();
  const { recipes, reloadRecipes } = useShared();
  const cuissons = useCuissons();
  const [started, setStarted] = useState(0);
  const [rows, setRows] = useState<Row[] | null>(null);
  const [checked, setChecked] = useState<Set<number>>(new Set());
  const [problem, setProblem] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [saved, setSaved] = useState<Saved[]>([]);
  const [failed, setFailed] = useState(0);
  const [photoFailures, setPhotoFailures] = useState(0);

  const open = async (file: File | undefined) => {
    if (!file) return;
    setProblem(null);
    setSaved([]);
    setFailed(0);
    setStarted(0);
    const bytes = new Uint8Array(await file.arrayBuffer());
    try {
      const list = await readArchive(bytes);
      const existing = new Set(
        recipes.status === "ready" ? recipes.data.map((r) => fingerprint(r.title, r.ingredientNames)) : [],
      );
      const next = list.map((shared, index) => ({
        index, shared,
        duplicate: existing.has(fingerprint(shared.recipe.title, shared.recipe.ingredients.map((i) => i.name))),
      }));
      setRows(next);
      setChecked(new Set(next.filter((r) => !r.duplicate).map((r) => r.index)));
    } catch (e) {
      setRows(null);
      // Pas un fichier Faitout : export d'une autre application (Paprika, tableur CSV) ? Menu pour
      // choisir, puis une cuisson par recette, comme dans l'application. Trop gros : tout part en cuisson.
      if (e instanceof ArchiveError && e.problem === "NOT_RECIPES") {
        const foreign = await readForeign(bytes).catch(() => []);
        const texts = foreign.map((r) => ({ title: r.title, text: foreignText(r) }));
        const joined = joinTexts(texts);
        if (texts.length > 1 && joined.text.length <= TEXT_MAX) {
          cuissons.offer("FILE", joined.text, joined.choices);
          return;
        }
        if (texts.length) {
          texts.forEach((r) => cuissons.start("FILE", r.text));
          setStarted(texts.length);
          return;
        }
      }
      setProblem(e instanceof ArchiveError ? e.problem : "UNREADABLE");
    }
  };

  const toggle = (index: number) => {
    const next = new Set(checked);
    if (next.has(index)) next.delete(index);
    else next.add(index);
    setChecked(next);
  };

  const importChecked = async () => {
    if (!rows) return;
    const chosen = rows.filter((r) => checked.has(r.index));
    const done: Saved[] = [];
    let missed = 0;
    let noPhoto = 0;
    for (let i = 0; i < chosen.length; i++) {
      setBusy(t("import.savingOf", { n: i + 1, count: chosen.length }));
      try {
        const result = await saveShared(db, user.id, chosen[i].shared, t("edit.untitled"));
        done.push({ id: result.id, title: chosen[i].shared.recipe.title || t("edit.untitled") });
        if (result.photoFailed) noPhoto++;
      } catch {
        missed++;
      }
    }
    setBusy(null);
    setSaved(done);
    setFailed(missed);
    setPhotoFailures(noPhoto);
    setRows(null);
    if (done.length) reloadRecipes();
  };

  const duplicates = rows?.filter((r) => r.duplicate).length ?? 0;
  return (
    <div className="form">
      <p className="lead">{t("import.fileLead")}</p>
      <label className="btn ghost file-pick">
        📄 {t("import.chooseFile")}
        <input type="file" accept=".smartrecipes,.paprikarecipes,.paprikarecipe,.csv,application/zip,text/csv" onChange={(e) => {
          void open(e.target.files?.[0]);
          e.target.value = "";
        }} />
      </label>
      {problem && <p className="error" role="alert">{t(`import.file.${problem as "NOT_RECIPES"}`)}</p>}
      {rows && (
        <div className="card file-rows">
          <p>
            <strong>{tn("import.fileCount", rows.length)}</strong>
            {duplicates > 0 && <span className="muted small"> {tn("import.fileDuplicates", duplicates)}</span>}
          </p>
          <ul className="checklist">
            {rows.map((r) => (
              <li key={r.index}>
                <label className="check">
                  <input type="checkbox" checked={checked.has(r.index)} onChange={() => toggle(r.index)} />
                  <span>
                    {r.shared.recipe.title || t("edit.untitled")}
                    {r.duplicate && <span className="muted small"> · {t("import.alreadyThere")}</span>}
                  </span>
                </label>
              </li>
            ))}
          </ul>
          <button className="btn primary" type="button" disabled={!!busy || checked.size === 0} onClick={importChecked}>
            {tn("import.importN", checked.size)}
          </button>
        </div>
      )}
      {busy && <p className="muted" role="status">{busy}</p>}
      <Started count={started} />
      <Results saved={saved} failed={failed} />
      {photoFailures > 0 && <p className="notice small">{tn("import.photoFailed", photoFailures)}</p>}
    </div>
  );
}
