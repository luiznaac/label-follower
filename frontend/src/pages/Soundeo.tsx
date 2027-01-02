import type { UseQueryResult } from "@tanstack/react-query";
import { useState } from "react";
import { ApiError } from "../api/client.ts";
import {
  useSaveSoundeoConfig,
  useSoundeoConfig,
  useSoundeoPlaylist,
  useSpotifyStatus,
} from "../api/queries.ts";
import type { PlaylistRef, SoundeoConfigResponse, SoundeoPlaylistResponse } from "../api/types.ts";
import { SpotifyConnectButton } from "../components/SpotifyConnectButton.tsx";
import {
  duplicateRoles,
  parsePlaylistId,
  ROLE_LABELS,
  SOUNDEO_ROLES,
  type SoundeoRole,
} from "../lib/soundeo.ts";

type Draft = Record<SoundeoRole, string>;
type Lookup = UseQueryResult<SoundeoPlaylistResponse, Error>;

const EMPTY_DRAFT: Draft = { source: "", inSoundeo: "", notInSoundeo: "" };
const RECONNECT_MESSAGE =
  "Sua conexão com o Spotify não tem permissão para ler playlists. Reconecte para continuar.";

function needsReconnect(code: string | null): boolean {
  return code === "unauthenticated" || code === "insufficient_scope";
}

function initialDraft(config: SoundeoConfigResponse): Draft {
  if (!config.configured) return EMPTY_DRAFT;
  return {
    source: config.source?.id ?? "",
    inSoundeo: config.inSoundeo?.id ?? "",
    notInSoundeo: config.notInSoundeo?.id ?? "",
  };
}

function saveErrorMessage(error: unknown): string {
  const code = error instanceof ApiError ? error.code : null;
  if (needsReconnect(code)) {
    return "Sua conexão com o Spotify precisa ser reconectada para salvar.";
  }
  if (code === "invalid_argument") {
    return "Não foi possível salvar as playlists. Verifique os IDs informados.";
  }
  return "Falha ao salvar as playlists.";
}

function ReconnectPrompt({ message, testid }: { message: string; testid?: string }) {
  return (
    <div data-testid={testid} className="space-y-3">
      <p className="max-w-prose text-sm text-red-400">{message}</p>
      <SpotifyConnectButton />
    </div>
  );
}

function SummaryItem({ kind, playlist }: { kind: SoundeoRole; playlist: PlaylistRef }) {
  return (
    <span data-testid={`soundeo-summary-${kind}`} className="inline-flex items-baseline gap-1.5">
      <span className="text-xs uppercase tracking-wide text-neutral-500">{ROLE_LABELS[kind]}</span>
      <span className="font-medium text-neutral-100">{playlist.name ?? playlist.id}</span>
      {playlist.trackCount !== null ? (
        <span className="text-xs text-neutral-500">· {playlist.trackCount} faixas</span>
      ) : (
        <span className="text-xs text-amber-400">· não foi possível verificar</span>
      )}
    </span>
  );
}

function PlaylistStatus({
  raw,
  parsedId,
  lookup,
  duplicateRole,
  testid,
}: {
  raw: string;
  parsedId: string | null;
  lookup: Lookup;
  duplicateRole?: SoundeoRole;
  testid: string;
}) {
  if (duplicateRole) {
    return (
      <span data-testid={testid} className="text-xs text-red-400">
        ✗ ID repetido com “{ROLE_LABELS[duplicateRole]}”
      </span>
    );
  }
  if (!raw.trim()) {
    return (
      <span data-testid={testid} className="text-xs text-neutral-500">
        Cole o ID ou a URL da playlist.
      </span>
    );
  }
  if (!parsedId) {
    return (
      <span data-testid={testid} className="text-xs text-red-400">
        ✗ ID inválido — cole um ID ou URL do Spotify.
      </span>
    );
  }
  if (lookup.isError) {
    const code = lookup.error instanceof ApiError ? lookup.error.code : null;
    const message =
      code === "resource_not_found" || code === "permission_denied"
        ? "✗ Playlist não encontrada ou sem acesso."
        : "✗ Não foi possível verificar a playlist.";
    return (
      <span data-testid={testid} className="text-xs text-red-400">
        {message}
      </span>
    );
  }
  if (lookup.isSuccess) {
    return (
      <span data-testid={testid} className="text-xs text-brand-400">
        ✓ {lookup.data.name} · {lookup.data.trackCount} faixas
      </span>
    );
  }
  return (
    <span data-testid={testid} className="text-xs text-neutral-500">
      Verificando no Spotify…
    </span>
  );
}

function SoundeoConfigModal({
  initialConfig,
  onCancel,
  onSaved,
}: {
  initialConfig: SoundeoConfigResponse;
  onCancel: () => void;
  onSaved: () => void;
}) {
  const [draft, setDraft] = useState<Draft>(() => initialDraft(initialConfig));
  const parsedIds: Record<SoundeoRole, string | null> = {
    source: parsePlaylistId(draft.source),
    inSoundeo: parsePlaylistId(draft.inSoundeo),
    notInSoundeo: parsePlaylistId(draft.notInSoundeo),
  };
  const duplicates = duplicateRoles(parsedIds);
  const lookups: Record<SoundeoRole, Lookup> = {
    source: useSoundeoPlaylist(parsedIds.source),
    inSoundeo: useSoundeoPlaylist(parsedIds.inSoundeo),
    notInSoundeo: useSoundeoPlaylist(parsedIds.notInSoundeo),
  };
  const save = useSaveSoundeoConfig();

  const allValid =
    SOUNDEO_ROLES.every((role) => parsedIds[role] !== null && lookups[role].isSuccess) &&
    Object.keys(duplicates).length === 0;

  function setField(role: SoundeoRole, value: string) {
    setDraft((old) => ({ ...old, [role]: value }));
  }

  function submit() {
    const source = parsedIds.source;
    const inSoundeo = parsedIds.inSoundeo;
    const notInSoundeo = parsedIds.notInSoundeo;
    if (!source || !inSoundeo || !notInSoundeo) return;
    save.mutate(
      {
        sourcePlaylistId: source,
        inSoundeoPlaylistId: inSoundeo,
        notInSoundeoPlaylistId: notInSoundeo,
      },
      { onSuccess: onSaved },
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
            onClick={onCancel}
            className="text-neutral-500 hover:text-neutral-300"
          >
            ✕
          </button>
        </div>

        <div className="mt-4 space-y-3">
          {SOUNDEO_ROLES.map((role) => (
            <div key={role} className="space-y-1">
              <label className="block space-y-1">
                <span className="text-xs text-neutral-400">{ROLE_LABELS[role]}</span>
                <input
                  type="text"
                  value={draft[role]}
                  onChange={(event) => setField(role, event.target.value)}
                  placeholder="ID ou URL do Spotify"
                  className="w-full rounded-md border border-white/10 bg-surface-900 px-2.5 py-1.5 font-mono text-xs text-neutral-200 outline-none focus:border-brand-500"
                />
              </label>
              <PlaylistStatus
                raw={draft[role]}
                parsedId={parsedIds[role]}
                lookup={lookups[role]}
                duplicateRole={duplicates[role]}
                testid={`soundeo-status-${role}`}
              />
            </div>
          ))}
        </div>

        {save.isError && (
          <p role="alert" className="mt-3 text-xs text-red-400">
            {saveErrorMessage(save.error)}
          </p>
        )}

        <div className="mt-5 flex items-center justify-end gap-3">
          <button
            type="button"
            onClick={onCancel}
            className="text-xs font-medium text-neutral-400 hover:text-neutral-200"
          >
            Cancelar
          </button>
          <button
            type="button"
            onClick={submit}
            disabled={!allValid || save.isPending}
            className="rounded-full bg-brand-500 px-4 py-1.5 text-xs font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-40"
          >
            {save.isPending ? "Salvando…" : "Salvar playlists"}
          </button>
        </div>
      </div>
    </div>
  );
}

function SoundeoWorkspace() {
  const config = useSoundeoConfig();
  const [modalOpen, setModalOpen] = useState(false);
  const [savedFlash, setSavedFlash] = useState(false);

  if (config.isPending) {
    return <p className="text-sm text-neutral-500">Carregando playlists…</p>;
  }

  if (config.isError) {
    const code = config.error instanceof ApiError ? config.error.code : null;
    if (needsReconnect(code)) {
      return <ReconnectPrompt testid="soundeo-reconnect" message={RECONNECT_MESSAGE} />;
    }
    return <p className="text-sm text-red-400">Falha ao carregar as playlists.</p>;
  }

  const data = config.data;
  const configured = data.configured;

  function openModal() {
    setSavedFlash(false);
    setModalOpen(true);
  }

  function closeModal() {
    setModalOpen(false);
  }

  function onSaved() {
    setModalOpen(false);
    setSavedFlash(true);
  }

  return (
    <div className="space-y-5">
      {configured ? (
        <section className="rounded-lg border border-surface-800 bg-surface-850 px-4 py-3 text-sm">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
              {data.source && <SummaryItem kind="source" playlist={data.source} />}
              {data.source && data.inSoundeo && <span className="text-neutral-600">/</span>}
              {data.inSoundeo && <SummaryItem kind="inSoundeo" playlist={data.inSoundeo} />}
              {data.inSoundeo && data.notInSoundeo && <span className="text-neutral-600">/</span>}
              {data.notInSoundeo && (
                <SummaryItem kind="notInSoundeo" playlist={data.notInSoundeo} />
              )}
            </div>
            <button
              type="button"
              onClick={openModal}
              className="rounded-full border border-white/15 px-3 py-1 text-xs font-medium text-neutral-200 hover:border-brand-500 hover:text-brand-400"
            >
              Configurar playlists
            </button>
          </div>
        </section>
      ) : (
        <p data-testid="soundeo-unconfigured" className="max-w-prose text-sm text-neutral-400">
          Configure as playlists antes de rodar a triagem.
        </p>
      )}

      <div className="flex flex-wrap items-center gap-3">
        <button
          type="button"
          data-testid="soundeo-run-button"
          disabled={!configured}
          className="rounded-full bg-brand-500 px-5 py-2.5 text-sm font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-50"
        >
          Rodar triagem
        </button>
        {!configured && (
          <button
            type="button"
            onClick={openModal}
            className="rounded-full border border-white/15 px-4 py-2 text-sm font-medium text-neutral-200 hover:border-brand-500 hover:text-brand-400"
          >
            Configurar playlists
          </button>
        )}
      </div>

      {savedFlash && (
        <p data-testid="soundeo-saved" className="text-xs text-brand-400">
          Playlists salvas.
        </p>
      )}

      {modalOpen && (
        <SoundeoConfigModal initialConfig={data} onCancel={closeModal} onSaved={onSaved} />
      )}
    </div>
  );
}

export function Soundeo() {
  const status = useSpotifyStatus();

  return (
    <div className="space-y-6">
      <section className="space-y-2">
        <h1 className="text-xl font-semibold text-neutral-100">Triagem Soundeo</h1>
        <p className="max-w-prose text-sm text-neutral-400">
          Separa as faixas de uma playlist de origem entre as que estão no Soundeo e as que não
          estão.
        </p>
      </section>

      {status.isPending && <p className="text-sm text-neutral-500">Verificando conexão…</p>}

      {status.isSuccess && !status.data.connected && (
        <ReconnectPrompt
          testid="soundeo-disconnected"
          message="Conecte sua conta do Spotify para configurar a triagem."
        />
      )}

      {status.isSuccess && status.data.connected && !status.data.hasPlaylistReadScopes && (
        <ReconnectPrompt testid="soundeo-reconnect" message={RECONNECT_MESSAGE} />
      )}

      {status.isSuccess && status.data.connected && status.data.hasPlaylistReadScopes && (
        <SoundeoWorkspace />
      )}
    </div>
  );
}
