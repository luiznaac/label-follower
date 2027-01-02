// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "../api/client.ts";
import type { SoundeoConfigResponse, SoundeoRunResponse } from "../api/types.ts";
import { Soundeo } from "./Soundeo.tsx";

const mocked = vi.hoisted(() => ({
  getSpotifyStatus: vi.fn(),
  getSoundeoConfig: vi.fn(),
  lookupSoundeoPlaylist: vi.fn(),
  saveSoundeoConfig: vi.fn(),
  getLatestSoundeoRun: vi.fn(),
  runSoundeoCheck: vi.fn(),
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
      getLatestSoundeoRun: mocked.getLatestSoundeoRun,
      runSoundeoCheck: mocked.runSoundeoCheck,
    },
  };
});

const sourceId = "4pX2kL9sQe7mN1vT8wYb3C";
const inSoundeoId = "7rB5nM3dF6hJ2kP9xQwZ4e";
const notInSoundeoId = "2sW8cV4gT1yH6uJ3zXaN7m";

const directory: Record<string, { id: string; name: string; trackCount: number }> = {
  [sourceId]: { id: sourceId, name: "pick", trackCount: 132 },
  [inSoundeoId]: { id: inSoundeoId, name: "in soundeo", trackCount: 57 },
  [notInSoundeoId]: { id: notInSoundeoId, name: "not in soundeo", trackCount: 75 },
};

const unconfigured: SoundeoConfigResponse = {
  configured: false,
  source: null,
  inSoundeo: null,
  notInSoundeo: null,
};

const configured: SoundeoConfigResponse = {
  configured: true,
  source: { id: sourceId, name: "pick", trackCount: 132 },
  inSoundeo: { id: inSoundeoId, name: "in soundeo", trackCount: 57 },
  notInSoundeo: { id: notInSoundeoId, name: "not in soundeo", trackCount: 75 },
};

const completedRun: SoundeoRunResponse = {
  id: 11,
  status: "complete",
  counts: { inSoundeo: 1, notInSoundeo: 1, unresolved: 0 },
  outcomes: [
    {
      spotifyId: "track-in",
      name: "One Night",
      artists: ["Technogen"],
      outcome: "in_soundeo",
      soundeoUrl: "https://soundeo.example/track/1.html",
      reason: null,
    },
    {
      spotifyId: "track-out",
      name: "Missing Song",
      artists: ["Other Artist"],
      outcome: "not_in_soundeo",
      soundeoUrl: null,
      reason: null,
    },
  ],
};

beforeEach(() => {
  mocked.getSpotifyStatus.mockReset();
  mocked.getSoundeoConfig.mockReset();
  mocked.lookupSoundeoPlaylist.mockReset();
  mocked.saveSoundeoConfig.mockReset();
  mocked.getLatestSoundeoRun.mockReset();
  mocked.runSoundeoCheck.mockReset();
  mocked.getSpotifyStatus.mockResolvedValue({ connected: true, hasPlaylistReadScopes: true });
  mocked.getSoundeoConfig.mockResolvedValue(unconfigured);
  mocked.getLatestSoundeoRun.mockResolvedValue({ run: null });
  mocked.lookupSoundeoPlaylist.mockImplementation(async (id: string) => {
    const entry = directory[id];
    if (!entry)
      throw new ApiError(404, "resource_not_found", "The requested resource was not found.");
    return entry;
  });
  mocked.saveSoundeoConfig.mockResolvedValue(configured);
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
  await user.click(await screen.findByRole("button", { name: "Configurar playlists" }));
  return { user, dialog: await screen.findByRole("dialog") };
}

async function fillField(
  user: ReturnType<typeof userEvent.setup>,
  dialog: HTMLElement,
  label: string,
  value: string,
) {
  const input = within(dialog).getByLabelText(label);
  await user.click(input);
  await user.paste(value);
}

describe("Soundeo page", () => {
  it("renders the heading, blocks the run action when unconfigured and explains why", async () => {
    renderPage();

    expect(screen.getByRole("heading", { name: "Triagem Soundeo" })).toBeTruthy();
    const runButton = await screen.findByTestId("soundeo-run-button");
    expect((runButton as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText("Configure as playlists antes de rodar a triagem.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Configurar playlists" })).toBeTruthy();
    expect(mocked.getSoundeoConfig).toHaveBeenCalled();
  });

  it("shows the reconnect prompt when connected without the playlist read scopes", async () => {
    mocked.getSpotifyStatus.mockResolvedValue({ connected: true, hasPlaylistReadScopes: false });

    renderPage();

    expect(
      await screen.findByText(
        "Sua conexão com o Spotify não tem permissão para ler playlists. Reconecte para continuar.",
      ),
    ).toBeTruthy();
    expect(screen.getByTestId("connect-spotify")).toBeTruthy();
    expect(mocked.getSoundeoConfig).not.toHaveBeenCalled();
  });

  it("renders the configured summary row with live names and track counts", async () => {
    mocked.getSoundeoConfig.mockResolvedValue(configured);

    renderPage();

    const source = await screen.findByTestId("soundeo-summary-source");
    expect(within(source).getByText("pick")).toBeTruthy();
    expect(within(source).getByText("· 132 faixas")).toBeTruthy();
    const inSoundeo = screen.getByTestId("soundeo-summary-inSoundeo");
    expect(within(inSoundeo).getByText("in soundeo")).toBeTruthy();
    expect(within(inSoundeo).getByText("· 57 faixas")).toBeTruthy();
    expect((screen.getByTestId("soundeo-run-button") as HTMLButtonElement).disabled).toBe(false);
  });

  it("shows an attention marker for a configured playlist that fails to resolve", async () => {
    mocked.getSoundeoConfig.mockResolvedValue({
      ...configured,
      inSoundeo: { id: inSoundeoId, name: null, trackCount: null },
    });

    renderPage();

    const inSoundeo = await screen.findByTestId("soundeo-summary-inSoundeo");
    expect(within(inSoundeo).getByText(inSoundeoId)).toBeTruthy();
    expect(within(inSoundeo).getByText("· não foi possível verificar")).toBeTruthy();
  });

  it("resolves a pasted playlist URL live with a checking transition to name and count", async () => {
    let resolveLookup: (value: { id: string; name: string; trackCount: number }) => void = () => {};
    mocked.lookupSoundeoPlaylist.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveLookup = resolve;
        }),
    );

    renderPage();
    const { user, dialog } = await openModal();

    await fillField(
      user,
      dialog,
      "Origem",
      `https://open.spotify.com/playlist/${sourceId}?si=abc123`,
    );

    expect(await within(dialog).findByText("Verificando no Spotify…")).toBeTruthy();
    expect(mocked.lookupSoundeoPlaylist).toHaveBeenCalledWith(sourceId);

    resolveLookup({ id: sourceId, name: "pick", trackCount: 132 });

    expect(await within(dialog).findByText("✓ pick · 132 faixas")).toBeTruthy();
  });

  it("flags unparseable input inline without calling the lookup", async () => {
    renderPage();
    const { user, dialog } = await openModal();

    await fillField(user, dialog, "Origem", "not-a-playlist");

    expect(
      await within(dialog).findByText("✗ ID inválido — cole um ID ou URL do Spotify."),
    ).toBeTruthy();
    expect(mocked.lookupSoundeoPlaylist).not.toHaveBeenCalled();
  });

  it("flags a playlist that is not found or inaccessible inline", async () => {
    mocked.lookupSoundeoPlaylist.mockRejectedValue(
      new ApiError(404, "resource_not_found", "The requested resource was not found."),
    );

    renderPage();
    const { user, dialog } = await openModal();

    await fillField(user, dialog, "Origem", sourceId);

    expect(
      await within(dialog).findByText("✗ Playlist não encontrada ou sem acesso."),
    ).toBeTruthy();
  });

  it("flags an inaccessible playlist reported as permission_denied inline", async () => {
    mocked.lookupSoundeoPlaylist.mockRejectedValue(
      new ApiError(403, "permission_denied", "Permission to perform this action was denied."),
    );

    renderPage();
    const { user, dialog } = await openModal();

    await fillField(user, dialog, "Origem", sourceId);

    expect(
      await within(dialog).findByText("✗ Playlist não encontrada ou sem acesso."),
    ).toBeTruthy();
  });

  it("flags duplicate ids, keeps save disabled until all resolve and distinct, then saves", async () => {
    renderPage();
    const { user, dialog } = await openModal();
    const saveButton = within(dialog).getByRole("button", {
      name: "Salvar playlists",
    }) as HTMLButtonElement;
    expect(saveButton.disabled).toBe(true);

    await fillField(user, dialog, "Origem", sourceId);
    expect(await within(dialog).findByText("✓ pick · 132 faixas")).toBeTruthy();
    expect(saveButton.disabled).toBe(true);

    await fillField(user, dialog, "No Soundeo", sourceId);
    expect(await within(dialog).findByText("✗ ID repetido com “Origem”")).toBeTruthy();
    expect(within(dialog).getByText("✗ ID repetido com “No Soundeo”")).toBeTruthy();
    expect(saveButton.disabled).toBe(true);

    await user.clear(within(dialog).getByLabelText("No Soundeo"));
    await fillField(user, dialog, "No Soundeo", inSoundeoId);
    expect(await within(dialog).findByText("✓ in soundeo · 57 faixas")).toBeTruthy();
    expect(saveButton.disabled).toBe(true);

    await fillField(user, dialog, "Fora do Soundeo", notInSoundeoId);
    expect(await within(dialog).findByText("✓ not in soundeo · 75 faixas")).toBeTruthy();
    await waitFor(() => expect(saveButton.disabled).toBe(false));

    await user.click(saveButton);

    await waitFor(() => {
      expect(mocked.saveSoundeoConfig).toHaveBeenCalledWith({
        sourcePlaylistId: sourceId,
        inSoundeoPlaylistId: inSoundeoId,
        notInSoundeoPlaylistId: notInSoundeoId,
      });
    });
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(await screen.findByText("Playlists salvas.")).toBeTruthy();
    const source = await screen.findByTestId("soundeo-summary-source");
    expect(within(source).getByText("pick")).toBeTruthy();
  });

  it("cancels without saving and discards the edits on reopen", async () => {
    mocked.getSoundeoConfig.mockResolvedValue(configured);

    renderPage();
    const { user, dialog } = await openModal();
    const sourceInput = within(dialog).getByLabelText("Origem") as HTMLInputElement;
    expect(sourceInput.value).toBe(sourceId);

    await user.clear(sourceInput);
    await fillField(user, dialog, "Origem", notInSoundeoId);
    await user.click(within(dialog).getByRole("button", { name: "Cancelar" }));

    expect(mocked.saveSoundeoConfig).not.toHaveBeenCalled();
    expect(screen.queryByRole("dialog")).toBeNull();

    await user.click(screen.getByRole("button", { name: "Configurar playlists" }));
    const reopened = await screen.findByRole("dialog");
    expect((within(reopened).getByLabelText("Origem") as HTMLInputElement).value).toBe(sourceId);
  });

  it("shows the latest persisted board on load with columns, counts and Soundeo link pills", async () => {
    mocked.getSoundeoConfig.mockResolvedValue(configured);
    mocked.getLatestSoundeoRun.mockResolvedValue({ run: completedRun });

    renderPage();

    const board = await screen.findByTestId("soundeo-result-board");
    expect(within(board).getByText("No Soundeo")).toBeTruthy();
    expect(within(board).getByText("Fora do Soundeo")).toBeTruthy();
    expect(within(board).getByTestId("soundeo-count-in").textContent).toContain("1 no Soundeo");
    expect(within(board).getByTestId("soundeo-count-out").textContent).toContain(
      "1 fora do Soundeo",
    );
    expect(within(board).getByTestId("soundeo-count-unresolved").textContent).toContain(
      "0 não verificadas",
    );

    const inRow = within(board).getByTestId("soundeo-in-row");
    expect(within(inRow).getByText("One Night")).toBeTruthy();
    expect(within(inRow).getByText("Technogen")).toBeTruthy();
    const link = within(inRow).getByRole("link", { name: "Abrir no Soundeo" });
    expect(link.getAttribute("href")).toBe("https://soundeo.example/track/1.html");

    const outRow = within(board).getByTestId("soundeo-out-row");
    expect(within(outRow).getByText("Missing Song")).toBeTruthy();
    expect(within(outRow).queryByRole("link")).toBeNull();

    const tray = within(board).getByTestId("soundeo-unresolved-tray");
    expect(within(tray).getByText("Nenhuma faixa pendente.")).toBeTruthy();
    expect(within(tray).getByTestId("soundeo-tray-count").textContent).toBe("0");
  });

  it("shows an unresolved track with its reason in the amber tray", async () => {
    mocked.getSoundeoConfig.mockResolvedValue(configured);
    mocked.getLatestSoundeoRun.mockResolvedValue({
      run: {
        ...completedRun,
        counts: { inSoundeo: 1, notInSoundeo: 1, unresolved: 1 },
        outcomes: [
          ...completedRun.outcomes,
          {
            spotifyId: "track-unresolved",
            name: "Broken Lookup",
            artists: ["Broken Artist"],
            outcome: "unresolved",
            soundeoUrl: null,
            reason: "unparseable_page",
          },
        ],
      },
    });

    renderPage();

    const tray = await screen.findByTestId("soundeo-unresolved-tray");
    const row = within(tray).getByTestId("soundeo-unresolved-row");
    expect(within(row).getByText("Broken Lookup")).toBeTruthy();
    expect(within(row).getByText("Broken Artist")).toBeTruthy();
    expect(within(row).getByText("Resposta do Soundeo não pôde ser lida")).toBeTruthy();
    expect(
      within(tray).getByText(
        "As faixas não verificadas continuam na pick; rode de novo para tentar.",
      ),
    ).toBeTruthy();
    expect(within(tray).getByTestId("soundeo-tray-count").textContent).toBe("1");
    expect(screen.getByTestId("soundeo-count-unresolved").textContent).toContain(
      "1 não verificadas",
    );
  });

  it("shows the reconnect prompt when a run fails for missing scope", async () => {
    mocked.getSoundeoConfig.mockResolvedValue(configured);
    mocked.runSoundeoCheck.mockRejectedValue(
      new ApiError(403, "insufficient_scope", "The Spotify connection is missing required scopes."),
    );

    renderPage();
    const user = userEvent.setup();
    const button = await screen.findByTestId("soundeo-run-button");
    await waitFor(() => expect((button as HTMLButtonElement).disabled).toBe(false));
    await user.click(button);

    const prompt = await screen.findByTestId("soundeo-run-reconnect");
    expect(
      within(prompt).getByText(
        "Sua conexão com o Spotify precisa ser reconectada para rodar a triagem.",
      ),
    ).toBeTruthy();
    expect(within(prompt).getByTestId("connect-spotify")).toBeTruthy();
  });

  it("shows the reconnect prompt when a run fails with an expired Spotify login", async () => {
    mocked.getSoundeoConfig.mockResolvedValue(configured);
    mocked.runSoundeoCheck.mockRejectedValue(
      new ApiError(401, "unauthenticated", "Authentication is required."),
    );

    renderPage();
    const user = userEvent.setup();
    const button = await screen.findByTestId("soundeo-run-button");
    await waitFor(() => expect((button as HTMLButtonElement).disabled).toBe(false));
    await user.click(button);

    const prompt = await screen.findByTestId("soundeo-run-reconnect");
    expect(
      within(prompt).getByText(
        "Sua conexão com o Spotify precisa ser reconectada para rodar a triagem.",
      ),
    ).toBeTruthy();
    expect(within(prompt).getByTestId("connect-spotify")).toBeTruthy();
  });

  it("shows a busy run button while the synchronous check executes and renders the board on completion", async () => {
    mocked.getSoundeoConfig.mockResolvedValue(configured);
    let resolveRun: (value: SoundeoRunResponse) => void = () => {};
    mocked.runSoundeoCheck.mockImplementationOnce(
      () =>
        new Promise<SoundeoRunResponse>((resolve) => {
          resolveRun = resolve;
        }),
    );

    renderPage();
    const user = userEvent.setup();
    const button = (await screen.findByTestId("soundeo-run-button")) as HTMLButtonElement;
    await waitFor(() => expect(button.disabled).toBe(false));

    await user.click(button);

    expect(button.disabled).toBe(true);
    expect(button.textContent).toBe("Rodando triagem…");

    resolveRun(completedRun);

    expect(await screen.findByTestId("soundeo-result-board")).toBeTruthy();
    await waitFor(() => {
      expect(button.disabled).toBe(false);
      expect(button.textContent).toBe("Rodar triagem");
    });
    expect(mocked.runSoundeoCheck).toHaveBeenCalledTimes(1);
    expect(screen.getByTestId("soundeo-count-in").textContent).toContain("1 no Soundeo");
  });

  it("shows the conflict message when a run is already in progress", async () => {
    mocked.getSoundeoConfig.mockResolvedValue(configured);
    mocked.runSoundeoCheck.mockRejectedValue(
      new ApiError(
        409,
        "conflict",
        "The request conflicts with the current state of the resource.",
      ),
    );

    renderPage();
    const user = userEvent.setup();
    const button = await screen.findByTestId("soundeo-run-button");
    await waitFor(() => expect((button as HTMLButtonElement).disabled).toBe(false));
    await user.click(button);

    const conflict = await screen.findByTestId("soundeo-run-conflict");
    expect(conflict.textContent).toBe("Já existe uma triagem em andamento.");
  });

  it("shows the Soundeo unavailable message when the run fails on Soundeo credentials", async () => {
    mocked.getSoundeoConfig.mockResolvedValue(configured);
    mocked.runSoundeoCheck.mockRejectedValue(
      new ApiError(502, "soundeo_unavailable", "The Soundeo service is unavailable."),
    );

    renderPage();
    const user = userEvent.setup();
    const button = await screen.findByTestId("soundeo-run-button");
    await waitFor(() => expect((button as HTMLButtonElement).disabled).toBe(false));
    await user.click(button);

    const unavailable = await screen.findByTestId("soundeo-run-unavailable");
    expect(unavailable.textContent).toBe(
      "O Soundeo está indisponível ou as credenciais foram rejeitadas.",
    );
  });
});
