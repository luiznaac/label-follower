// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { LabelCandidate } from "../api/types.ts";
import { LabelCandidates } from "./LabelCandidates.tsx";

const mocked = vi.hoisted(() => ({
  getCandidates: vi.fn(),
  confirmCandidate: vi.fn(),
  rejectCandidate: vi.fn(),
}));

vi.mock(import("../api/client.ts"), async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    api: {
      ...actual.api,
      getCandidates: mocked.getCandidates,
      confirmCandidate: mocked.confirmCandidate,
      rejectCandidate: mocked.rejectCandidate,
    },
  };
});

const pending: LabelCandidate[] = [
  {
    id: 1,
    label: "Brainfeeder",
    albumName: "Neon Drift",
    artists: "Brandon Coleman",
    releaseDate: "2026-01-16",
    spotifyAlbumId: "album-1",
    spotifyTrackId: "track-1",
    trackName: "Neon Drift",
    reportedLabel: "Brainfeeder Records",
    ownerKeys: ["brainfeeder"],
    triggerSource: "owner",
    status: "pending",
  },
  {
    id: 2,
    label: "Warp Records",
    albumName: "Second Horizon",
    artists: "Nightmares on Wax",
    releaseDate: "2026-01-09",
    spotifyAlbumId: "album-2",
    spotifyTrackId: "track-2",
    trackName: "Second Horizon",
    reportedLabel: "Warp Records Ltd",
    ownerKeys: ["warp"],
    triggerSource: "artist",
    status: "pending",
  },
  {
    id: 3,
    label: "Hyperdub",
    albumName: "Signal & Noise",
    artists: "Burial",
    releaseDate: "2026-01-30",
    spotifyAlbumId: "album-3",
    spotifyTrackId: null,
    trackName: null,
    reportedLabel: "Hyperdub / Keysound",
    ownerKeys: ["keysound"],
    triggerSource: "search",
    status: "pending",
  },
];

let rows: LabelCandidate[] = [];

beforeEach(() => {
  rows = pending.map((item) => ({ ...item }));
  mocked.getCandidates.mockReset();
  mocked.confirmCandidate.mockReset();
  mocked.rejectCandidate.mockReset();
  mocked.getCandidates.mockImplementation(async () => rows.map((item) => ({ ...item })));
  mocked.confirmCandidate.mockImplementation(async (id: number) => {
    rows = rows.filter((item) => item.id !== id);
    return undefined;
  });
  mocked.rejectCandidate.mockImplementation(async (id: number) => {
    rows = rows.filter((item) => item.id !== id);
    return undefined;
  });
});

afterEach(() => {
  cleanup();
});

function renderPage() {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={client}>
      <LabelCandidates />
    </QueryClientProvider>,
  );
}

function rowFor(albumName: string) {
  const row = screen.getByText(albumName).closest("tr");
  if (!row) throw new Error(`No table row for ${albumName}`);
  return row;
}

describe("LabelCandidates", () => {
  it("renders the dense table with pt-BR headers, evidence labels and Spotify links", async () => {
    renderPage();

    expect(
      await screen.findByRole("heading", { name: "Confirmar candidatos de selo" }),
    ).toBeTruthy();
    await screen.findByText("Neon Drift");
    for (const header of [
      "Selo",
      "Álbum / artista",
      "Data",
      "Selo reportado",
      "Dono ℗",
      "Evidência",
      "Ações",
    ]) {
      expect(screen.getByRole("columnheader", { name: header })).toBeTruthy();
    }
    expect(screen.getByText("Elenco de artistas")).toBeTruthy();
    expect(screen.getByText("Busca por nome")).toBeTruthy();
    expect(screen.getByText("Dono ℗", { selector: "span" })).toBeTruthy();
    expect(screen.getByText("Confirmar selecionados")).toBeTruthy();
    expect(screen.getByText("Rejeitar selecionados")).toBeTruthy();

    const row = rowFor("Neon Drift");
    expect(
      within(row)
        .getByRole("link", { name: /Álbum no Spotify/ })
        .getAttribute("href"),
    ).toBe("https://open.spotify.com/album/album-1");
    expect(
      within(row)
        .getByRole("link", { name: /Faixa: Neon Drift/ })
        .getAttribute("href"),
    ).toBe("https://open.spotify.com/track/track-1");
    expect(mocked.getCandidates).toHaveBeenCalledWith("pending");
  });

  it("renders the empty state when no candidate is pending", async () => {
    rows = [];
    renderPage();

    expect(await screen.findByText("Nenhum candidato pendente.")).toBeTruthy();
  });

  it("confirms a single row through its own request and updates the pending table", async () => {
    const user = userEvent.setup();
    renderPage();

    await screen.findByText("Neon Drift");
    await user.click(within(rowFor("Neon Drift")).getByRole("button", { name: "Confirmar" }));

    await waitFor(() => {
      expect(mocked.confirmCandidate).toHaveBeenCalledTimes(1);
      expect(mocked.confirmCandidate).toHaveBeenCalledWith(1);
    });
    await waitFor(() => {
      expect(screen.queryByText("Neon Drift")).toBeNull();
    });
    expect(screen.getByText("Second Horizon")).toBeTruthy();
  });

  it("rejects a single row through its own request and updates the pending table", async () => {
    const user = userEvent.setup();
    renderPage();

    await screen.findByText("Second Horizon");
    await user.click(within(rowFor("Second Horizon")).getByRole("button", { name: "Rejeitar" }));

    await waitFor(() => {
      expect(mocked.rejectCandidate).toHaveBeenCalledTimes(1);
      expect(mocked.rejectCandidate).toHaveBeenCalledWith(2);
    });
    await waitFor(() => {
      expect(screen.queryByText("Second Horizon")).toBeNull();
    });
    expect(screen.getByText("Neon Drift")).toBeTruthy();
  });

  it("bulk-confirms every selected row with one request per candidate", async () => {
    const user = userEvent.setup();
    renderPage();

    const confirmSelected = await screen.findByRole("button", { name: "Confirmar selecionados" });
    expect((confirmSelected as HTMLButtonElement).disabled).toBe(true);
    await user.click(await screen.findByRole("checkbox", { name: "Selecionar Neon Drift" }));
    await user.click(screen.getByRole("checkbox", { name: "Selecionar Second Horizon" }));
    await user.click(confirmSelected);

    await waitFor(() => {
      expect(mocked.confirmCandidate).toHaveBeenCalledTimes(2);
    });
    expect(mocked.confirmCandidate).toHaveBeenCalledWith(1);
    expect(mocked.confirmCandidate).toHaveBeenCalledWith(2);
    await waitFor(() => {
      expect(screen.queryByText("Neon Drift")).toBeNull();
      expect(screen.queryByText("Second Horizon")).toBeNull();
    });
    expect(screen.getByText("Signal & Noise")).toBeTruthy();
  });

  it("bulk-rejects every selected row with one request per candidate", async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(await screen.findByRole("checkbox", { name: "Selecionar Signal & Noise" }));
    await user.click(screen.getByRole("button", { name: "Rejeitar selecionados" }));

    await waitFor(() => {
      expect(mocked.rejectCandidate).toHaveBeenCalledTimes(1);
    });
    expect(mocked.rejectCandidate).toHaveBeenCalledWith(3);
    await waitFor(() => {
      expect(screen.queryByText("Signal & Noise")).toBeNull();
    });
    expect(screen.getByText("Neon Drift")).toBeTruthy();
  });
});
