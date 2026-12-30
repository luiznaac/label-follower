import { useCallback, useEffect } from "react";
import { useSearchParams } from "react-router-dom";

export interface PrototypeVariant {
  key: string;
  name: string;
}

interface Props {
  variants: PrototypeVariant[];
  current: string;
}

// Throwaway floating bar for switching prototype variants via ?variant=.
export function PrototypeSwitcher({ variants, current }: Props) {
  const [, setSearchParams] = useSearchParams();
  const index = Math.max(
    0,
    variants.findIndex((variant) => variant.key === current),
  );
  const active = variants[index];

  const go = useCallback(
    (delta: number) => {
      const next = variants[(index + delta + variants.length) % variants.length];
      setSearchParams(
        (prev) => {
          const params = new URLSearchParams(prev);
          params.set("variant", next.key);
          return params;
        },
        { replace: true },
      );
    },
    [index, variants, setSearchParams],
  );

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      const target = event.target as HTMLElement | null;
      if (
        target &&
        (target.tagName === "INPUT" || target.tagName === "TEXTAREA" || target.isContentEditable)
      ) {
        return;
      }
      if (event.key === "ArrowLeft") {
        event.preventDefault();
        go(-1);
      } else if (event.key === "ArrowRight") {
        event.preventDefault();
        go(1);
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [go]);

  if (import.meta.env.PROD) return null;

  return (
    <div className="fixed bottom-5 left-1/2 z-50 flex -translate-x-1/2 items-center gap-2 rounded-full border border-sky-400/40 bg-sky-500/15 px-2 py-1.5 text-xs text-sky-100 shadow-lg backdrop-blur">
      <span className="pl-1 text-[10px] font-semibold uppercase tracking-wider text-sky-300/80">
        protótipo
      </span>
      <button
        type="button"
        onClick={() => go(-1)}
        aria-label="Variante anterior"
        className="grid h-6 w-6 place-items-center rounded-full bg-sky-400/20 text-sky-100 hover:bg-sky-400/30"
      >
        ←
      </button>
      <span className="min-w-44 text-center font-medium">
        {active.key} ({active.name})
      </span>
      <button
        type="button"
        onClick={() => go(1)}
        aria-label="Próxima variante"
        className="grid h-6 w-6 place-items-center rounded-full bg-sky-400/20 text-sky-100 hover:bg-sky-400/30"
      >
        →
      </button>
    </div>
  );
}
