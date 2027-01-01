import { useState } from "react";
import { ApiError } from "../api/client.ts";
import {
  useLookupSoundeoPlaylist,
  useSaveSoundeoConfig,
  useSoundeoConfig,
  useSpotifyStatus,
} from "../api/queries.ts";
import type {
  SoundeoConfigResponse,
  SoundeoPlaylistLookupResponse,
  SoundeoPlaylistRef,
} from "../api/types.ts";
import { SpotifyConnectButton } from "../components/SpotifyConnectButton.tsx";
import {
  duplicateRoles,
  extractPlaylistId,
  ROLE_LABEL,
  SOUNDEO_ROLES,
  type SoundeoRole,
} from "../lib/soundeo.ts";

type LookupState =
  | { status: "idle" }
  | { status: "checking" }
  | { status: "invalid" }
  | { status: "missing" }
  | { status: "error" }
  | { status: "found"; playlist: SoundeoPlaylistLookupResponse };

interface LookupQuery {
  isError: boolean;
  isSuccess: boolean;
  error: unknown;
  data: SoundeoPlaylistLookupResponse | undefined;
}

const fieldInputClass =
  "w-full rounded-md border border-white/10 bg-surface-900 px-2.5 py-1.5 font-mono text-xs text-neutral-200 outline-none focus:border-brand-500";

export function Soundeo() {
  const status = useSpotifyStatus();

  return (
    <div className="space-y-6">
      <section className="space-y-2">
        <h1 className="text-xl font-semibold text-neutral-100">Triagem Soundeo</h1>
        <p className="max-w-prose text-sm text-neutral-400">
          Divide uma playlist de origem entre as faixas que estão no Soundeo e as que não estão.
        </p>
      </section>

      {status.isPending && <p className="text-sm text-neutral-500">Verificando conexão…</p>}

      {status.isSuccess && !status.data.connected && (
        <div className="space-y-3">
          <p className="max-w-prose text-sm text-neutral-400">
            Conecte o Spotify para configurar as playlists e rodar a triagem.
          </p>
          <SpotifyConnectButton />
        </div>
      )}

      {status.isSuccess && status.data.connected && !status.data.hasPlaylistReadScopes && (
        <div data-testid="soundeo-reconnect" className="space-y-3">
          <p className="max-w-prose text-sm text-amber-400">
            O Spotify precisa de permissão para ler suas playlists. Reconecte uma vez para liberar a
            leitura.
          </p>
          <SpotifyConnectButton />
        </div>
      )}

      {status.isSuccess && status.data.connected && status.data.hasPlaylistReadScopes && (
        <SoundeoWorkspace />
      )}
    </div>
  );
}

function SoundeoWorkspace() {
  const configQuery = useSoundeoConfig();
  const [modalOpen, setModalOpen] = useState(false);
  const [savedFlash, setSavedFlash] = useState(false);

  function openModal() {
    setSavedFlash(false);
    setModalOpen(true);
  }

  function handleSaved() {
    setModalOpen(false);
    setSavedFlash(true);
  }

  return (
    <div className="space-y-5">
      {configQuery.isPending && (
        <p className="text-sm text-neutral-500">Carregando configuração…</p>
      )}
      {configQuery.isError && (
        <p className="text-sm text-red-400">Não foi possível carregar a configuração.</p>
      )}
      {configQuery.isSuccess && (
        <>
          <PlaylistSummary
            config={configQuery.data}
            savedFlash={savedFlash}
            onConfigure={openModal}
          />
          <RunAction configured={configQuery.data.configured} />
          {modalOpen && (
            <ConfigModal
              initialConfig={configQuery.data}
              onClose={() => setModalOpen(false)}
              onSaved={handleSaved}
            />
          )}
        </>
      )}
    </div>
  );
}

function PlaylistSummary({
  config,
  savedFlash,
  onConfigure,
}: {
  config: SoundeoConfigResponse;
  savedFlash: boolean;
  onConfigure: () => void;
}) {
  return (
    <section
      data-testid="soundeo-summary"
      className="rounded-lg border border-surface-800 bg-surface-850 px-4 py-3 text-sm"
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        {config.configured ? (
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            {SOUNDEO_ROLES.map((role, index) => (
              <div key={role} className="flex items-center gap-4">
                {index > 0 && <span className="text-neutral-600">/</span>}
                <SummaryItem role={role} playlist={config[role]} />
              </div>
            ))}
          </div>
        ) : (
          <p className="text-sm text-neutral-400">Playlists da triagem ainda não configuradas.</p>
        )}
        <button
          type="button"
          onClick={onConfigure}
          className="rounded-full border border-white/15 px-3 py-1 text-xs font-medium text-neutral-200 hover:border-brand-500 hover:text-brand-400"
        >
          Configurar playlists
        </button>
      </div>
      {savedFlash && <p className="mt-2 text-xs text-brand-400">Playlists salvas.</p>}
    </section>
  );
}

function SummaryItem({
  role,
  playlist,
}: {
  role: SoundeoRole;
  playlist: SoundeoPlaylistRef | null;
}) {
  if (!playlist) return null;
  const unresolved = playlist.name === null;
  return (
    <span className="inline-flex items-baseline gap-1.5">
      <span className="text-xs uppercase tracking-wide text-neutral-500">{ROLE_LABEL[role]}</span>
      <span
        data-testid={`soundeo-summary-${role}`}
        className={unresolved ? "font-medium text-amber-400" : "font-medium text-neutral-100"}
      >
        {unresolved ? `⚠ ${playlist.id}` : playlist.name}
      </span>
      {playlist.trackCount !== null && (
        <span className="text-xs text-neutral-500">· {playlist.trackCount} faixas</span>
      )}
    </span>
  );
}

function RunAction({ configured }: { configured: boolean }) {
  return (
    <section className="space-y-3">
      <button
        type="button"
        data-testid="soundeo-run"
        disabled={!configured}
        className="rounded-full bg-brand-500 px-5 py-2.5 text-sm font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-50"
      >
        Executar triagem
      </button>
      {!configured && (
        <p
          data-testid="soundeo-unconfigured-message"
          className="max-w-prose text-sm text-neutral-400"
        >
          Configure as playlists antes de rodar a triagem.
        </p>
      )}
    </section>
  );
}

function ConfigModal({
  initialConfig,
  onClose,
  onSaved,
}: {
  initialConfig: SoundeoConfigResponse;
  onClose: () => void;
  onSaved: () => void;
}) {
  const [draft, setDraft] = useState<Record<SoundeoRole, string>>({
    source: initialConfig.source?.id ?? "",
    inSoundeo: initialConfig.inSoundeo?.id ?? "",
    notInSoundeo: initialConfig.notInSoundeo?.id ?? "",
  });
  const parsed: Record<SoundeoRole, string | null> = {
    source: extractPlaylistId(draft.source),
    inSoundeo: extractPlaylistId(draft.inSoundeo),
    notInSoundeo: extractPlaylistId(draft.notInSoundeo),
  };
  const sourceQuery = useLookupSoundeoPlaylist(parsed.source);
  const inSoundeoQuery = useLookupSoundeoPlaylist(parsed.inSoundeo);
  const notInSoundeoQuery = useLookupSoundeoPlaylist(parsed.notInSoundeo);
  const states: Record<SoundeoRole, LookupState> = {
    source: lookupStateFor(draft.source, parsed.source, sourceQuery),
    inSoundeo: lookupStateFor(draft.inSoundeo, parsed.inSoundeo, inSoundeoQuery),
    notInSoundeo: lookupStateFor(draft.notInSoundeo, parsed.notInSoundeo, notInSoundeoQuery),
  };
  const duplicates = duplicateRoles(parsed);
  const allResolved =
    SOUNDEO_ROLES.every((role) => states[role].status === "found") &&
    Object.keys(duplicates).length === 0;
  const save = useSaveSoundeoConfig();

  function setField(role: SoundeoRole, value: string) {
    setDraft((previous) => ({ ...previous, [role]: value }));
  }

  function handleSave() {
    const source = states.source;
    const inSoundeo = states.inSoundeo;
    const notInSoundeo = states.notInSoundeo;
    if (
      !allResolved ||
      source.status !== "found" ||
      inSoundeo.status !== "found" ||
      notInSoundeo.status !== "found"
    ) {
      return;
    }
    save.mutate(
      {
        sourcePlaylistId: source.playlist.id,
        inSoundeoPlaylistId: inSoundeo.playlist.id,
        notInSoundeoPlaylistId: notInSoundeo.playlist.id,
      },
      { onSuccess: () => onSaved() },
    );
  }

  return (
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
            onClick={onClose}
            className="text-neutral-500 hover:text-neutral-300"
          >
            ✕
          </button>
        </div>

        <div className="mt-4 space-y-3">
          {SOUNDEO_ROLES.map((role) => (
            <div key={role} className="space-y-1">
              <label className="block space-y-1">
                <span className="text-xs text-neutral-400">{ROLE_LABEL[role]}</span>
                <input
                  type="text"
                  aria-label={ROLE_LABEL[role]}
                  data-testid={`soundeo-input-${role}`}
                  value={draft[role]}
                  onChange={(event) => setField(role, event.target.value)}
                  placeholder="ID ou URL do Spotify"
                  className={fieldInputClass}
                />
              </label>
              <div data-testid={`soundeo-status-${role}`}>
                <StatusLine state={states[role]} duplicateRole={duplicates[role]} />
              </div>
            </div>
          ))}
        </div>

        {save.isError && (
          <p className="mt-3 text-xs text-red-400">
            {save.error instanceof Error
              ? save.error.message
              : "Não foi possível salvar as playlists."}
          </p>
        )}

        <div className="mt-5 flex items-center justify-end gap-3">
          <button
            type="button"
            onClick={onClose}
            className="text-xs text-neutral-400 hover:text-neutral-200"
          >
            Cancelar
          </button>
          <button
            type="button"
            onClick={handleSave}
            disabled={!allResolved || save.isPending}
            className="rounded-full bg-brand-500 px-4 py-1.5 text-xs font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-40"
          >
            Salvar playlists
          </button>
        </div>
      </div>
    </div>
  );
}

function lookupStateFor(raw: string, parsedId: string | null, query: LookupQuery): LookupState {
  if (!raw.trim()) return { status: "idle" };
  if (!parsedId) return { status: "invalid" };
  if (query.isSuccess && query.data) return { status: "found", playlist: query.data };
  if (query.isError) {
    return query.error instanceof ApiError && query.error.status === 404
      ? { status: "missing" }
      : { status: "error" };
  }
  return { status: "checking" };
}

function StatusLine({ state, duplicateRole }: { state: LookupState; duplicateRole?: SoundeoRole }) {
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
    case "error":
      return <span className="text-xs text-red-400">✗ Não foi possível verificar a playlist.</span>;
    case "found":
      return (
        <span className="text-xs text-brand-400">
          ✓ {state.playlist.name} · {state.playlist.trackCount} faixas
        </span>
      );
  }
}
