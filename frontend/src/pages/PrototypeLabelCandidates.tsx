// PROTOTYPE — throwaway. Three variants of the label-candidate confirmation UI,
// switchable via ?variant=A|B|C, mounted on /prototype/label-candidates.
// Question: what should confirming a label candidate look like?
import { useState } from "react";
import { useSearchParams } from "react-router-dom";
import { PrototypeSwitcher, type PrototypeVariant } from "../components/PrototypeSwitcher.tsx";

type EvidenceKind = "owner" | "artist" | "search";

interface LabelSignature {
  id: string;
  name: string;
  aliases: string[];
  owners: string[];
}

interface Candidate {
  id: string;
  labelId: string;
  album: string;
  spotifyAlbumId: string;
  spotifyTrackId: string;
  trackName: string;
  artists: string;
  releaseDate: string;
  reportedLabel: string;
  copyrights: string[];
  evidence: EvidenceKind;
  detail: string;
}

const initialLabels: LabelSignature[] = [
  { id: "brainfeeder", name: "Brainfeeder", aliases: ["Brainfeeder"], owners: ["brainfeeder"] },
  { id: "warp", name: "Warp Records", aliases: ["Warp Records"], owners: ["warp"] },
  { id: "hyperdub", name: "Hyperdub", aliases: ["Hyperdub"], owners: ["hyperdub"] },
];

const initialCandidates: Candidate[] = [
  {
    id: "c1",
    labelId: "brainfeeder",
    album: "Neon Drift",
    spotifyAlbumId: "4a1b2c3d4e5f6g7h8i9j0k",
    spotifyTrackId: "5a1b2c3d4e5f6g7h8i9j0k",
    trackName: "Neon Drift",
    artists: "Brandon Coleman",
    releaseDate: "2026-01-16",
    reportedLabel: "Brainfeeder Records",
    copyrights: ["℗ 2026 Brainfeeder"],
    evidence: "owner",
    detail: "Dono ℗ coincide com a assinatura; o nome do selo ainda não é um apelido.",
  },
  {
    id: "c2",
    labelId: "brainfeeder",
    album: "Flute Dreams",
    spotifyAlbumId: "4b2c3d4e5f6g7h8i9j0k1l",
    spotifyTrackId: "5b2c3d4e5f6g7h8i9j0k1l",
    trackName: "Flute Dreams",
    artists: "André 3000",
    releaseDate: "2026-01-23",
    reportedLabel: "Brainfeeder / A24 Music",
    copyrights: ["℗ 2026 A24 Music"],
    evidence: "artist",
    detail: "Artista do elenco lançou álbum novo; nenhuma prova de assinatura ainda.",
  },
  {
    id: "c3",
    labelId: "brainfeeder",
    album: "Cosmic Slop (Deluxe)",
    spotifyAlbumId: "4c3d4e5f6g7h8i9j0k1l2m",
    spotifyTrackId: "5c3d4e5f6g7h8i9j0k1l2m",
    trackName: "Cosmic Slop",
    artists: "Flying Lotus",
    releaseDate: "2026-02-06",
    reportedLabel: "Brainfeeder Music",
    copyrights: ["℗ 2026 Believe Music"],
    evidence: "search",
    detail:
      "Candidato vindo da busca por semelhança de nome; dono compartilhado por distribuidora.",
  },
  {
    id: "c4",
    labelId: "warp",
    album: "Second Horizon",
    spotifyAlbumId: "4d4e5f6g7h8i9j0k1l2m3n",
    spotifyTrackId: "5d4e5f6g7h8i9j0k1l2m3n",
    trackName: "Second Horizon",
    artists: "Nightmares on Wax",
    releaseDate: "2026-01-09",
    reportedLabel: "Warp Records Ltd",
    copyrights: ["℗ 2026 Warp Records"],
    evidence: "owner",
    detail: "Dono ℗ coincide; sufixo societário novo no nome do selo.",
  },
  {
    id: "c5",
    labelId: "warp",
    album: "Glass Garden",
    spotifyAlbumId: "4e5f6g7h8i9j0k1l2m3n4o",
    spotifyTrackId: "5e5f6g7h8i9j0k1l2m3n4o",
    trackName: "Glass Garden",
    artists: "Broadcast",
    releaseDate: "2026-02-13",
    reportedLabel: "Warp",
    copyrights: ["℗ 2026 Warp Music"],
    evidence: "artist",
    detail: "Artista do elenco; o nome do selo é uma variação curta, sem prova ainda.",
  },
  {
    id: "c6",
    labelId: "hyperdub",
    album: "Zero Gravity",
    spotifyAlbumId: "4f6g7h8i9j0k1l2m3n4o5p",
    spotifyTrackId: "5f6g7h8i9j0k1l2m3n4o5p",
    trackName: "Zero Gravity",
    artists: "Kode9",
    releaseDate: "2026-01-20",
    reportedLabel: "Hyperdub Records",
    copyrights: ["℗ 2026 Hyperdub"],
    evidence: "owner",
    detail: "Dono ℗ coincide; apelido novo.",
  },
  {
    id: "c7",
    labelId: "hyperdub",
    album: "Signal & Noise",
    spotifyAlbumId: "4g7h8i9j0k1l2m3n4o5p6q",
    spotifyTrackId: "5g7h8i9j0k1l2m3n4o5p6q",
    trackName: "Signal & Noise",
    artists: "Burial",
    releaseDate: "2026-01-30",
    reportedLabel: "Hyperdub / Keysound",
    copyrights: ["℗ 2026 Keysound Recordings"],
    evidence: "search",
    detail: "Busca por nome trouxe um selo parceiro; dono não coincide.",
  },
];

const evidenceLabel: Record<EvidenceKind, string> = {
  owner: "Dono ℗",
  artist: "Elenco de artistas",
  search: "Busca por nome",
};

const evidenceTone: Record<EvidenceKind, string> = {
  owner: "border-brand-500/40 bg-brand-500/10 text-brand-400",
  artist: "border-sky-500/40 bg-sky-500/10 text-sky-300",
  search: "border-amber-500/40 bg-amber-500/10 text-amber-300",
};

function normalizeOwner(text: string): string {
  return text
    .replace(/^(?:℗|\(P\)|©|\(C\))\s*\d{4}\s*/i, "")
    .replace(/\s+/g, " ")
    .trim()
    .toLowerCase();
}

function SpotifyLinks({ candidate }: { candidate: Candidate }) {
  return (
    <div className="mt-1 flex flex-wrap gap-x-3 gap-y-0.5 text-xs">
      <a
        href={`https://open.spotify.com/album/${candidate.spotifyAlbumId}`}
        target="_blank"
        rel="noreferrer"
        className="font-medium text-brand-400 hover:underline"
      >
        Álbum no Spotify ↗
      </a>
      <a
        href={`https://open.spotify.com/track/${candidate.spotifyTrackId}`}
        target="_blank"
        rel="noreferrer"
        className="text-neutral-400 hover:text-brand-400 hover:underline"
      >
        Faixa: {candidate.trackName} ↗
      </a>
    </div>
  );
}

interface VariantProps {
  labels: LabelSignature[];
  candidates: Candidate[];
  onAccept: (id: string, opts?: { addAlias?: boolean; addOwners?: boolean }) => void;
  onReject: (id: string) => void;
}

const VARIANTS: PrototypeVariant[] = [
  { key: "A", name: "Fila de triagem" },
  { key: "B", name: "Tabela densa" },
  { key: "C", name: "Cartões por assinatura" },
];

export function PrototypeLabelCandidates() {
  const [params] = useSearchParams();
  const variant = params.get("variant") ?? "A";
  const [labels, setLabels] = useState<LabelSignature[]>(initialLabels);
  const [candidates, setCandidates] = useState<Candidate[]>(initialCandidates);
  const [lastAction, setLastAction] = useState("nenhuma ação ainda");
  const [handledCount, setHandledCount] = useState(0);

  function accept(id: string, opts?: { addAlias?: boolean; addOwners?: boolean }) {
    const candidate = candidates.find((item) => item.id === id);
    if (!candidate) return;
    const newOwners = candidate.copyrights.map(normalizeOwner);
    setCandidates((prev) => prev.filter((item) => item.id !== id));
    setLabels((prev) =>
      prev.map((label) => {
        if (label.id !== candidate.labelId) return label;
        const aliases =
          opts?.addAlias === false
            ? label.aliases
            : Array.from(new Set([...label.aliases, candidate.reportedLabel]));
        const owners =
          opts?.addOwners === false
            ? label.owners
            : Array.from(new Set([...label.owners, ...newOwners]));
        return { ...label, aliases, owners };
      }),
    );
    setHandledCount((count) => count + 1);
    setLastAction(`confirmado "${candidate.album}" → ${candidate.reportedLabel}`);
  }

  function reject(id: string) {
    const candidate = candidates.find((item) => item.id === id);
    if (!candidate) return;
    setCandidates((prev) => prev.filter((item) => item.id !== id));
    setHandledCount((count) => count + 1);
    setLastAction(`rejeitado "${candidate.album}" (${candidate.reportedLabel})`);
  }

  const props: VariantProps = { labels, candidates, onAccept: accept, onReject: reject };

  return (
    <div className="space-y-5 pb-20">
      <header className="space-y-2">
        <p className="inline-flex items-center gap-2 rounded-md border border-sky-500/40 bg-sky-500/10 px-2 py-0.5 text-[11px] font-semibold uppercase tracking-wider text-sky-300">
          Protótipo descartável
        </p>
        <h1 className="text-xl font-semibold text-neutral-100">Confirmar candidatos de selo</h1>
        <p className="max-w-prose text-sm text-neutral-400">
          Candidatos que não provam assinatura por apelido exato ficam pendentes. Confirme para
          adicionar apelido/dono à assinatura do selo ou rejeite para descartar.
        </p>
      </header>

      <div className="rounded-lg border border-surface-800 bg-surface-850 px-3 py-2 font-mono text-xs text-neutral-400">
        <span className="text-neutral-500">estado:</span> pendentes {candidates.length} · decididos{" "}
        {handledCount} · última ação: {lastAction}
      </div>

      {variant === "B" && <TableVariant {...props} />}
      {variant === "C" && <CardsVariant {...props} />}
      {variant !== "B" && variant !== "C" && <QueueVariant {...props} />}

      <PrototypeSwitcher variants={VARIANTS} current={variant} />
    </div>
  );
}

function QueueVariant({ labels, candidates, onAccept, onReject }: VariantProps) {
  const [selectedLabel, setSelectedLabel] = useState<string | null>(null);
  const queue = selectedLabel
    ? candidates.filter((candidate) => candidate.labelId === selectedLabel)
    : candidates;
  const [index, setIndex] = useState(0);
  const candidate = queue[Math.min(index, Math.max(queue.length - 1, 0))];

  const counts = new Map<string, number>();
  for (const item of candidates) {
    counts.set(item.labelId, (counts.get(item.labelId) ?? 0) + 1);
  }

  return (
    <div className="grid gap-4 md:grid-cols-[220px_1fr]">
      <aside className="space-y-1">
        <button
          type="button"
          onClick={() => {
            setSelectedLabel(null);
            setIndex(0);
          }}
          className={`flex w-full items-center justify-between rounded-md px-3 py-2 text-left text-sm ${
            selectedLabel === null
              ? "bg-surface-800 text-neutral-100"
              : "text-neutral-400 hover:bg-surface-850"
          }`}
        >
          Todos os selos
          <span className="rounded-full bg-surface-900 px-2 text-xs tabular-nums text-neutral-400">
            {candidates.length}
          </span>
        </button>
        {labels.map((label) => {
          const count = counts.get(label.id) ?? 0;
          const active = selectedLabel === label.id;
          return (
            <button
              key={label.id}
              type="button"
              onClick={() => {
                setSelectedLabel(label.id);
                setIndex(0);
              }}
              className={`flex w-full items-center justify-between rounded-md px-3 py-2 text-left text-sm ${
                active ? "bg-surface-800 text-neutral-100" : "text-neutral-400 hover:bg-surface-850"
              }`}
            >
              <span>{label.name}</span>
              <span
                className={`rounded-full px-2 text-xs tabular-nums ${
                  count > 0 ? "bg-brand-500/15 text-brand-400" : "bg-surface-900 text-neutral-500"
                }`}
              >
                {count}
              </span>
            </button>
          );
        })}
      </aside>

      <section>
        {!candidate ? (
          <div className="grid place-items-center rounded-lg border border-dashed border-surface-800 p-10 text-sm text-neutral-500">
            Nenhum candidato pendente neste filtro.
          </div>
        ) : (
          <article className="space-y-5 rounded-lg border border-surface-800 bg-surface-850 p-5">
            <div className="flex items-start justify-between gap-3">
              <div>
                <p className="text-xs uppercase tracking-wide text-neutral-500">
                  Candidato {index + 1} de {queue.length}
                </p>
                <h2 className="mt-1 text-lg font-semibold text-neutral-100">{candidate.album}</h2>
                <p className="text-sm text-neutral-400">
                  {candidate.artists} · {candidate.releaseDate}
                </p>
                <SpotifyLinks candidate={candidate} />
              </div>
              <span
                className={`rounded-full border px-2 py-0.5 text-xs ${evidenceTone[candidate.evidence]}`}
              >
                {evidenceLabel[candidate.evidence]}
              </span>
            </div>

            <div className="grid gap-3 sm:grid-cols-2">
              <div className="rounded-md border border-surface-800 bg-surface-900 p-3">
                <p className="text-xs uppercase tracking-wide text-neutral-500">
                  Reportado no Spotify
                </p>
                <p className="mt-1 text-sm font-medium text-neutral-100">
                  {candidate.reportedLabel}
                </p>
                {candidate.copyrights.map((copyright) => (
                  <p key={copyright} className="mt-1 font-mono text-xs text-neutral-400">
                    {copyright}
                  </p>
                ))}
              </div>
              <div className="rounded-md border border-surface-800 bg-surface-900 p-3">
                <p className="text-xs uppercase tracking-wide text-neutral-500">Assinatura atual</p>
                <SignatureSummary label={labels.find((label) => label.id === candidate.labelId)} />
              </div>
            </div>

            <p className="rounded-md border border-surface-800 bg-surface-900 p-3 text-xs text-neutral-400">
              {candidate.detail}
            </p>

            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => {
                  onAccept(candidate.id);
                  setIndex(0);
                }}
                className="rounded-full bg-brand-500 px-4 py-2 text-sm font-semibold text-surface-950 hover:bg-brand-400"
              >
                Confirmar
              </button>
              <button
                type="button"
                onClick={() => {
                  onReject(candidate.id);
                  setIndex(0);
                }}
                className="rounded-full border border-surface-800 px-4 py-2 text-sm text-neutral-300 hover:bg-surface-800"
              >
                Rejeitar
              </button>
              <button
                type="button"
                onClick={() =>
                  setIndex((current) => Math.min(current + 1, Math.max(queue.length - 2, 0)))
                }
                disabled={queue.length < 2}
                className="ml-auto text-xs text-neutral-500 hover:text-neutral-300 disabled:opacity-40"
              >
                Pular →
              </button>
            </div>
          </article>
        )}
      </section>
    </div>
  );
}

function TableVariant({ labels, candidates, onAccept, onReject }: VariantProps) {
  const [selected, setSelected] = useState<Set<string>>(new Set());

  function toggle(id: string) {
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  function toggleAll() {
    setSelected((prev) =>
      prev.size === candidates.length ? new Set() : new Set(candidates.map((item) => item.id)),
    );
  }

  function bulkAccept() {
    for (const id of selected) onAccept(id);
    setSelected(new Set());
  }

  function bulkReject() {
    for (const id of selected) onReject(id);
    setSelected(new Set());
  }

  return (
    <div className="space-y-4">
      <div className="grid gap-2 sm:grid-cols-3">
        {labels.map((label) => (
          <div
            key={label.id}
            className="rounded-md border border-surface-800 bg-surface-850 px-3 py-2"
          >
            <p className="text-xs font-medium text-neutral-200">{label.name}</p>
            <SignatureSummary label={label} />
          </div>
        ))}
      </div>

      <div className="flex flex-wrap items-center gap-2 rounded-lg border border-surface-800 bg-surface-850 px-3 py-2 text-xs">
        <span className="text-neutral-400">
          {selected.size} de {candidates.length} selecionados
        </span>
        <button
          type="button"
          disabled={selected.size === 0}
          onClick={bulkAccept}
          className="rounded-full bg-brand-500 px-3 py-1 font-semibold text-surface-950 disabled:opacity-40"
        >
          Confirmar selecionados
        </button>
        <button
          type="button"
          disabled={selected.size === 0}
          onClick={bulkReject}
          className="rounded-full border border-surface-800 px-3 py-1 text-neutral-300 disabled:opacity-40"
        >
          Rejeitar selecionados
        </button>
      </div>

      <div className="overflow-x-auto rounded-lg border border-surface-800">
        <table className="w-full text-left text-sm">
          <thead className="bg-surface-850 text-xs uppercase tracking-wide text-neutral-500">
            <tr>
              <th className="px-3 py-2">
                <input
                  type="checkbox"
                  aria-label="Selecionar todos"
                  checked={candidates.length > 0 && selected.size === candidates.length}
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
            {candidates.map((candidate) => {
              const label = labels.find((item) => item.id === candidate.labelId);
              return (
                <tr
                  key={candidate.id}
                  className="border-t border-surface-800 align-top hover:bg-surface-850/60"
                >
                  <td className="px-3 py-2">
                    <input
                      type="checkbox"
                      aria-label={`Selecionar ${candidate.album}`}
                      checked={selected.has(candidate.id)}
                      onChange={() => toggle(candidate.id)}
                    />
                  </td>
                  <td className="px-3 py-2 text-neutral-300">{label?.name ?? candidate.labelId}</td>
                  <td className="px-3 py-2">
                    <p className="text-neutral-100">{candidate.album}</p>
                    <p className="text-xs text-neutral-500">{candidate.artists}</p>
                    <SpotifyLinks candidate={candidate} />
                  </td>
                  <td className="px-3 py-2 font-mono text-xs text-neutral-400">
                    {candidate.releaseDate}
                  </td>
                  <td className="px-3 py-2">
                    <p className="text-neutral-200">{candidate.reportedLabel}</p>
                    <p className="text-xs text-neutral-500">
                      {candidate.reportedLabel === label?.aliases[0] ? "apelido" : "novo apelido"}
                    </p>
                  </td>
                  <td className="px-3 py-2 font-mono text-xs text-neutral-400">
                    {candidate.copyrights.map((copyright) => (
                      <p key={copyright}>{normalizeOwner(copyright)}</p>
                    ))}
                  </td>
                  <td className="px-3 py-2">
                    <span
                      className={`inline-block rounded-full border px-2 py-0.5 text-xs ${evidenceTone[candidate.evidence]}`}
                    >
                      {evidenceLabel[candidate.evidence]}
                    </span>
                    <p className="mt-1 max-w-56 text-xs text-neutral-500">{candidate.detail}</p>
                  </td>
                  <td className="px-3 py-2">
                    <div className="flex gap-1">
                      <button
                        type="button"
                        onClick={() => onAccept(candidate.id)}
                        className="rounded bg-brand-500 px-2 py-1 text-xs font-semibold text-surface-950"
                      >
                        Confirmar
                      </button>
                      <button
                        type="button"
                        onClick={() => onReject(candidate.id)}
                        className="rounded border border-surface-800 px-2 py-1 text-xs text-neutral-400"
                      >
                        Rejeitar
                      </button>
                    </div>
                  </td>
                </tr>
              );
            })}
            {candidates.length === 0 && (
              <tr>
                <td colSpan={8} className="px-3 py-6 text-center text-sm text-neutral-500">
                  Nenhum candidato pendente.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}

function CardsVariant({ labels, candidates, onAccept, onReject }: VariantProps) {
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      {labels.map((label) => {
        const pending = candidates.filter((candidate) => candidate.labelId === label.id);
        return (
          <section
            key={label.id}
            className="space-y-3 rounded-lg border border-surface-800 bg-surface-850 p-4"
          >
            <header className="flex items-baseline justify-between">
              <h2 className="text-base font-semibold text-neutral-100">{label.name}</h2>
              <span className="text-xs text-neutral-500">{pending.length} pendentes</span>
            </header>

            <div className="space-y-2 rounded-md border border-surface-800 bg-surface-900 p-3">
              <p className="text-[11px] uppercase tracking-wide text-neutral-500">Assinatura</p>
              <div className="flex flex-wrap gap-1">
                {label.aliases.map((alias) => (
                  <span
                    key={alias}
                    className="rounded-full border border-surface-800 bg-surface-850 px-2 py-0.5 text-xs text-neutral-200"
                  >
                    {alias}
                  </span>
                ))}
                {label.owners.map((owner) => (
                  <span
                    key={owner}
                    className="rounded-full border border-brand-500/30 bg-brand-500/10 px-2 py-0.5 font-mono text-xs text-brand-400"
                  >
                    ℗ {owner}
                  </span>
                ))}
              </div>
            </div>

            {pending.length === 0 && (
              <p className="rounded-md border border-dashed border-surface-800 p-4 text-center text-xs text-neutral-500">
                Nada pendente para este selo.
              </p>
            )}

            {pending.map((candidate) => (
              <CandidateCard
                key={candidate.id}
                candidate={candidate}
                onAccept={onAccept}
                onReject={onReject}
              />
            ))}
          </section>
        );
      })}
    </div>
  );
}

function CandidateCard({
  candidate,
  onAccept,
  onReject,
}: {
  candidate: Candidate;
  onAccept: VariantProps["onAccept"];
  onReject: VariantProps["onReject"];
}) {
  const [addAlias, setAddAlias] = useState(true);
  const [addOwners, setAddOwners] = useState(true);
  const owners = candidate.copyrights.map(normalizeOwner);

  return (
    <article className="space-y-3 rounded-md border border-surface-800 p-3">
      <div className="flex items-start justify-between gap-2">
        <div>
          <p className="text-sm font-medium text-neutral-100">{candidate.album}</p>
          <p className="text-xs text-neutral-500">
            {candidate.artists} · {candidate.releaseDate}
          </p>
          <SpotifyLinks candidate={candidate} />
        </div>
        <span
          className={`rounded-full border px-2 py-0.5 text-xs ${evidenceTone[candidate.evidence]}`}
        >
          {evidenceLabel[candidate.evidence]}
        </span>
      </div>
      <p className="text-xs text-neutral-400">{candidate.detail}</p>

      <div className="space-y-1 rounded-md border border-surface-800 bg-surface-900 p-2">
        <p className="text-[11px] uppercase tracking-wide text-neutral-500">
          Adicionar à assinatura
        </p>
        <label className="flex items-center gap-2 text-xs text-neutral-200">
          <input
            type="checkbox"
            checked={addAlias}
            onChange={(event) => setAddAlias(event.target.checked)}
          />
          apelido: <span className="text-neutral-400">{candidate.reportedLabel}</span>
        </label>
        {owners.map((owner) => (
          <label key={owner} className="flex items-center gap-2 text-xs text-neutral-200">
            <input
              type="checkbox"
              checked={addOwners}
              onChange={(event) => setAddOwners(event.target.checked)}
            />
            dono ℗: <span className="font-mono text-brand-400">{owner}</span>
          </label>
        ))}
      </div>

      <div className="flex gap-2">
        <button
          type="button"
          onClick={() => onAccept(candidate.id, { addAlias, addOwners })}
          className="rounded-full bg-brand-500 px-3 py-1.5 text-xs font-semibold text-surface-950 hover:bg-brand-400"
        >
          Confirmar
        </button>
        <button
          type="button"
          onClick={() => onReject(candidate.id)}
          className="rounded-full border border-surface-800 px-3 py-1.5 text-xs text-neutral-400 hover:bg-surface-800"
        >
          Rejeitar
        </button>
      </div>
    </article>
  );
}

function SignatureSummary({ label }: { label: LabelSignature | undefined }) {
  if (!label) return <p className="mt-1 text-xs text-neutral-500">sem assinatura</p>;
  return (
    <div className="mt-1 flex flex-wrap gap-1">
      {label.aliases.map((alias) => (
        <span
          key={alias}
          className="rounded-full border border-surface-800 bg-surface-850 px-2 py-0.5 text-xs text-neutral-200"
        >
          {alias}
        </span>
      ))}
      {label.owners.map((owner) => (
        <span
          key={owner}
          className="rounded-full border border-brand-500/30 bg-brand-500/10 px-2 py-0.5 font-mono text-xs text-brand-400"
        >
          ℗ {owner}
        </span>
      ))}
    </div>
  );
}
