// PROTOTYPE — three variants of the playlist configuration surface (live Spotify names +
// validate-on-save) inside the winning split page (VariantB), switchable via ?variant=,
// on the throwaway /prototype/soundeo-config route. Stub lookup; no backend calls.
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { PrototypeSwitcher, type PrototypeVariant } from "../../components/PrototypeSwitcher.tsx";
import { VariantB } from "./SplitPrototype.tsx";

interface PlaylistInfo {
  id: string;
  name: string;
  tracks: number;
}

const DIRECTORY: Record<string, PlaylistInfo> = {
  "4pX2kL9sQe7mN1vT8wYb3C": { id: "4pX2kL9sQe7mN1vT8wYb3C", name: "pick", tracks: 132 },
  "7rB5nM3dF6hJ2kP9xQwZ4e": { id: "7rB5nM3dF6hJ2kP9xQwZ4e", name: "in soundeo", tracks: 57 },
  "2sW8cV4gT1yH6uJ3zXaN7m": {
    id: "2sW8cV4gT1yH6uJ3zXaN7m",
    name: "not in soundeo",
    tracks: 75,
  },
  "5xQ9mN2bV7cX4zK8pL1wR6": { id: "5xQ9mN2bV7cX4zK8pL1wR6", name: "pick 2026", tracks: 41 },
  "6tY3nB8kM2vC9dF4hJ7sQ1": { id: "6tY3nB8kM2vC9dF4hJ7sQ1", name: "crate dig", tracks: 88 },
  "9kW4pR6tY2bN7mX3vC8hJ5": { id: "9kW4pR6tY2bN7mX3vC8hJ5", name: "in soundeo 2026", tracks: 12 },
};

type Role = "source" | "inSoundeo" | "notInSoundeo";

const ROLES: Role[] = ["source", "inSoundeo", "notInSoundeo"];

const ROLE_LABEL: Record<Role, string> = {
  source: "Origem",
  inSoundeo: "No Soundeo",
  notInSoundeo: "Fora do Soundeo",
};

const SAVED: Record<Role, string> = {
  source: "4pX2kL9sQe7mN1vT8wYb3C",
  inSoundeo: "7rB5nM3dF6hJ2kP9xQwZ4e",
  notInSoundeo: "2sW8cV4gT1yH6uJ3zXaN7m",
};

const INITIAL_SAVED: Record<Role, PlaylistInfo> = {
  source: DIRECTORY[SAVED.source],
  inSoundeo: DIRECTORY[SAVED.inSoundeo],
  notInSoundeo: DIRECTORY[SAVED.notInSoundeo],
};

function idsOf(saved: Record<Role, PlaylistInfo>): Record<Role, string> {
  return {
    source: saved.source.id,
    inSoundeo: saved.inSoundeo.id,
    notInSoundeo: saved.notInSoundeo.id,
  };
}

function extractPlaylistId(raw: string): string | null {
  const value = raw.trim();
  if (!value) return null;
  const url = value.match(/open\.spotify\.com\/(?:intl-[a-z]+\/)?playlist\/([A-Za-z0-9]+)/i);
  if (url?.[1]) return url[1];
  const uri = value.match(/^spotify:playlist:([A-Za-z0-9]+)$/i);
  if (uri?.[1]) return uri[1];
  if (/^[A-Za-z0-9]{22}$/.test(value)) return value;
  return null;
}

type LookupState =
  | { status: "idle" }
  | { status: "checking" }
  | { status: "invalid" }
  | { status: "missing" }
  | { status: "found"; info: PlaylistInfo };

function usePlaylistLookup(raw: string): LookupState {
  const [state, setState] = useState<LookupState>({ status: "idle" });

  useEffect(() => {
    if (!raw.trim()) {
      setState({ status: "idle" });
      return;
    }
    const id = extractPlaylistId(raw);
    if (!id) {
      setState({ status: "invalid" });
      return;
    }
    setState({ status: "checking" });
    let cancelled = false;
    const timer = window.setTimeout(() => {
      if (cancelled) return;
      const info = DIRECTORY[id];
      setState(info ? { status: "found", info } : { status: "missing" });
    }, 450);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [raw]);

  return state;
}

function duplicateRoles(ids: Record<Role, string | null>): Partial<Record<Role, Role>> {
  const result: Partial<Record<Role, Role>> = {};
  for (const role of ROLES) {
    const id = ids[role];
    if (!id) continue;
    const other = ROLES.find((candidate) => candidate !== role && ids[candidate] === id);
    if (other) result[role] = other;
  }
  return result;
}

function useConfigDraft(initial: Record<Role, string>) {
  const [draft, setDraft] = useState(initial);
  const source = usePlaylistLookup(draft.source);
  const inSoundeo = usePlaylistLookup(draft.inSoundeo);
  const notInSoundeo = usePlaylistLookup(draft.notInSoundeo);
  const states: Record<Role, LookupState> = { source, inSoundeo, notInSoundeo };
  const ids: Record<Role, string | null> = {
    source: source.status === "found" ? source.info.id : null,
    inSoundeo: inSoundeo.status === "found" ? inSoundeo.info.id : null,
    notInSoundeo: notInSoundeo.status === "found" ? notInSoundeo.info.id : null,
  };
  const duplicates = duplicateRoles(ids);
  const allValid =
    source.status === "found" &&
    inSoundeo.status === "found" &&
    notInSoundeo.status === "found" &&
    Object.keys(duplicates).length === 0;
  const setField = (role: Role, value: string) => setDraft((old) => ({ ...old, [role]: value }));
  const reset = (values: Record<Role, string>) => setDraft(values);
  return { draft, states, duplicates, allValid, setField, reset };
}

function infoFor(raw: string): PlaylistInfo | null {
  const id = extractPlaylistId(raw);
  return id ? (DIRECTORY[id] ?? null) : null;
}

function StatusLine({ state, duplicateRole }: { state: LookupState; duplicateRole?: Role }) {
  if (duplicateRole) {
    return (
      <span className="text-xs text-red-400">✗ ID repetido com “{ROLE_LABEL[duplicateRole]}”</span>
    );
  }
  switch (state.status) {
    case "idle":
      return <span className="text-xs text-neutral-500">Cole o ID ou a URL da playlist.</span>;
    case "checking":
      return <span className="text-xs text-neutral-500">Verificando no Spotify…</span>;
    case "invalid":
      return (
        <span className="text-xs text-red-400">✗ ID inválido — cole um ID ou URL do Spotify.</span>
      );
    case "missing":
      return <span className="text-xs text-red-400">✗ Playlist não encontrada ou sem acesso.</span>;
    case "found":
      return (
        <span className="text-xs text-brand-400">
          ✓ {state.info.name} · {state.info.tracks} faixas
        </span>
      );
  }
}

function SummaryItem({ kind, info }: { kind: Role; info: PlaylistInfo }) {
  return (
    <span className="inline-flex items-baseline gap-1.5">
      <span className="text-xs uppercase tracking-wide text-neutral-500">{ROLE_LABEL[kind]}</span>
      <span className="font-medium text-neutral-100">{info.name}</span>
      <span className="text-xs text-neutral-500">· {info.tracks} faixas</span>
    </span>
  );
}

const fieldInputClass =
  "w-full rounded-md border border-white/10 bg-surface-900 px-2.5 py-1.5 font-mono text-xs text-neutral-200 outline-none focus:border-brand-500";

// ---------------------------------------------------- A: resumo + edição inline

function ConfigPaneA() {
  const [saved, setSaved] = useState(INITIAL_SAVED);
  const [editing, setEditing] = useState(false);
  const [savedFlash, setSavedFlash] = useState(false);
  const { draft, states, duplicates, allValid, setField, reset } = useConfigDraft(SAVED);

  const startEditing = () => {
    setSavedFlash(false);
    reset(idsOf(saved));
    setEditing(true);
  };

  const cancel = () => {
    reset(idsOf(saved));
    setEditing(false);
  };

  const save = () => {
    const source = infoFor(draft.source);
    const inSoundeo = infoFor(draft.inSoundeo);
    const notInSoundeo = infoFor(draft.notInSoundeo);
    if (!source || !inSoundeo || !notInSoundeo) return;
    setSaved({ source, inSoundeo, notInSoundeo });
    setEditing(false);
    setSavedFlash(true);
  };

  if (!editing) {
    return (
      <section className="rounded-lg border border-surface-800 bg-surface-850 px-4 py-3 text-sm">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            <SummaryItem kind="source" info={saved.source} />
            <span className="text-neutral-600">→</span>
            <SummaryItem kind="inSoundeo" info={saved.inSoundeo} />
            <span className="text-neutral-600">/</span>
            <SummaryItem kind="notInSoundeo" info={saved.notInSoundeo} />
          </div>
          <button
            type="button"
            onClick={startEditing}
            className="text-xs font-medium text-brand-400 hover:text-brand-300"
          >
            Editar
          </button>
        </div>
        {savedFlash && <p className="mt-2 text-xs text-brand-400">Playlists salvas.</p>}
      </section>
    );
  }

  return (
    <section className="rounded-lg border border-surface-800 bg-surface-850 p-4 text-sm">
      <div className="grid gap-3 md:grid-cols-3">
        {ROLES.map((role) => (
          <label key={role} className="block space-y-1">
            <span className="text-xs text-neutral-400">{ROLE_LABEL[role]}</span>
            <input
              type="text"
              value={draft[role]}
              onChange={(event) => setField(role, event.target.value)}
              placeholder="ID ou URL do Spotify"
              className={fieldInputClass}
            />
            <StatusLine state={states[role]} duplicateRole={duplicates[role]} />
          </label>
        ))}
      </div>
      <div className="mt-4 flex items-center justify-end gap-3">
        <button
          type="button"
          onClick={cancel}
          className="text-xs text-neutral-400 hover:text-neutral-200"
        >
          Cancelar
        </button>
        <button
          type="button"
          onClick={save}
          disabled={!allValid}
          className="rounded-full bg-brand-500 px-4 py-1.5 text-xs font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-40"
        >
          Salvar playlists
        </button>
      </div>
    </section>
  );
}

// ---------------------------------------------------------- B: modal dialog

function ConfigPaneB() {
  const [saved, setSaved] = useState(INITIAL_SAVED);
  const [open, setOpen] = useState(false);
  const [savedFlash, setSavedFlash] = useState(false);
  const { draft, states, duplicates, allValid, setField, reset } = useConfigDraft(SAVED);

  const startEditing = () => {
    setSavedFlash(false);
    reset(idsOf(saved));
    setOpen(true);
  };

  const cancel = () => {
    reset(idsOf(saved));
    setOpen(false);
  };

  const save = () => {
    const source = infoFor(draft.source);
    const inSoundeo = infoFor(draft.inSoundeo);
    const notInSoundeo = infoFor(draft.notInSoundeo);
    if (!source || !inSoundeo || !notInSoundeo) return;
    setSaved({ source, inSoundeo, notInSoundeo });
    setOpen(false);
    setSavedFlash(true);
  };

  return (
    <>
      <section className="rounded-lg border border-surface-800 bg-surface-850 px-4 py-3 text-sm">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            <SummaryItem kind="source" info={saved.source} />
            <span className="text-neutral-600">/</span>
            <SummaryItem kind="inSoundeo" info={saved.inSoundeo} />
            <span className="text-neutral-600">/</span>
            <SummaryItem kind="notInSoundeo" info={saved.notInSoundeo} />
          </div>
          <button
            type="button"
            onClick={startEditing}
            className="rounded-full border border-white/15 px-3 py-1 text-xs font-medium text-neutral-200 hover:border-brand-500 hover:text-brand-400"
          >
            Configurar playlists
          </button>
        </div>
        {savedFlash && <p className="mt-2 text-xs text-brand-400">Playlists salvas.</p>}
      </section>

      {open && (
        <div
          role="dialog"
          aria-modal="true"
          className="fixed inset-0 z-40 grid place-items-center bg-black/60 p-4"
        >
          <div className="w-full max-w-lg rounded-xl border border-surface-800 bg-surface-850 p-5 shadow-2xl">
            <div className="flex items-start justify-between gap-3">
              <div>
                <h2 className="text-base font-semibold text-neutral-100">Playlists da triagem</h2>
                <p className="mt-0.5 text-xs text-neutral-500">
                  Cole o ID ou a URL de cada playlist; os nomes são lidos do Spotify.
                </p>
              </div>
              <button
                type="button"
                aria-label="Fechar"
                onClick={cancel}
                className="text-neutral-500 hover:text-neutral-300"
              >
                ✕
              </button>
            </div>

            <div className="mt-4 space-y-3">
              {ROLES.map((role) => (
                <div key={role} className="space-y-1">
                  <label className="block space-y-1">
                    <span className="text-xs text-neutral-400">{ROLE_LABEL[role]}</span>
                    <input
                      type="text"
                      value={draft[role]}
                      onChange={(event) => setField(role, event.target.value)}
                      placeholder="ID ou URL do Spotify"
                      className={fieldInputClass}
                    />
                  </label>
                  <StatusLine state={states[role]} duplicateRole={duplicates[role]} />
                </div>
              ))}
            </div>

            <div className="mt-5 flex items-center justify-end gap-3">
              <button
                type="button"
                onClick={cancel}
                className="text-xs text-neutral-400 hover:text-neutral-200"
              >
                Cancelar
              </button>
              <button
                type="button"
                onClick={save}
                disabled={!allValid}
                className="rounded-full bg-brand-500 px-4 py-1.5 text-xs font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-40"
              >
                Salvar playlists
              </button>
            </div>
          </div>
        </div>
      )}
    </>
  );
}

// -------------------------------------------- C: cartões sempre visíveis

function ConfigPaneC() {
  const { draft, states, duplicates, setField } = useConfigDraft(SAVED);

  return (
    <section className="grid gap-3 md:grid-cols-3">
      {ROLES.map((role) => {
        const state = states[role];
        const committed = state.status === "found" && !duplicates[role] ? state.info : null;
        return (
          <div
            key={role}
            className={`rounded-lg border bg-surface-850 p-3 ${
              committed ? "border-brand-500/30" : "border-surface-800"
            }`}
          >
            <div className="flex items-center justify-between">
              <span className="text-xs font-medium uppercase tracking-wide text-neutral-500">
                {ROLE_LABEL[role]}
              </span>
              {committed && (
                <span className="text-[10px] font-medium uppercase tracking-wide text-brand-400">
                  salvo
                </span>
              )}
            </div>
            <input
              type="text"
              value={draft[role]}
              onChange={(event) => setField(role, event.target.value)}
              placeholder="ID ou URL do Spotify"
              className={`${fieldInputClass} mt-2`}
            />
            <div className="mt-1.5">
              <StatusLine state={state} duplicateRole={duplicates[role]} />
            </div>
          </div>
        );
      })}
    </section>
  );
}

// ------------------------------------------------------------------ Switcher

function ConfigVariantA() {
  return <VariantB config={<ConfigPaneA />} />;
}

function ConfigVariantB() {
  return <VariantB config={<ConfigPaneB />} />;
}

function ConfigVariantC() {
  return <VariantB config={<ConfigPaneC />} />;
}

const VARIANTS: PrototypeVariant[] = [
  { key: "A", label: "Resumo + edição inline" },
  { key: "B", label: "Modal" },
  { key: "C", label: "Cartões sempre visíveis" },
];

export function SoundeoConfigPrototype() {
  const [searchParams] = useSearchParams();
  const variant = searchParams.get("variant") ?? "A";

  return (
    <>
      {variant === "A" && <ConfigVariantA />}
      {variant === "B" && <ConfigVariantB />}
      {variant === "C" && <ConfigVariantC />}
      <PrototypeSwitcher variants={VARIANTS} current={variant} />
    </>
  );
}
