// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "../api/client.ts";
import type { ConsolidateOutcome } from "../api/types.ts";
import { Consolidate } from "./Consolidate.tsx";

const mocked = vi.hoisted(() => ({
  getSpotifyStatus: vi.fn(),
  disconnectSpotify: vi.fn(),
  consolidate: vi.fn(),
}));

vi.mock(import("../api/client.ts"), async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    api: {
      ...actual.api,
      getSpotifyStatus: mocked.getSpotifyStatus,
      disconnectSpotify: mocked.disconnectSpotify,
      consolidate: mocked.consolidate,
    },
  };
});

beforeEach(() => {
  mocked.getSpotifyStatus.mockReset();
  mocked.disconnectSpotify.mockReset();
  mocked.consolidate.mockReset();
  mocked.getSpotifyStatus.mockResolvedValue({ connected: true });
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
      <Consolidate />
    </QueryClientProvider>,
  );
}

async function runConsolidate() {
  const user = userEvent.setup();
  renderPage();
  const button = await screen.findByTestId("consolidate-button");
  await waitFor(() => expect((button as HTMLButtonElement).disabled).toBe(false));
  await user.click(button);
}

describe("Consolidate", () => {
  it("renders the pending hint when connected and nothing has run yet", async () => {
    renderPage();

    expect(await screen.findByTestId("consolidate-button")).toBeTruthy();
    expect(
      screen.getByText(
        "A consolidação cria uma playlist por gravadora e lista o resultado ao final.",
      ),
    ).toBeTruthy();
  });

  it("renders the success summary and per-label rows from a 200 response", async () => {
    const outcomes: ConsolidateOutcome[] = [
      {
        label: "Monstercat",
        status: "succeeded",
        newTrackCount: 2,
        playlistId: "playlist-1",
        failedStage: null,
        error: null,
      },
      {
        label: "NCS",
        status: "no_new_tracks",
        newTrackCount: 0,
        playlistId: null,
        failedStage: null,
        error: null,
      },
    ];
    mocked.consolidate.mockResolvedValue({ outcomes });

    await runConsolidate();

    expect(await screen.findByText("Consolidação concluída.")).toBeTruthy();
    const rows = screen.getAllByTestId("consolidate-outcome-row");
    expect(rows).toHaveLength(2);

    const succeeded = rows[0];
    expect(within(succeeded).getByText("Monstercat")).toBeTruthy();
    expect(within(succeeded).getByText("2 novas faixas")).toBeTruthy();
    expect(
      within(succeeded).getByRole("link", { name: "Abrir playlist" }).getAttribute("href"),
    ).toBe("https://open.spotify.com/playlist/playlist-1");

    const noNew = rows[1];
    expect(within(noNew).getByText("NCS")).toBeTruthy();
    expect(within(noNew).getByText("Nada novo")).toBeTruthy();
    expect(within(noNew).queryByRole("link")).toBeNull();
  });

  it("renders the empty-outcomes copy when no label is followed", async () => {
    mocked.consolidate.mockResolvedValue({ outcomes: [] });

    await runConsolidate();

    expect(await screen.findByText("Consolidação concluída.")).toBeTruthy();
    expect(screen.getByText("Nenhuma gravadora cadastrada ainda.")).toBeTruthy();
    expect(screen.queryAllByTestId("consolidate-outcome-row")).toHaveLength(0);
  });

  it("renders the partial-failure message and failed row stage and error detail on 502", async () => {
    const outcomes: ConsolidateOutcome[] = [
      {
        label: "Monstercat",
        status: "failed",
        newTrackCount: 1,
        playlistId: "playlist-1",
        failedStage: "playlist_add",
        error: { code: "upstream_error", detail: "The upstream service failed to respond." },
      },
      {
        label: "NCS",
        status: "no_new_tracks",
        newTrackCount: 0,
        playlistId: null,
        failedStage: null,
        error: null,
      },
    ];
    mocked.consolidate.mockRejectedValue(
      new ApiError(502, "partial_failure", "Some labels failed to consolidate.", outcomes),
    );

    await runConsolidate();

    expect(await screen.findByText("Algumas gravadoras falharam ao consolidar.")).toBeTruthy();
    expect(screen.queryByText("Consolidação concluída.")).toBeNull();
    const rows = screen.getAllByTestId("consolidate-outcome-row");
    expect(rows).toHaveLength(2);
    const failed = rows[0];
    expect(within(failed).getByText("Monstercat")).toBeTruthy();
    expect(within(failed).getByText("adição de faixas à playlist")).toBeTruthy();
    expect(within(failed).getByText("The upstream service failed to respond.")).toBeTruthy();
    expect(within(rows[1]).getByText("Nada novo")).toBeTruthy();
  });

  it("shows the connect flow on a 401 unauthenticated error", async () => {
    mocked.consolidate.mockRejectedValue(
      new ApiError(401, "unauthenticated", "Authentication is required."),
    );

    await runConsolidate();

    expect(await screen.findByTestId("connect-spotify")).toBeTruthy();
  });

  it("shows the in-progress message on a 409 conflict error", async () => {
    mocked.consolidate.mockRejectedValue(
      new ApiError(
        409,
        "conflict",
        "The request conflicts with the current state of the resource.",
      ),
    );

    await runConsolidate();

    expect(await screen.findByText("Já existe uma consolidação em andamento.")).toBeTruthy();
    expect(screen.queryByTestId("connect-spotify")).toBeNull();
  });
});
