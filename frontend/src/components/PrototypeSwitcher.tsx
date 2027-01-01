import { useCallback, useEffect } from "react";
import { useSearchParams } from "react-router-dom";

export interface PrototypeVariant {
  key: string;
  label: string;
}

interface Props {
  variants: PrototypeVariant[];
  current: string;
}

// Floating bottom-centre switcher for UI prototypes: ?variant= is the source of truth,
// arrows and ←/→ keys cycle it. Hidden in production builds.
export function PrototypeSwitcher({ variants, current }: Props) {
  const [searchParams, setSearchParams] = useSearchParams();

  const index = Math.max(
    0,
    variants.findIndex((variant) => variant.key === current),
  );

  const cycle = useCallback(
    (delta: number) => {
      const next = variants[(index + delta + variants.length) % variants.length];
      if (!next) return;
      const params = new URLSearchParams(searchParams);
      params.set("variant", next.key);
      setSearchParams(params, { replace: true });
    },
    [index, searchParams, setSearchParams, variants],
  );

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      const target = event.target;
      if (
        target instanceof HTMLElement &&
        (target.tagName === "INPUT" || target.tagName === "TEXTAREA" || target.isContentEditable)
      ) {
        return;
      }
      if (event.key === "ArrowLeft") cycle(-1);
      if (event.key === "ArrowRight") cycle(1);
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [cycle]);

  if (import.meta.env.PROD) return null;

  const active = variants[index];

  return (
    <div className="fixed bottom-4 left-1/2 z-50 flex -translate-x-1/2 items-center gap-3 rounded-full border border-white/20 bg-surface-950/95 px-3 py-1.5 text-xs text-neutral-200 shadow-xl backdrop-blur">
      <button
        type="button"
        onClick={() => cycle(-1)}
        aria-label="Variante anterior"
        className="grid h-6 w-6 place-items-center rounded-full hover:bg-white/10"
      >
        ←
      </button>
      <span className="font-mono uppercase tracking-wide">
        {active?.key} ({active?.label})
      </span>
      <button
        type="button"
        onClick={() => cycle(1)}
        aria-label="Próxima variante"
        className="grid h-6 w-6 place-items-center rounded-full hover:bg-white/10"
      >
        →
      </button>
    </div>
  );
}
