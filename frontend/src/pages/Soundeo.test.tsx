// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "../api/client.ts";
import type { SoundeoConfigResponse } from "../api/types.ts";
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

beforeEach(() => {
  mocked.getSpotifyStatus.mockReset();
  mocked.getSoundeoConfig.mockReset();
  mocked.lookupSoundeoPlaylist.mockReset();
  mocked.saveSoundeoConfig.mockReset();
  mocked.getSpotifyStatus.mockResolvedValue({ connected: true, hasPlaylistReadScopes: true });
  mocked.getSoundeoConfig.mockResolvedValue(unconfigured);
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
});
