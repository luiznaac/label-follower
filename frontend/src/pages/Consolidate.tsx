import { ApiError } from "../api/client.ts";
import { useConsolidate, useDisconnectSpotify, useSpotifyStatus } from "../api/queries.ts";
import type { ConsolidateOutcome } from "../api/types.ts";
import { SpotifyConnectButton } from "../components/SpotifyConnectButton.tsx";
import {
  type ConsolidateOutcomeRow,
  consolidateErrorState,
  consolidateOutcomeRows,
} from "../lib/consolidate.ts";

function OutcomeRow({ row }: { row: ConsolidateOutcomeRow }) {
  return (
    <li
      data-testid="consolidate-outcome-row"
      className="flex flex-wrap items-center gap-x-3 gap-y-1 rounded-md border border-surface-800 bg-surface-850 p-3 text-sm"
    >
      <span className="font-medium text-neutral-100">{row.label}</span>
      <span className="text-neutral-300">{row.summary}</span>
      {row.playlistUrl && (
        <a
          href={row.playlistUrl}
          target="_blank"
          rel="noreferrer"
          className="text-brand-400 hover:text-brand-300"
        >
          Abrir playlist
        </a>
      )}
      {row.stageLabel && <span className="text-red-400">{row.stageLabel}</span>}
      {row.errorDetail && <span className="text-xs text-neutral-400">{row.errorDetail}</span>}
    </li>
  );
}

function OutcomeList({ outcomes }: { outcomes: ConsolidateOutcome[] }) {
  if (outcomes.length === 0) {
    return <p className="text-sm text-neutral-400">Nenhuma gravadora cadastrada ainda.</p>;
  }
  return (
    <ul className="space-y-2">
      {consolidateOutcomeRows(outcomes).map((row) => (
        <OutcomeRow key={row.label} row={row} />
      ))}
    </ul>
  );
}

export function Consolidate() {
  const status = useSpotifyStatus();
  const disconnect = useDisconnectSpotify();
  const consolidate = useConsolidate();

  const apiError = consolidate.error instanceof ApiError ? consolidate.error : null;
  const errorState = consolidate.isError ? consolidateErrorState(apiError?.code ?? null) : null;
  const errorOutcomes = apiError?.outcomes ?? null;

  return (
    <div className="space-y-6">
      <section className="space-y-2">
        <h1 className="text-xl font-semibold text-neutral-100">Consolidar</h1>
        <p className="max-w-prose text-sm text-neutral-400">
          Percorre todas as gravadoras conhecidas, procura faixas novas em cada uma e cria uma
          playlist no Spotify com o resultado.
        </p>
      </section>

      {status.isPending && <p className="text-sm text-neutral-500">Verificando conexão…</p>}

      {status.isSuccess && !status.data.connected && <SpotifyConnectButton />}

      {status.isSuccess && status.data.connected && (
        <div className="space-y-5">
          <div className="flex items-center gap-3 text-sm">
            <span data-testid="spotify-connected" className="text-brand-400">
              ● Spotify conectado
            </span>
            <button
              type="button"
              onClick={() => disconnect.mutate()}
              disabled={disconnect.isPending}
              className="text-neutral-500 hover:text-neutral-300 disabled:opacity-50"
            >
              Desconectar
            </button>
          </div>

          <button
            type="button"
            onClick={() => consolidate.mutate()}
            disabled={consolidate.isPending}
            data-testid="consolidate-button"
            className="rounded-full bg-brand-500 px-5 py-2.5 text-sm font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-50"
          >
            {consolidate.isPending ? "Consolidando…" : "Consolidar todas as gravadoras"}
          </button>

          {!consolidate.isSuccess && !consolidate.isError && (
            <p className="max-w-prose text-xs text-neutral-400">
              A consolidação cria uma playlist por gravadora e lista o resultado ao final.
            </p>
          )}

          {consolidate.isSuccess && (
            <div className="space-y-3">
              <p data-testid="consolidate-success" className="text-sm text-brand-400">
                Consolidação concluída.
              </p>
              <OutcomeList outcomes={consolidate.data.outcomes} />
            </div>
          )}

          {consolidate.isError &&
            (errorState === "unauthenticated" ? (
              <div className="space-y-3">
                <p className="text-sm text-red-400">
                  Sua conexão com o Spotify expirou. Reconecte para continuar.
                </p>
                <SpotifyConnectButton />
              </div>
            ) : errorState === "conflict" ? (
              <p data-testid="consolidate-conflict" className="text-sm text-red-400">
                Já existe uma consolidação em andamento.
              </p>
            ) : errorState === "partial_failure" ? (
              <div className="space-y-3">
                <p data-testid="consolidate-partial-failure" className="text-sm text-red-400">
                  Algumas gravadoras falharam ao consolidar.
                </p>
                {errorOutcomes && <OutcomeList outcomes={errorOutcomes} />}
              </div>
            ) : (
              <p className="text-sm text-red-400">
                {consolidate.error instanceof Error
                  ? consolidate.error.message
                  : "Falha ao consolidar."}
              </p>
            ))}
        </div>
      )}
    </div>
  );
}
