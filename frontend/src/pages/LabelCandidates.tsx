import { useState } from "react";
import { useCandidates, useConfirmCandidate, useRejectCandidate } from "../api/queries.ts";
import type { LabelCandidate } from "../api/types.ts";
import { evidenceLabel, evidenceTone, pendingCandidates } from "../lib/candidates.ts";

export function LabelCandidates() {
  const candidatesQuery = useCandidates();
  const confirm = useConfirmCandidate();
  const reject = useRejectCandidate();
  const [selected, setSelected] = useState<Set<number>>(new Set());
  const [addAlias, setAddAlias] = useState(true);
  const [addOwners, setAddOwners] = useState(true);

  const candidates = pendingCandidates(candidatesQuery.data ?? []);
  const selectedIds = candidates
    .filter((candidate) => selected.has(candidate.id))
    .map((candidate) => candidate.id);
  const allSelected = candidates.length > 0 && selectedIds.length === candidates.length;
  const busy = confirm.isPending || reject.isPending;

  function toggle(candidateId: number) {
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(candidateId)) next.delete(candidateId);
      else next.add(candidateId);
      return next;
    });
  }

  function toggleAll() {
    setSelected(allSelected ? new Set() : new Set(candidates.map((candidate) => candidate.id)));
  }

  async function decide(ids: number[], run: (id: number) => Promise<unknown>) {
    await Promise.allSettled(ids.map((id) => run(id)));
    setSelected((prev) => {
      const next = new Set(prev);
      for (const id of ids) next.delete(id);
      return next;
    });
  }

  function confirmIds(ids: number[]) {
    const flags = { addAlias, addOwners };
    return decide(ids, (id) => confirm.mutateAsync({ candidateId: id, flags }));
  }

  function rejectIds(ids: number[]) {
    return decide(ids, (id) => reject.mutateAsync(id));
  }

  return (
    <div className="space-y-5">
      <header className="space-y-2">
        <h1 className="text-xl font-semibold text-neutral-100">Confirmar candidatos de selo</h1>
        <p className="max-w-prose text-sm text-neutral-400">
          Candidatos que não provam assinatura por apelido exato ficam pendentes. Confirme para
          adicionar apelido e donos à assinatura do selo ou rejeite para descartar.
        </p>
      </header>

      <div className="flex flex-wrap items-center gap-2 rounded-lg border border-surface-800 bg-surface-850 px-3 py-2 text-xs">
        <span className="text-neutral-400">
          {selectedIds.length} de {candidates.length} selecionados
        </span>
        <label className="flex items-center gap-1 text-neutral-300">
          <input
            type="checkbox"
            checked={addAlias}
            onChange={(event) => setAddAlias(event.target.checked)}
          />
          Adicionar apelido
        </label>
        <label className="flex items-center gap-1 text-neutral-300">
          <input
            type="checkbox"
            checked={addOwners}
            onChange={(event) => setAddOwners(event.target.checked)}
          />
          Adicionar donos ℗
        </label>
        <button
          type="button"
          disabled={selectedIds.length === 0 || busy}
          onClick={() => confirmIds(selectedIds)}
          className="rounded-full bg-brand-500 px-3 py-1 font-semibold text-surface-950 disabled:opacity-40"
        >
          Confirmar selecionados
        </button>
        <button
          type="button"
          disabled={selectedIds.length === 0 || busy}
          onClick={() => rejectIds(selectedIds)}
          className="rounded-full border border-surface-800 px-3 py-1 text-neutral-300 disabled:opacity-40"
        >
          Rejeitar selecionados
        </button>
      </div>

      {candidatesQuery.isError && (
        <p className="text-sm text-red-400">Não foi possível carregar os candidatos.</p>
      )}
      {(confirm.isError || reject.isError) && (
        <p className="text-sm text-red-400">Não foi possível atualizar o candidato.</p>
      )}

      <div className="overflow-x-auto rounded-lg border border-surface-800">
        <table className="w-full text-left text-sm">
          <thead className="bg-surface-850 text-xs uppercase tracking-wide text-neutral-500">
            <tr>
              <th className="px-3 py-2">
                <input
                  type="checkbox"
                  aria-label="Selecionar todos"
                  checked={allSelected}
                  onChange={toggleAll}
                />
              </th>
              <th className="px-3 py-2">Selo</th>
              <th className="px-3 py-2">Álbum / artista</th>
              <th className="px-3 py-2">Data</th>
              <th className="px-3 py-2">Selo reportado</th>
              <th className="px-3 py-2">Dono ℗</th>
              <th className="px-3 py-2">Evidência</th>
              <th className="px-3 py-2">Ações</th>
            </tr>
          </thead>
          <tbody>
            {candidates.map((candidate) => (
              <CandidateRow
                key={candidate.id}
                candidate={candidate}
                checked={selected.has(candidate.id)}
                busy={busy}
                onToggle={() => toggle(candidate.id)}
                onConfirm={() => confirmIds([candidate.id])}
                onReject={() => rejectIds([candidate.id])}
              />
            ))}
            {candidates.length === 0 && (
              <tr>
                <td colSpan={8} className="px-3 py-6 text-center text-sm text-neutral-500">
                  {candidatesQuery.isPending ? "Carregando…" : "Nenhum candidato pendente."}
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}

interface CandidateRowProps {
  candidate: LabelCandidate;
  checked: boolean;
  busy: boolean;
  onToggle: () => void;
  onConfirm: () => void;
  onReject: () => void;
}

function CandidateRow({
  candidate,
  checked,
  busy,
  onToggle,
  onConfirm,
  onReject,
}: CandidateRowProps) {
  return (
    <tr className="border-t border-surface-800 align-top hover:bg-surface-850/60">
      <td className="px-3 py-2">
        <input
          type="checkbox"
          aria-label={`Selecionar ${candidate.albumName}`}
          checked={checked}
          onChange={onToggle}
        />
      </td>
      <td className="px-3 py-2 text-neutral-300">{candidate.label}</td>
      <td className="px-3 py-2">
        <p className="text-neutral-100">{candidate.albumName}</p>
        <p className="text-xs text-neutral-500">{candidate.artists}</p>
        <div className="mt-1 flex flex-wrap gap-x-3 gap-y-0.5 text-xs">
          <a
            href={`https://open.spotify.com/album/${candidate.spotifyAlbumId}`}
            target="_blank"
            rel="noreferrer"
            className="font-medium text-brand-400 hover:underline"
          >
            Álbum no Spotify ↗
          </a>
          {candidate.spotifyTrackId && (
            <a
              href={`https://open.spotify.com/track/${candidate.spotifyTrackId}`}
              target="_blank"
              rel="noreferrer"
              className="text-neutral-400 hover:text-brand-400 hover:underline"
            >
              Faixa: {candidate.trackName ?? "abrir"} ↗
            </a>
          )}
        </div>
      </td>
      <td className="px-3 py-2 font-mono text-xs text-neutral-400">{candidate.releaseDate}</td>
      <td className="px-3 py-2">
        <p className="text-neutral-200">{candidate.reportedLabel}</p>
      </td>
      <td className="px-3 py-2 font-mono text-xs text-neutral-400">
        {candidate.ownerKeys.map((ownerKey) => (
          <p key={ownerKey}>{ownerKey}</p>
        ))}
      </td>
      <td className="px-3 py-2">
        <span
          className={`inline-block rounded-full border px-2 py-0.5 text-xs ${evidenceTone(candidate.triggerSource)}`}
        >
          {evidenceLabel(candidate.triggerSource)}
        </span>
      </td>
      <td className="px-3 py-2">
        <div className="flex gap-1">
          <button
            type="button"
            onClick={onConfirm}
            disabled={busy}
            className="rounded bg-brand-500 px-2 py-1 text-xs font-semibold text-surface-950 disabled:opacity-40"
          >
            Confirmar
          </button>
          <button
            type="button"
            onClick={onReject}
            disabled={busy}
            className="rounded border border-surface-800 px-2 py-1 text-xs text-neutral-400 disabled:opacity-40"
          >
            Rejeitar
          </button>
        </div>
      </td>
    </tr>
  );
}
