// Famille et groupes (W16), comme l'application : créer sa famille ou un groupe, rejoindre avec un
// code, membres (le responsable peut retirer quelqu'un), code et lien d'invitation, renommer,
// quitter (famille : garder une copie ou repartir à vide), recettes d'un groupe (partager,
// retirer, ouvrir celle d'un autre membre).
import { useEffect, useState, type FormEvent } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import { displayInvitationCode, normalizeInvitationCode } from "@shared/invitation.ts";
import { siteUrl } from "@shared/supabase.ts";
import { inviteCode, listHouseholds, type Household } from "./data.ts";
import {
  createHousehold, type GroupRecipe, groupRecipes, HouseholdFailure, type HouseholdKind, joinHousehold, leave, removeMember,
  renameHousehold, shareToGroup, unshareFromGroup,
} from "./householdData.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loaded, Loading, minutes, Modal, RecipePicker, Toast, type ToastMessage, useLoad, useShared } from "./ui.tsx";

const NAME_MAX = 40; // households.name : 1 à 40 caractères
type T = ReturnType<typeof useText>["t"];

function failure(e: unknown, t: T): string {
  return t(`household.err.${e instanceof HouseholdFailure ? e.error : "UNKNOWN"}`);
}

export function Family() {
  const { t } = useText();
  const { db, user } = useSession();
  const { reloadRecipes } = useShared();
  const [load, retry] = useLoad(() => listHouseholds(db, user.id), [db, user.id]);
  const [toast, setToast] = useState<ToastMessage | null>(null);
  const changed = (text?: string) => {
    if (text) setToast({ text });
    retry();
    // La famille partage liste et planning : les recettes et préférences visibles peuvent changer.
    reloadRecipes();
  };
  return (
    <>
      <h1>{t("family.title")}</h1>
      <p className="muted">{t("household.intro")}</p>
      <Loaded load={load} retry={retry}>
        {(all) => {
          const family = all.find((h) => h.kind === "FAMILY");
          const groups = all.filter((h) => h.kind === "GROUP");
          return (
            <div className="stack">
              <h2 className="section-title">{t("household.familySection")}</h2>
              {family
                ? <Circle household={family} onChanged={changed} />
                : <CreateCard kind="FAMILY" onCreated={changed} />}
              <h2 className="section-title">{t("household.groupsSection")}</h2>
              {groups.map((g) => <Circle key={g.id} household={g} onChanged={changed} />)}
              <CreateCard kind="GROUP" onCreated={changed} />
              <JoinCard onJoined={changed} />
            </div>
          );
        }}
      </Loaded>
      <Toast message={toast} onDone={() => setToast(null)} />
    </>
  );
}

function CreateCard({ kind, onCreated }: { kind: HouseholdKind; onCreated: (text: string) => void }) {
  const { t } = useText();
  const { db } = useSession();
  const [name, setName] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const family = kind === "FAMILY";

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await createHousehold(db, kind, name.trim() || t(family ? "household.familyDefault" : "household.groupDefault"));
      setName("");
      onCreated(t(family ? "household.familyCreated" : "household.groupCreated"));
    } catch (failed) {
      setError(failure(failed, t));
    }
    setBusy(false);
  };

  return (
    <section className={family ? "card" : "card subtle"}>
      {family && <p>{t("household.familyNone")}</p>}
      <form className="inline-form tight-top" onSubmit={submit}>
        <input aria-label={t("household.name")} placeholder={t(family ? "household.familyDefault" : "household.groupDefault")}
          value={name} maxLength={NAME_MAX} onChange={(e) => setName(e.target.value)} />
        <button className={family ? "btn primary small" : "btn small"} type="submit" disabled={busy}>
          {t(family ? "household.familyCreate" : "household.groupCreate")}
        </button>
      </form>
      {error && <p className="error" role="alert">{error}</p>}
    </section>
  );
}

function JoinCard({ onJoined }: { onJoined: (text: string) => void }) {
  const { t } = useText();
  const { db } = useSession();
  const [params, setParams] = useSearchParams();
  const [code, setCode] = useState(() => {
    const fromLink = normalizeInvitationCode(params.get("code") ?? "");
    return fromLink ? displayInvitationCode(fromLink) : "";
  });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const result = await joinHousehold(db, code);
      if (result.joined) {
        setCode("");
        if (params.has("code")) setParams({}, { replace: true });
        onJoined(t(result.kind === "FAMILY" ? "household.joinedFamily" : "household.joinedGroup"));
      } else setError(t(`household.refused.${result.reason}`));
    } catch (failed) {
      setError(failure(failed, t));
    }
    setBusy(false);
  };

  return (
    <section className="card subtle" id="join">
      <h3>{t("household.join")}</h3>
      <p className="muted small">{t("household.joinDetail")}</p>
      <form className="inline-form tight-top" onSubmit={submit}>
        <input aria-label={t("household.code")} placeholder="ABCD-EFGH" value={code} maxLength={12} autoCapitalize="characters"
          onChange={(e) => setCode(e.target.value.toUpperCase())} />
        <button className="btn primary small" type="submit" disabled={busy || !normalizeInvitationCode(code)}>{t("household.joinConfirm")}</button>
      </form>
      {error && <p className="error" role="alert">{error}</p>}
    </section>
  );
}

function Circle({ household, onChanged }: { household: Household; onChanged: (text?: string) => void }) {
  const { t } = useText();
  const { db } = useSession();
  const [code, setCode] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const iAmOwner = household.members.some((m) => m.isMe && m.isOwner);
  const family = household.kind === "FAMILY";
  const link = code ? `${siteUrl}/join/${code}` : null;

  const run = async (action: () => Promise<unknown>, done?: string) => {
    setBusy(true);
    setError(null);
    try {
      await action();
      onChanged(done);
    } catch (failed) {
      setError(failure(failed, t));
    }
    setBusy(false);
  };

  const invite = async () => {
    setBusy(true);
    setError(null);
    setCopied(false);
    try {
      setCode(await inviteCode(db, household.id));
    } catch (failed) {
      const message = String((failed as { message?: string })?.message ?? "");
      setError(t(message.includes("too_many_invitations") ? "household.err.TOO_MANY_INVITATIONS" : "household.err.UNKNOWN"));
    }
    setBusy(false);
  };

  const rename = () => {
    const next = window.prompt(t("household.renamePrompt"), household.name)?.trim();
    if (!next || next === household.name) return;
    void run(() => renameHousehold(db, household.id, next));
  };

  const remove = (userId: string, label: string) => {
    if (!window.confirm(t("household.removeConfirm", { name: label, circle: household.name }))) return;
    void run(() => removeMember(db, household.id, userId));
  };

  const message = family
    ? t("household.inviteFamily", { name: household.name, code: code ? displayInvitationCode(code) : "", link: link ?? "" })
    : t("household.inviteGroup", { name: household.name, code: code ? displayInvitationCode(code) : "", link: link ?? "" });
  const copy = async () => {
    if (!link) return;
    try {
      await navigator.clipboard.writeText(message);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  };
  const share = async () => {
    try {
      await navigator.share({ title: t("household.inviteTitle", { name: household.name }), text: message });
    } catch {
      // Partage annulé ou indisponible : le bouton « Copier » reste là.
    }
  };

  return (
    <section className="card">
      <p className="kicker">{t(`family.kind.${household.kind}`)}</p>
      <div className="circle-head">
        <h2>{household.name}</h2>
        {iAmOwner && <button className="linklike small" type="button" onClick={rename}>{t("common.rename")}</button>}
      </div>
      <p className="muted small">{t(family ? "household.familyShares" : "household.groupShares")}</p>
      <h3>{t("family.members")}</h3>
      <ul className="plain-list">
        {household.members.map((m) => {
          const label = m.pseudo ?? t("family.noPseudo");
          return (
            <li key={m.userId}>
              <span className="grow">
                {m.pseudo ?? <span className="muted">{label}</span>}
                {m.isMe && <span className="tag">{t("family.me")}</span>}
                {m.isOwner && <span className="tag">{t("family.owner")}</span>}
              </span>
              {iAmOwner && !m.isMe && (
                <button className="linklike small danger" type="button" disabled={busy} onClick={() => remove(m.userId, label)}>
                  {t("household.remove")}
                </button>
              )}
            </li>
          );
        })}
      </ul>
      {code && link && (
        <div className="code-box">
          <div>
            <div className="label">{t("family.code")}</div>
            <div className="code">{displayInvitationCode(code)}</div>
          </div>
          <div>
            <div className="label">{t("family.link")}</div>
            <a href={link}>{link}</a>
          </div>
          <div className="btn-row">
            <button className="btn ghost small" type="button" onClick={copy}>{t("household.copyMessage")}</button>
            {"share" in navigator && <button className="btn ghost small" type="button" onClick={share}>{t("household.share")}</button>}
          </div>
        </div>
      )}
      {code && <p className="muted small">{copied ? t("household.messageCopied") : t("family.codeNote")}</p>}
      {error && <p className="error" role="alert">{error}</p>}
      {!family && <GroupRecipes groupId={household.id} />}
      <div className="btn-row">
        <button className="btn primary small" type="button" disabled={busy} onClick={invite}>{t("family.invite")}</button>
        <button className="btn ghost small danger" type="button" disabled={busy} onClick={() => setLeaving(true)}>{t("family.leave")}</button>
      </div>
      {leaving && (
        <Modal title={t(family ? "household.leaveFamilyTitle" : "household.leaveGroupTitle")} onClose={() => setLeaving(false)}>
          <p>{t(family ? "household.leaveFamilyText" : "household.leaveGroupText")}</p>
          <div className="btn-row">
            <button className="btn ghost" type="button" onClick={() => setLeaving(false)}>{t("common.cancel")}</button>
            {family && (
              <button className="btn ghost danger" type="button" disabled={busy} onClick={() => {
                setLeaving(false);
                void run(() => leave(db, household.id, false), t("household.left", { name: household.name }));
              }}>{t("household.leaveEmpty")}</button>
            )}
            <button className="btn primary" type="button" disabled={busy} onClick={() => {
              setLeaving(false);
              void run(() => leave(db, household.id, true), t("household.left", { name: household.name }));
            }}>{t(family ? "household.leaveKeep" : "family.leave")}</button>
          </div>
        </Modal>
      )}
    </section>
  );
}

/** Recettes d'un groupe : lues en ligne, jamais synchronisées. */
function GroupRecipes({ groupId }: { groupId: string }) {
  const { t } = useText();
  const { db } = useSession();
  const navigate = useNavigate();
  const [recipes, setRecipes] = useState<GroupRecipe[] | null>(null);
  const [picking, setPicking] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [loadFailed, setLoadFailed] = useState(false);
  const [tick, setTick] = useState(0);
  const refresh = () => setTick((n) => n + 1);
  useEffect(() => {
    let alive = true;
    groupRecipes(db, groupId).then((list) => alive && setRecipes(list), () => {
      if (!alive) return;
      setRecipes([]);
      setLoadFailed(true);
    });
    return () => {
      alive = false;
    };
  }, [db, groupId, tick]);

  const act = async (action: () => Promise<unknown>) => {
    setError(null);
    try {
      await action();
      refresh();
    } catch (failed) {
      setError(failure(failed, t));
    }
  };

  return (
    <div className="group-recipes">
      <h3>{t("group.recipes")}</h3>
      {!recipes && <Loading />}
      {recipes && recipes.length === 0 && <p className="muted small">{t("group.emptyDetail")}</p>}
      {recipes && recipes.length > 0 && (
        <ul className="plain-list">
          {recipes.map((r) => (
            <li key={r.recipe_id}>
              <span className="grow">
                <button className="linklike" type="button"
                  onClick={() => navigate(r.mine ? `/app/recipes/${r.recipe_id}` : `/app/shared/${r.recipe_id}`)}>{r.title}</button>
                <span className="muted small"> · {r.mine ? t("group.byMe") : t("group.by", { name: r.author ?? t("family.noPseudo") })}
                  {r.total_time ? ` · ${minutes(t, r.total_time)}` : ""}</span>
              </span>
              {r.mine && (
                <button className="linklike small" type="button" onClick={() => void act(() => unshareFromGroup(db, groupId, r.recipe_id))}>
                  {t("group.unshare")}
                </button>
              )}
            </li>
          ))}
        </ul>
      )}
      {picking
        ? (
          <div className="card">
            <RecipePicker exclude={(recipes ?? []).filter((r) => r.mine).map((r) => r.recipe_id)}
              onPick={(r) => {
                setPicking(false);
                void act(() => shareToGroup(db, groupId, r.id));
              }} />
            <button className="btn ghost small" type="button" onClick={() => setPicking(false)}>{t("common.cancel")}</button>
          </div>
        )
        : (
          <div className="btn-row">
            <button className="btn ghost small" type="button" onClick={() => setPicking(true)}>+ {t("group.share")}</button>
          </div>
        )}
      {(error || loadFailed) && <p className="error" role="alert">{error ?? t("household.err.UNKNOWN")}</p>}
    </div>
  );
}
