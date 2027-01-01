// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "../api/client.ts";
import type {
  SoundeoConfigRequest,
  SoundeoConfigResponse,
  SoundeoPlaylistLookupResponse,
} from "../api/types.ts";
import { Soundeo } from "./Soundeo.tsx";

const mocked = vi.hoisted(() => ({
  getSpotifyStatus: vi.fn(),
  getSoundeoConfig: vi.fn(),
  lookupSoundeoPlaylist: vi.fn(),
  saveSoundeoConfig: vi.fn(),
}));

vi.mock(import("../api/client.ts"), async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    api: {
      ...actual.api,
      getSpotifyStatus: mocked.getSpotifyStatus,
      getSoundeoConfig: mocked.getSoundeoConfig,
      lookupSoundeoPlaylist: mocked.lookupSoundeoPlaylist,
      saveSoundeoConfig: mocked.saveSoundeoConfig,
    },
  };
});

const SOURCE_ID = "4pX2kL9sQe7mN1vT8wYb3C";
const IN_ID = "7rB5nM3dF6hJ2kP9xQwZ4e";
const NOT_IN_ID = "2sW8cV4gT1yH6uJ3zXaN7m";

const directory: Record<string, SoundeoPlaylistLookupResponse> = {
  [SOURCE_ID]: { id: SOURCE_ID, name: "pick", trackCount: 132 },
  [IN_ID]: { id: IN_ID, name: "in soundeo", trackCount: 57 },
  [NOT_IN_ID]: { id: NOT_IN_ID, name: "not in soundeo", trackCount: 75 },
};

const unconfigured: SoundeoConfigResponse = {
  configured: false,
  source: null,
  inSoundeo: null,
  notInSoundeo: null,
};

const configured: SoundeoConfigResponse = {
  configured: true,
  source: directory[SOURCE_ID],
  inSoundeo: directory[IN_ID],
  notInSoundeo: directory[NOT_IN_ID],
};

let currentConfig: SoundeoConfigResponse = unconfigured;

beforeEach(() => {
  currentConfig = unconfigured;
  mocked.getSpotifyStatus.mockReset();
  mocked.getSoundeoConfig.mockReset();
  mocked.lookupSoundeoPlaylist.mockReset();
  mocked.saveSoundeoConfig.mockReset();
  mocked.getSpotifyStatus.mockResolvedValue({
    connected: true,
    hasPlaylistReadScopes: true,
  });
  mocked.getSoundeoConfig.mockImplementation(async () => currentConfig);
  mocked.lookupSoundeoPlaylist.mockImplementation(async (id: string) => {
    const found = directory[id];
    if (!found) {
      throw new ApiError(404, "resource_not_found", "The requested resource was not found.");
    }
    return found;
  });
  mocked.saveSoundeoConfig.mockImplementation(async (body: SoundeoConfigRequest) => {
    currentConfig = {
      configured: true,
      source: directory[body.sourcePlaylistId] ?? null,
      inSoundeo: directory[body.inSoundeoPlaylistId] ?? null,
      notInSoundeo: directory[body.notInSoundeoPlaylistId] ?? null,
    };
    return currentConfig;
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
      <Soundeo />
    </QueryClientProvider>,
  );
}

async function openModal() {
  const user = userEvent.setup();
  renderPage();
  await user.click(await screen.findByRole("button", { name: "Configurar playlists" }));
  return user;
}

describe("Soundeo", () => {
  it("shows the pt-BR heading and blocks the run action with an explanation when unconfigured", async () => {
    renderPage();

    expect(await screen.findByRole("heading", { name: "Triagem Soundeo" })).toBeTruthy();
    expect(await screen.findByText("Playlists da triagem ainda não configuradas.")).toBeTruthy();
    const run = screen.getByTestId("soundeo-run") as HTMLButtonElement;
    expect(run.disabled).toBe(true);
    expect(screen.getByTestId("soundeo-unconfigured-message").textContent).toBe(
      "Configure as playlists antes de rodar a triagem.",
    );
  });

  it("prompts a one-time reconnect when connected but lacking the playlist read scopes", async () => {
    mocked.getSpotifyStatus.mockResolvedValue({
      connected: true,
      hasPlaylistReadScopes: false,
    });

    renderPage();

    const prompt = await screen.findByTestId("soundeo-reconnect");
    expect(within(prompt).getByTestId("connect-spotify")).toBeTruthy();
    expect(prompt.textContent).toContain("Reconecte uma vez");
    expect(mocked.getSoundeoConfig).not.toHaveBeenCalled();
  });

  it("renders the configured summary row with live names and track counts", async () => {
    currentConfig = configured;

    renderPage();

    expect(await screen.findByText("pick")).toBeTruthy();
    expect(screen.getByTestId("soundeo-summary-source").textContent).toBe("pick");
    expect(screen.getByTestId("soundeo-summary-inSoundeo").textContent).toBe("in soundeo");
    expect(screen.getByTestId("soundeo-summary-notInSoundeo").textContent).toBe("not in soundeo");
    expect(screen.getByText("· 132 faixas")).toBeTruthy();
    expect((screen.getByTestId("soundeo-run") as HTMLButtonElement).disabled).toBe(false);
  });

  it("shows the playlist id with an attention marker when its live lookup failed", async () => {
    currentConfig = {
      ...configured,
      inSoundeo: { id: IN_ID, name: null, trackCount: null },
    };

    renderPage();

    const summary = await screen.findByTestId("soundeo-summary-inSoundeo");
    expect(summary.textContent).toBe(`⚠ ${IN_ID}`);
  });

  it("resolves a pasted id with a checking transition then shows name and track count", async () => {
    let resolveLookup: ((value: SoundeoPlaylistLookupResponse) => void) | undefined;
    mocked.lookupSoundeoPlaylist.mockImplementation((id: string) => {
      if (id === SOURCE_ID) {
        return new Promise((resolve) => {
          resolveLookup = resolve;
        });
      }
      const found = directory[id];
      return found
        ? Promise.resolve(found)
        : Promise.reject(new ApiError(404, "resource_not_found", "x"));
    });

    const user = await openModal();
    await user.type(screen.getByTestId("soundeo-input-source"), SOURCE_ID);

    expect(screen.getByTestId("soundeo-status-source").textContent).toBe("Verificando no Spotify…");
    await waitFor(() => expect(resolveLookup).toBeDefined());
    await act(async () => {
      resolveLookup?.(directory[SOURCE_ID]);
    });

    await waitFor(() =>
      expect(screen.getByTestId("soundeo-status-source").textContent).toBe("✓ pick · 132 faixas"),
    );
    expect(mocked.lookupSoundeoPlaylist).toHaveBeenCalledWith(SOURCE_ID);
  });

  it("shows an inline error for unparseable input without calling the backend", async () => {
    const user = await openModal();
    await user.type(screen.getByTestId("soundeo-input-source"), "not-an-id");

    expect(screen.getByTestId("soundeo-status-source").textContent).toBe(
      "✗ ID inválido — cole um ID ou URL do Spotify.",
    );
    expect(mocked.lookupSoundeoPlaylist).not.toHaveBeenCalled();
    expect(
      (screen.getByRole("button", { name: "Salvar playlists" }) as HTMLButtonElement).disabled,
    ).toBe(true);
  });

  it("shows an inline not-found error when the lookup returns 404", async () => {
    const user = await openModal();
    await user.type(screen.getByTestId("soundeo-input-source"), "9kW4pR6tY2bN7mX3vC8hJ5");

    await waitFor(() =>
      expect(screen.getByTestId("soundeo-status-source").textContent).toBe(
        "✗ Playlist não encontrada ou sem acesso.",
      ),
    );
  });

  it("flags a duplicate id across fields and keeps save disabled", async () => {
    const user = await openModal();
    await user.type(screen.getByTestId("soundeo-input-source"), SOURCE_ID);
    await user.type(screen.getByTestId("soundeo-input-inSoundeo"), SOURCE_ID);
    await user.type(screen.getByTestId("soundeo-input-notInSoundeo"), NOT_IN_ID);

    await waitFor(() => expect(mocked.lookupSoundeoPlaylist).toHaveBeenCalledWith(SOURCE_ID));
    await waitFor(() =>
      expect(screen.getByTestId("soundeo-status-source").textContent).toBe(
        "✗ ID repetido com “No Soundeo”",
      ),
    );
    expect(screen.getByTestId("soundeo-status-inSoundeo").textContent).toBe(
      "✗ ID repetido com “Origem”",
    );
    expect(screen.getByTestId("soundeo-status-notInSoundeo").textContent).toBe(
      "✓ not in soundeo · 75 faixas",
    );
    expect(
      (screen.getByRole("button", { name: "Salvar playlists" }) as HTMLButtonElement).disabled,
    ).toBe(true);
  });

  it("enables save only after all three resolve distinctly and persists the ids", async () => {
    const user = await openModal();
    await user.type(screen.getByTestId("soundeo-input-source"), SOURCE_ID);
    await user.type(
      screen.getByTestId("soundeo-input-inSoundeo"),
      `https://open.spotify.com/playlist/${IN_ID}?si=abc`,
    );
    await user.type(screen.getByTestId("soundeo-input-notInSoundeo"), NOT_IN_ID);

    await waitFor(() =>
      expect(screen.getByTestId("soundeo-status-notInSoundeo").textContent).toBe(
        "✓ not in soundeo · 75 faixas",
      ),
    );
    const saveButton = screen.getByRole("button", {
      name: "Salvar playlists",
    }) as HTMLButtonElement;
    expect(saveButton.disabled).toBe(false);
    await user.click(saveButton);

    await waitFor(() =>
      expect(mocked.saveSoundeoConfig).toHaveBeenCalledWith({
        sourcePlaylistId: SOURCE_ID,
        inSoundeoPlaylistId: IN_ID,
        notInSoundeoPlaylistId: NOT_IN_ID,
      }),
    );
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(await screen.findByText("Playlists salvas.")).toBeTruthy();
    expect(screen.getByTestId("soundeo-summary-source").textContent).toBe("pick");
  });

  it("discards edits without saving when cancel is clicked", async () => {
    currentConfig = configured;
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByRole("button", { name: "Configurar playlists" }));
    await screen.findByTestId("soundeo-input-source");

    const sourceInput = screen.getByTestId("soundeo-input-source") as HTMLInputElement;
    await user.clear(sourceInput);
    await user.type(sourceInput, NOT_IN_ID);
    await user.click(screen.getByRole("button", { name: "Cancelar" }));

    expect(screen.queryByRole("dialog")).toBeNull();
    expect(mocked.saveSoundeoConfig).not.toHaveBeenCalled();
    await user.click(screen.getByRole("button", { name: "Configurar playlists" }));
    expect((screen.getByTestId("soundeo-input-source") as HTMLInputElement).value).toBe(SOURCE_ID);
  });
});
