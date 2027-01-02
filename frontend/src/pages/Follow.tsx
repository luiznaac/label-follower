import type { FormEvent, KeyboardEvent } from "react";
import { useState } from "react";
import { useFollowedLabels, useFollowLabel, useResolveLabel } from "../api/queries.ts";
import type { FollowedLabel, ResolveLabelResponse } from "../api/types.ts";
import { followErrorMessage, INVALID_TRACK_INPUT_MESSAGE } from "../lib/follow.ts";
import { isValidTrackInput } from "../lib/trackInput.ts";

function formatList(values: string[]): string {
  return values.length > 0 ? values.join(", ") : "—";
}

export function Follow() {
  const [input, setInput] = useState("");
  const followedList = useFollowedLabels();
  const resolve = useResolveLabel();
  const follow = useFollowLabel();

  const valid = isValidTrackInput(input);
  const showHint = input.trim().length > 0 && !valid;
  const alreadyFollowed = resolve.data?.followed === true || follow.isSuccess;
  const error = resolve.isError ? resolve.error : follow.isError ? follow.error : null;
  const resolvedInput = resolve.variables;

  function runResolve() {
    if (!valid) return;
    follow.reset();
    resolve.mutate(input.trim());
  }

  function submit(e: FormEvent) {
    e.preventDefault();
    runResolve();
  }

  // The submit button is disabled while the input is invalid, which suppresses the
  // form's implicit submission — handle Enter on the input directly.
  function onKeyDown(e: KeyboardEvent<HTMLInputElement>) {
    if (e.key === "Enter") {
      e.preventDefault();
      runResolve();
    }
  }

  function runFollow() {
    if (!resolvedInput || alreadyFollowed) return;
    follow.mutate(resolvedInput);
  }

  return (
    <div className="space-y-8">
      <section className="space-y-2">
        <h1 data-testid="follow-title" className="text-xl font-semibold text-neutral-100">
          Seguir um selo
        </h1>
        <p className="max-w-prose text-sm text-neutral-400">
          Informe um ISRC ou um link de faixa do Spotify para descobrir o selo e segui-lo.
        </p>
      </section>

      <section className="space-y-3">
        <h2 className="text-sm font-medium uppercase tracking-wide text-neutral-500">
          Identificar
        </h2>
        <form onSubmit={submit} className="flex flex-wrap items-start gap-2">
          <div className="flex flex-col">
            <input
              value={input}
              onChange={(e) => setInput(e.target.value)}
              onKeyDown={onKeyDown}
              aria-label="ISRC ou link do Spotify"
              data-testid="track-input"
              placeholder="ISRC ou link do Spotify"
              spellCheck={false}
              className="w-80 rounded-md border border-surface-800 bg-surface-850 px-3 py-2 font-mono text-sm text-neutral-100 outline-none focus:border-brand-500"
            />
            {showHint && (
              <span data-testid="track-input-hint" className="mt-1 text-xs text-red-400">
                {INVALID_TRACK_INPUT_MESSAGE}
              </span>
            )}
          </div>
          <button
            type="submit"
            disabled={!valid || resolve.isPending}
            data-testid="resolve-button"
            className="rounded-md bg-brand-500 px-4 py-2 text-sm font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:cursor-not-allowed disabled:opacity-40"
          >
            {resolve.isPending ? "Resolvendo…" : "Resolver"}
          </button>
        </form>
      </section>

      <section className="space-y-3">
        <h2 className="text-sm font-medium uppercase tracking-wide text-neutral-500">Confirmar</h2>
        {resolve.isPending && <p className="text-sm text-neutral-500">Resolvendo faixa…</p>}
        {error !== null && (
          <p data-testid="follow-error" className="text-sm text-red-400">
            {followErrorMessage(error)}
          </p>
        )}
        {resolve.data && !resolve.isPending && (
          <Preview
            resolution={resolve.data}
            followed={alreadyFollowed}
            following={follow.isPending}
            onFollow={runFollow}
          />
        )}
      </section>

      <section className="space-y-3">
        <h2 className="text-sm font-medium uppercase tracking-wide text-neutral-500">Seguidos</h2>
        {followedList.isPending && (
          <p className="text-sm text-neutral-500">Carregando selos seguidos…</p>
        )}
        {followedList.isError && (
          <p className="text-sm text-red-400">{followErrorMessage(followedList.error)}</p>
        )}
        {followedList.data && followedList.data.length === 0 && (
          <p className="text-sm text-neutral-500">Nenhum selo seguido ainda.</p>
        )}
        {followedList.data && followedList.data.length > 0 && (
          <FollowedTable labels={followedList.data} />
        )}
      </section>
    </div>
  );
}

interface PreviewProps {
  resolution: ResolveLabelResponse;
  followed: boolean;
  following: boolean;
  onFollow: () => void;
}

function Preview({ resolution, followed, following, onFollow }: PreviewProps) {
  const { track, label } = resolution;
  return (
    <div className="space-y-2">
      <p data-testid="resolved-track" className="font-mono text-xs text-neutral-500">
        {track.name} · {track.isrc}
      </p>
      <div className="overflow-hidden rounded-lg border border-surface-800">
        <table className="w-full text-left text-sm">
          <thead className="bg-surface-850 text-xs uppercase tracking-wide text-neutral-500">
            <tr>
              <th className="px-3 py-2 font-medium">Selo</th>
              <th className="px-3 py-2 font-medium">Alias</th>
              <th className="px-3 py-2 font-medium">Proprietário ℗</th>
              <th className="px-3 py-2 font-medium">Artistas</th>
              <th className="px-3 py-2 font-medium" />
            </tr>
          </thead>
          <tbody>
            <tr data-testid="resolve-preview" className="bg-surface-850/60">
              <td data-testid="preview-label" className="px-3 py-2 text-neutral-100">
                {label.displayName}
              </td>
              <td data-testid="preview-aliases" className="px-3 py-2 text-neutral-300">
                {formatList(label.aliases)}
              </td>
              <td data-testid="preview-owner-keys" className="px-3 py-2 text-neutral-300">
                {formatList(label.ownerKeys)}
              </td>
              <td data-testid="preview-artists" className="px-3 py-2 text-neutral-300">
                {formatList(track.artists)}
              </td>
              <td className="px-3 py-2 text-right">
                <button
                  type="button"
                  onClick={onFollow}
                  disabled={followed || following}
                  data-testid="follow-button"
                  className="rounded-md bg-brand-500 px-3 py-1.5 text-xs font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:cursor-not-allowed disabled:opacity-40"
                >
                  {following ? "Seguindo…" : followed ? "Já seguindo" : "Seguir"}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  );
}

function FollowedTable({ labels }: { labels: FollowedLabel[] }) {
  return (
    <div className="overflow-hidden rounded-lg border border-surface-800">
      <table data-testid="followed-table" className="w-full text-left text-sm">
        <thead className="bg-surface-850 text-xs uppercase tracking-wide text-neutral-500">
          <tr>
            <th className="px-3 py-2 font-medium">Selo</th>
            <th className="px-3 py-2 font-medium">Alias</th>
            <th className="px-3 py-2 font-medium">Proprietário ℗</th>
            <th className="px-3 py-2 font-medium">Faixas</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-surface-800">
          {/* The followed-label DTO exposes no id; displayName is the label's canonical identity. */}
          {labels.map((label) => (
            <tr key={label.displayName} data-testid="followed-row" className="bg-surface-850/60">
              <td data-testid="followed-label" className="px-3 py-2 text-neutral-100">
                {label.displayName}
              </td>
              <td data-testid="followed-aliases" className="px-3 py-2 text-neutral-300">
                {formatList(label.aliases)}
              </td>
              <td data-testid="followed-owner-keys" className="px-3 py-2 text-neutral-300">
                {formatList(label.ownerKeys)}
              </td>
              <td data-testid="followed-count" className="px-3 py-2 text-neutral-300">
                {label.recordedTrackCount}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
