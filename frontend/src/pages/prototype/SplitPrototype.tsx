// PROTOTYPE — three variants of the Soundeo split page, switchable via ?variant=,
// on the throwaway /prototype/split route. Read-only stub data; no backend calls.
import { type ReactNode, useEffect, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { PrototypeSwitcher, type PrototypeVariant } from "../../components/PrototypeSwitcher.tsx";
import { StatTile } from "../../components/StatTile.tsx";

type Outcome = "in" | "not_in" | "unresolved";

interface StubTrack {
  id: string;
  name: string;
  artists: string[];
  outcome: Outcome;
  soundeoUrl?: string;
  soundeoTitle?: string;
  reason?: string;
}

const CONFIG = {
  source: "4pX2kL9sQe7mN1vT8wYb3C",
  inSoundeo: "7rB5nM3dF6hJ2kP9xQwZ4e",
  notInSoundeo: "2sW8cV4gT1yH6uJ3zXaN7m",
};

const TRACKS: StubTrack[] = [
  {
    id: "t1",
    name: "Teeth of the Sun",
    artists: ["Alarico"],
    outcome: "in",
    soundeoUrl: "https://soundeo.com/track/alarico-teeth-of-the-sun-original-mix-27691318.html",
    soundeoTitle: "Alarico - Teeth of the Sun (Original Mix)",
  },
  {
    id: "t2",
    name: "Rituales",
    artists: ["Adriana Lopez"],
    outcome: "in",
    soundeoUrl: "https://soundeo.com/track/adriana-lopez-rituales-original-mix-27649031.html",
    soundeoTitle: "Adriana Lopez - Rituales (Original Mix)",
  },
  {
    id: "t3",
    name: "Sirens (Extended Mix)",
    artists: ["Setaoc Mass"],
    outcome: "in",
    soundeoUrl: "https://soundeo.com/track/setaoc-mass-sirens-original-mix-27410287.html",
    soundeoTitle: "Setaoc Mass - Sirens (Original Mix)",
  },
  {
    id: "t4",
    name: "No Signal",
    artists: ["Blawan"],
    outcome: "in",
    soundeoUrl: "https://soundeo.com/track/blawan-no-signal-original-mix-27331409.html",
    soundeoTitle: "Blawan - No Signal (Original Mix)",
  },
  {
    id: "t5",
    name: "Moonlit Chaos",
    artists: ["Hadone"],
    outcome: "in",
    soundeoUrl: "https://soundeo.com/track/hadone-moonlit-chaos-original-mix-27220751.html",
    soundeoTitle: "Hadone - Moonlit Chaos (Original Mix)",
  },
  {
    id: "t6",
    name: "Nightbreed",
    artists: ["Slam"],
    outcome: "in",
    soundeoUrl: "https://soundeo.com/track/slam-nightbreed-original-mix-27184920.html",
    soundeoTitle: "Slam - Nightbreed (Original Mix)",
  },
  {
    id: "t7",
    name: "Voodoo",
    artists: ["Dax J"],
    outcome: "in",
    soundeoUrl: "https://soundeo.com/track/dax-j-voodoo-original-mix-27011234.html",
    soundeoTitle: "Dax J - Voodoo (Original Mix)",
  },
  {
    id: "t8",
    name: "Shedding Skin",
    artists: ["Kwartz"],
    outcome: "in",
    soundeoUrl: "https://soundeo.com/track/kwartz-shedding-skin-original-mix-26970455.html",
    soundeoTitle: "Kwartz - Shedding Skin (Original Mix)",
  },
  {
    id: "t9",
    name: "Fault Lines (feat. Nørbak)",
    artists: ["Temudo"],
    outcome: "in",
    soundeoUrl: "https://soundeo.com/track/temudo-norbak-fault-lines-original-mix-26881231.html",
    soundeoTitle: "Temudo, Nørbak - Fault Lines (Original Mix)",
  },
  { id: "t10", name: "Hyperfokus", artists: ["Rødhåd"], outcome: "not_in" },
  { id: "t11", name: "Paper Moon", artists: ["Efdemin"], outcome: "not_in" },
  { id: "t12", name: "Static Bloom", artists: ["Answer Code Request"], outcome: "not_in" },
  { id: "t13", name: "Low Orbit", artists: ["Perc"], outcome: "not_in" },
  { id: "t14", name: "Backdraft", artists: ["Amelie Lens"], outcome: "not_in" },
  { id: "t15", name: "Undertow", artists: ["Clergy"], outcome: "not_in" },
  {
    id: "t16",
    name: "Half Light",
    artists: ["Function"],
    outcome: "unresolved",
    reason: "Tempo esgotado ao consultar o Soundeo",
  },
  {
    id: "t17",
    name: "Bleeding Edge",
    artists: ["VTSS"],
    outcome: "unresolved",
    reason: "Resposta do Soundeo não reconhecida",
  },
];

const COUNTS = {
  in: TRACKS.filter((t) => t.outcome === "in").length,
  not_in: TRACKS.filter((t) => t.outcome === "not_in").length,
  unresolved: TRACKS.filter((t) => t.outcome === "unresolved").length,
};

const OUTCOME_LABEL: Record<Outcome, string> = {
  in: "No Soundeo",
  not_in: "Fora do Soundeo",
  unresolved: "Não resolvida",
};

const OUTCOME_PILL: Record<Outcome, string> = {
  in: "border-brand-500/30 bg-brand-500/15 text-brand-400",
  not_in: "border-white/10 bg-surface-800 text-neutral-300",
  unresolved: "border-amber-500/30 bg-amber-500/15 text-amber-300",
};

function useSimulatedRun() {
  const [phase, setPhase] = useState<"done" | "running">("done");
  useEffect(() => {
    if (phase !== "running") return;
    const id = window.setTimeout(() => setPhase("done"), 1400);
    return () => window.clearTimeout(id);
  }, [phase]);
  return { phase, run: () => setPhase("running") };
}

function IdField({ label, value }: { label: string; value: string }) {
  return (
    <label className="block space-y-1">
      <span className="text-xs text-neutral-400">{label}</span>
      <input
        type="text"
        defaultValue={value}
        className="w-full rounded-md border border-white/10 bg-surface-900 px-2.5 py-1.5 font-mono text-xs text-neutral-200 outline-none focus:border-brand-500"
      />
    </label>
  );
}

// ------------------------------------------------------------------ Variant A

const ORDER: Record<Outcome, number> = { unresolved: 0, in: 1, not_in: 2 };

function OutcomePill({ outcome }: { outcome: Outcome }) {
  return (
    <span
      className={`inline-flex whitespace-nowrap rounded-full border px-2 py-0.5 text-xs font-medium ${OUTCOME_PILL[outcome]}`}
    >
      {OUTCOME_LABEL[outcome]}
    </span>
  );
}

function SoundeoLink({ url }: { url: string }) {
  return (
    <a
      href={url}
      target="_blank"
      rel="noreferrer"
      className="inline-flex items-center gap-1 text-xs font-medium text-brand-400 hover:text-brand-300 hover:underline"
    >
      Abrir no Soundeo <span aria-hidden="true">↗</span>
    </a>
  );
}

export function VariantA() {
  const { phase, run } = useSimulatedRun();
  const rows = [...TRACKS].sort((a, b) => ORDER[a.outcome] - ORDER[b.outcome]);

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="space-y-1">
          <h1 className="text-xl font-semibold text-neutral-100">Separar por Soundeo</h1>
          <p className="max-w-prose text-sm text-neutral-400">
            Lê a playlist de origem, confere cada faixa no catálogo do Soundeo e move para a
            playlist de destino correspondente.
          </p>
        </div>
        <button
          type="button"
          onClick={run}
          disabled={phase === "running"}
          className="rounded-full bg-brand-500 px-5 py-2.5 text-sm font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-50"
        >
          {phase === "running" ? "Consultando o Soundeo…" : "Classificar e mover"}
        </button>
      </div>

      <section className="rounded-lg border border-surface-800 bg-surface-850 p-4">
        <p className="text-xs font-medium uppercase tracking-wide text-neutral-500">
          Playlists (IDs)
        </p>
        <div className="mt-3 grid gap-3 md:grid-cols-3">
          <IdField label="Origem (pick)" value={CONFIG.source} />
          <IdField label="Destino: no Soundeo" value={CONFIG.inSoundeo} />
          <IdField label="Destino: fora do Soundeo" value={CONFIG.notInSoundeo} />
        </div>
      </section>

      <section className="grid gap-3 sm:grid-cols-4">
        <StatTile label="No Soundeo" value={COUNTS.in} tone="brand" />
        <StatTile label="Fora do Soundeo" value={COUNTS.not_in} />
        <StatTile label="Não resolvidas" value={COUNTS.unresolved} />
        <StatTile label="Total na pick" value={TRACKS.length} tone="muted" />
      </section>

      <div className="overflow-hidden rounded-lg border border-surface-800">
        <table className="w-full text-left text-sm">
          <thead className="bg-surface-900 text-xs uppercase tracking-wide text-neutral-500">
            <tr>
              <th className="px-4 py-2 font-medium">Faixa</th>
              <th className="px-4 py-2 font-medium">Artista</th>
              <th className="px-4 py-2 font-medium">Resultado</th>
              <th className="px-4 py-2 font-medium">Soundeo</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-surface-800 bg-surface-850">
            {rows.map((track) => (
              <tr key={track.id}>
                <td className="px-4 py-2.5">
                  <p className="text-neutral-100">{track.name}</p>
                  {track.soundeoTitle && (
                    <p className="text-xs text-neutral-500">Match: {track.soundeoTitle}</p>
                  )}
                </td>
                <td className="px-4 py-2.5 text-neutral-400">{track.artists.join(", ")}</td>
                <td className="px-4 py-2.5">
                  <OutcomePill outcome={track.outcome} />
                </td>
                <td className="px-4 py-2.5">
                  {track.soundeoUrl ? (
                    <SoundeoLink url={track.soundeoUrl} />
                  ) : track.reason ? (
                    <span className="text-xs text-neutral-500">{track.reason}</span>
                  ) : (
                    <span className="text-neutral-600">—</span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ Variant B

function SoundeoButton({ url }: { url: string }) {
  return (
    <a
      href={url}
      target="_blank"
      rel="noreferrer"
      className="inline-flex shrink-0 items-center gap-1.5 rounded-full border border-brand-500/40 bg-brand-500/10 px-3 py-1 text-xs font-medium text-brand-400 transition-colors hover:bg-brand-500/20"
    >
      Abrir no Soundeo <span aria-hidden="true">↗</span>
    </a>
  );
}

export function VariantB({ config }: { config?: ReactNode } = {}) {
  const { phase, run } = useSimulatedRun();
  const inSoundeo = TRACKS.filter((t) => t.outcome === "in");
  const notInSoundeo = TRACKS.filter((t) => t.outcome === "not_in");
  const unresolved = TRACKS.filter((t) => t.outcome === "unresolved");

  return (
    <div className="space-y-5">
      <header className="flex flex-wrap items-center justify-between gap-3">
        <div className="space-y-1">
          <h1 className="text-2xl font-semibold text-neutral-100">Triagem Soundeo</h1>
          <p className="text-sm text-neutral-400">
            {TRACKS.length} faixas da pick · última execução hoje, 14:22
          </p>
        </div>
        <button
          type="button"
          onClick={run}
          disabled={phase === "running"}
          className="rounded-full bg-brand-500 px-5 py-2.5 text-sm font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-50"
        >
          {phase === "running" ? "Consultando o Soundeo…" : "Classificar e mover"}
        </button>
      </header>

      {config ?? (
        <details className="rounded-lg border border-surface-800 bg-surface-850 px-4 py-3 text-sm">
          <summary className="cursor-pointer text-neutral-300">Playlists configuradas</summary>
          <div className="mt-3 grid gap-3 md:grid-cols-3">
            <IdField label="Origem (pick)" value={CONFIG.source} />
            <IdField label="Destino: no Soundeo" value={CONFIG.inSoundeo} />
            <IdField label="Destino: fora do Soundeo" value={CONFIG.notInSoundeo} />
          </div>
        </details>
      )}

      {unresolved.length > 0 && (
        <section className="rounded-lg border border-amber-500/30 bg-amber-500/10 p-4">
          <p className="text-sm font-medium text-amber-300">
            {unresolved.length} faixas continuam na pick — não deu para verificar
          </p>
          <ul className="mt-2 space-y-1.5 text-sm">
            {unresolved.map((track) => (
              <li key={track.id} className="flex flex-wrap items-baseline gap-x-2">
                <span className="text-neutral-100">{track.name}</span>
                <span className="text-neutral-400">{track.artists.join(", ")}</span>
                <span className="text-xs text-neutral-500">{track.reason}</span>
              </li>
            ))}
          </ul>
        </section>
      )}

      <div className="grid gap-4 md:grid-cols-2">
        <section className="rounded-lg border border-brand-500/20 bg-surface-850">
          <header className="flex items-center justify-between border-b border-surface-800 px-4 py-3">
            <h2 className="flex items-center gap-2 text-sm font-semibold text-brand-400">
              <span className="h-2 w-2 rounded-full bg-brand-500" />
              No Soundeo
            </h2>
            <span className="font-mono text-xs text-neutral-500">{inSoundeo.length} faixas</span>
          </header>
          <ul className="divide-y divide-surface-800">
            {inSoundeo.map((track) => (
              <li key={track.id} className="flex items-center justify-between gap-3 px-4 py-3">
                <div className="min-w-0">
                  <p className="truncate text-sm text-neutral-100">{track.name}</p>
                  <p className="truncate text-xs text-neutral-500">{track.artists.join(", ")}</p>
                </div>
                <SoundeoButton url={track.soundeoUrl ?? "#"} />
              </li>
            ))}
          </ul>
        </section>

        <section className="rounded-lg border border-surface-800 bg-surface-850">
          <header className="flex items-center justify-between border-b border-surface-800 px-4 py-3">
            <h2 className="flex items-center gap-2 text-sm font-semibold text-neutral-300">
              <span className="h-2 w-2 rounded-full bg-neutral-600" />
              Fora do Soundeo
            </h2>
            <span className="font-mono text-xs text-neutral-500">{notInSoundeo.length} faixas</span>
          </header>
          <ul className="divide-y divide-surface-800">
            {notInSoundeo.map((track) => (
              <li key={track.id} className="px-4 py-3">
                <p className="text-sm text-neutral-100">{track.name}</p>
                <p className="text-xs text-neutral-500">{track.artists.join(", ")}</p>
              </li>
            ))}
          </ul>
        </section>
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ Variant C

function Step({
  number,
  title,
  state,
  children,
}: {
  number: number;
  title: string;
  state: "done" | "active";
  children: ReactNode;
}) {
  return (
    <li className="flex gap-4">
      <div className="flex flex-col items-center">
        <span
          className={`grid h-7 w-7 shrink-0 place-items-center rounded-full border text-xs font-semibold ${
            state === "done"
              ? "border-brand-500 bg-brand-500/15 text-brand-400"
              : "border-white/20 bg-surface-850 text-neutral-200"
          }`}
        >
          {state === "done" ? "✓" : number}
        </span>
        <span className="mt-1 w-px flex-1 bg-surface-800" />
      </div>
      <div className="min-w-0 flex-1 pb-6">
        <h2 className="text-sm font-semibold text-neutral-100">{title}</h2>
        <div className="mt-3">{children}</div>
      </div>
    </li>
  );
}

function ResultGroup({
  title,
  count,
  hint,
  tone = "default",
  children,
}: {
  title: string;
  count: number;
  hint?: string;
  tone?: "default" | "brand";
  children: ReactNode;
}) {
  return (
    <section>
      <div className="mb-2 flex flex-wrap items-baseline gap-2">
        <h3
          className={`text-xs font-semibold uppercase tracking-wide ${
            tone === "brand" ? "text-brand-400" : "text-neutral-400"
          }`}
        >
          {title}
        </h3>
        <span className="font-mono text-xs text-neutral-500">{count}</span>
        {hint && <span className="text-xs text-neutral-500">— {hint}</span>}
      </div>
      {children}
    </section>
  );
}

export function VariantC() {
  const { phase, run } = useSimulatedRun();
  const inSoundeo = TRACKS.filter((t) => t.outcome === "in");
  const notInSoundeo = TRACKS.filter((t) => t.outcome === "not_in");
  const unresolved = TRACKS.filter((t) => t.outcome === "unresolved");

  return (
    <div className="space-y-5">
      <div className="space-y-1">
        <h1 className="text-xl font-semibold text-neutral-100">Separar por Soundeo</h1>
        <p className="max-w-prose text-sm text-neutral-400">
          Três passos: configurar as playlists, classificar a pick e revisar o resultado.
        </p>
      </div>

      <ol className="rounded-lg border border-surface-800 bg-surface-850 p-5">
        <Step number={1} title="Playlists" state="done">
          <div className="grid gap-3 md:grid-cols-3">
            <IdField label="Origem (pick)" value={CONFIG.source} />
            <IdField label="Destino: no Soundeo" value={CONFIG.inSoundeo} />
            <IdField label="Destino: fora do Soundeo" value={CONFIG.notInSoundeo} />
          </div>
          <p className="mt-2 text-xs text-neutral-500">
            Cole o ID da playlist ou a URL do Spotify — o ID é extraído ao salvar.
          </p>
        </Step>

        <Step number={2} title="Classificação" state={phase === "running" ? "active" : "done"}>
          <div className="flex flex-wrap items-center gap-3">
            <button
              type="button"
              onClick={run}
              disabled={phase === "running"}
              className="rounded-full bg-brand-500 px-4 py-2 text-sm font-semibold text-surface-950 transition-colors hover:bg-brand-400 disabled:opacity-50"
            >
              {phase === "running" ? "Consultando o Soundeo…" : "Classificar e mover"}
            </button>
            <span className="text-xs text-neutral-500">
              {COUNTS.in} no Soundeo · {COUNTS.not_in} fora · {COUNTS.unresolved} não resolvidas
            </span>
          </div>
        </Step>

        <Step number={3} title="Resultado" state="active">
          <div className="space-y-4">
            <ResultGroup title="No Soundeo" count={inSoundeo.length} tone="brand">
              <ul className="divide-y divide-surface-800 overflow-hidden rounded-md border border-surface-800">
                {inSoundeo.map((track) => (
                  <li
                    key={track.id}
                    className="flex items-center justify-between gap-3 bg-surface-900 px-3 py-2.5"
                  >
                    <div className="min-w-0">
                      <p className="truncate text-sm text-neutral-100">{track.name}</p>
                      <p className="truncate text-xs text-neutral-500">
                        {track.artists.join(", ")}
                      </p>
                    </div>
                    <SoundeoLink url={track.soundeoUrl ?? "#"} />
                  </li>
                ))}
              </ul>
            </ResultGroup>

            <ResultGroup title="Fora do Soundeo" count={notInSoundeo.length}>
              <ul className="divide-y divide-surface-800 overflow-hidden rounded-md border border-surface-800">
                {notInSoundeo.map((track) => (
                  <li key={track.id} className="bg-surface-900 px-3 py-2.5">
                    <p className="text-sm text-neutral-100">{track.name}</p>
                    <p className="text-xs text-neutral-500">{track.artists.join(", ")}</p>
                  </li>
                ))}
              </ul>
            </ResultGroup>

            <ResultGroup
              title="Não resolvidas"
              count={unresolved.length}
              hint="Continuam na pick; rode de novo para tentar."
            >
              <ul className="divide-y divide-surface-800 overflow-hidden rounded-md border border-amber-500/20">
                {unresolved.map((track) => (
                  <li key={track.id} className="bg-surface-900 px-3 py-2.5">
                    <p className="text-sm text-neutral-100">
                      {track.name}
                      <span className="ml-2 text-xs text-neutral-500">
                        {track.artists.join(", ")}
                      </span>
                    </p>
                    <p className="text-xs text-amber-300/80">{track.reason}</p>
                  </li>
                ))}
              </ul>
            </ResultGroup>
          </div>
        </Step>
      </ol>
    </div>
  );
}

// ------------------------------------------------------------------- Switcher

const VARIANTS: PrototypeVariant[] = [
  { key: "A", label: "Tabela densa" },
  { key: "B", label: "Quadro em duas colunas" },
  { key: "C", label: "Passo a passo" },
];

export function SplitPrototype() {
  const [searchParams] = useSearchParams();
  const variant = searchParams.get("variant") ?? "A";

  return (
    <>
      {variant === "A" && <VariantA />}
      {variant === "B" && <VariantB />}
      {variant === "C" && <VariantC />}
      <PrototypeSwitcher variants={VARIANTS} current={variant} />
    </>
  );
}
