import type { UseQueryResult } from "@tanstack/react-query";
import { useState } from "react";
import { ApiError } from "../api/client.ts";
import {
  useRunSoundeoCheck,
  useSaveSoundeoConfig,
  useSoundeoConfig,
  useSoundeoLatestRun,
  useSoundeoPlaylist,
  useSpotifyStatus,
} from "../api/queries.ts";
import type {
  PlaylistRef,
  SoundeoConfigResponse,
  SoundeoPlaylistResponse,
  SoundeoRunResponse,
  SoundeoTrackOutcome,
} from "../api/types.ts";
import { SpotifyConnectButton } from "../components/SpotifyConnectButton.tsx";
import {
  duplicateRoles,
  parsePlaylistId,
  ROLE_LABELS,
  SOUNDEO_ROLES,
  type SoundeoRole,
  soundeoReasonLabel,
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

function UnresolvedTray({ outcomes }: { outcomes: SoundeoTrackOutcome[] }) {
  return (
    <section
      data-testid="soundeo-unresolved-tray"
      className="rounded-lg border border-amber-500/30 bg-amber-500/5 px-4 py-3"
    >
      <div className="flex items-center gap-2">
        <h2 className="text-sm font-semibold text-amber-300">Não verificadas</h2>
        <span data-testid="soundeo-tray-count" className="text-xs text-amber-300">
          {outcomes.length}
        </span>
      </div>
      {outcomes.length === 0 ? (
        <p className="mt-1 text-xs text-neutral-500">Nenhuma faixa pendente.</p>
      ) : (
        <>
          <p data-testid="soundeo-tray-hint" className="mt-1 text-xs text-neutral-400">
            As faixas não verificadas continuam na pick; rode de novo para tentar.
          </p>
          <ul className="mt-2 space-y-1">
            {outcomes.map((track) => (
              <li
                key={track.spotifyId}
                data-testid="soundeo-unresolved-row"
                className="flex flex-wrap items-baseline gap-x-2 text-sm"
              >
                <span className="font-medium text-neutral-100">{track.name}</span>
                <span className="text-xs text-neutral-400">{track.artists.join(", ")}</span>
                <span className="text-xs text-amber-400">{soundeoReasonLabel(track.reason)}</span>
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}

function ResultColumn({
  title,
  tone,
  outcomes,
  count,
  testid,
  countTestid,
  rowTestid,
  linkPills,
}: {
  title: string;
  tone: string;
  outcomes: SoundeoTrackOutcome[];
  count: number;
  testid: string;
  countTestid: string;
  rowTestid: string;
  linkPills: boolean;
}) {
  return (
    <section
      data-testid={testid}
      className="rounded-lg border border-surface-800 bg-surface-850 p-4"
    >
      <header className="flex items-center justify-between gap-2">
        <h2 className={`text-sm font-semibold ${tone}`}>{title}</h2>
        <span data-testid={countTestid} className="text-xs text-neutral-400">
          {count} faixas
        </span>
      </header>
      <ul className="mt-3 space-y-2">
        {outcomes.map((track) => (
          <li
            key={track.spotifyId}
            data-testid={rowTestid}
            className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-surface-800 bg-surface-900 px-3 py-2 text-sm"
          >
            <div className="min-w-0">
              <p className="truncate font-medium text-neutral-100">{track.name}</p>
              <p className="truncate text-xs text-neutral-400">{track.artists.join(", ")}</p>
            </div>
            {linkPills && track.soundeoUrl && (
              <a
                href={track.soundeoUrl}
                target="_blank"
                rel="noreferrer"
                className="rounded-full border border-brand-500/50 bg-brand-500/10 px-2.5 py-0.5 text-xs font-medium text-brand-300 hover:bg-brand-500/20"
              >
                Abrir no Soundeo
              </a>
            )}
          </li>
        ))}
      </ul>
    </section>
  );
}

function ResultBoard({ run }: { run: SoundeoRunResponse }) {
  const inSoundeo = run.outcomes.filter((track) => track.outcome === "in_soundeo");
  const notInSoundeo = run.outcomes.filter((track) => track.outcome === "not_in_soundeo");
  const unresolved = run.outcomes.filter((track) => track.outcome === "unresolved");

  return (
    <div data-testid="soundeo-result-board" className="space-y-4">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm">
        <h2 className="text-base font-semibold text-neutral-100">Resultado da triagem</h2>
        <span data-testid="soundeo-count-in" className="text-brand-400">
          {run.counts.inSoundeo} no Soundeo
        </span>
        <span data-testid="soundeo-count-out" className="text-neutral-300">
          {run.counts.notInSoundeo} fora do Soundeo
        </span>
        <span data-testid="soundeo-count-unresolved" className="text-amber-300">
          {run.counts.unresolved} não verificadas
        </span>
      </div>

      <UnresolvedTray outcomes={unresolved} />

      <div className="grid gap-4 md:grid-cols-2">
        <ResultColumn
          title="No Soundeo"
          tone="text-brand-400"
          outcomes={inSoundeo}
          count={run.counts.inSoundeo}
          testid="soundeo-column-in"
          countTestid="soundeo-column-count-in"
          rowTestid="soundeo-in-row"
          linkPills
        />
        <ResultColumn
          title="Fora do Soundeo"
          tone="text-neutral-200"
          outcomes={notInSoundeo}
          count={run.counts.notInSoundeo}
          testid="soundeo-column-out"
          countTestid="soundeo-column-count-out"
          rowTestid="soundeo-out-row"
          linkPills={false}
        />
      </div>
    </div>
  );
}

function runErrorMessage(error: unknown): string {
  const code = error instanceof ApiError ? error.code : null;
  if (code === "conflict") return "Já existe uma triagem em andamento.";
  if (code === "soundeo_not_configured") return "Configure as playlists antes de rodar a triagem.";
  if (code === "soundeo_unavailable") {
    return "O Soundeo está indisponível ou as credenciais foram rejeitadas.";
  }
  return "Falha ao rodar a triagem.";
}

function SoundeoWorkspace() {
  const config = useSoundeoConfig();
  const latestRun = useSoundeoLatestRun();
  const runCheck = useRunSoundeoCheck();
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
  const currentRun = latestRun.data?.run ?? null;
  const runErrorCode = runCheck.error instanceof ApiError ? runCheck.error.code : null;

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
          onClick={() => runCheck.mutate()}
          disabled={!configured || runCheck.isPending}
          className="rounded-full bg-brand-500 px-5 py-2.5 text-sm font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-50"
        >
          {runCheck.isPending ? "Rodando triagem…" : "Rodar triagem"}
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

      {runCheck.isError &&
        (needsReconnect(runErrorCode) ? (
          <ReconnectPrompt
            testid="soundeo-run-reconnect"
            message="Sua conexão com o Spotify precisa ser reconectada para rodar a triagem."
          />
        ) : (
          <p
            role="alert"
            data-testid={
              runErrorCode === "conflict"
                ? "soundeo-run-conflict"
                : runErrorCode === "soundeo_not_configured"
                  ? "soundeo-run-unconfigured"
                  : runErrorCode === "soundeo_unavailable"
                    ? "soundeo-run-unavailable"
                    : "soundeo-run-error"
            }
            className="text-sm text-red-400"
          >
            {runErrorMessage(runCheck.error)}
          </p>
        ))}

      {currentRun && <ResultBoard run={currentRun} />}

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
