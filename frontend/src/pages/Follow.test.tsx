// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "../api/client.ts";
import type { FollowedLabel, ResolveLabelResponse } from "../api/types.ts";
import { Follow } from "./Follow.tsx";

const mocked = vi.hoisted(() => ({
  resolveLabel: vi.fn(),
  followLabel: vi.fn(),
  getFollowedLabels: vi.fn(),
}));

vi.mock(import("../api/client.ts"), async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    api: {
      ...actual.api,
      resolveLabel: mocked.resolveLabel,
      followLabel: mocked.followLabel,
      getFollowedLabels: mocked.getFollowedLabels,
    },
  };
});

const resolution: ResolveLabelResponse = {
  track: {
    isrc: "USNC10000001",
    name: "NCS Track One",
    spotifyId: "trk-ncs-1",
    artists: ["NCS Artist"],
  },
  label: {
    displayName: "NCS",
    aliases: ["NCS"],
    ownerKeys: ["ncs"],
    artists: ["artist-ncs"],
  },
  followed: false,
};

const followedNcs: FollowedLabel = {
  displayName: "NCS",
  aliases: ["NCS"],
  ownerKeys: ["ncs"],
  artists: ["artist-ncs"],
  recordedTrackCount: 2,
};

beforeEach(() => {
  mocked.resolveLabel.mockReset();
  mocked.followLabel.mockReset();
  mocked.getFollowedLabels.mockReset();
  mocked.getFollowedLabels.mockResolvedValue([]);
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
      <Follow />
    </QueryClientProvider>,
  );
}

async function resolveInput(value: string) {
  const user = userEvent.setup();
  renderPage();
  await user.type(await screen.findByTestId("track-input"), value);
  await user.click(screen.getByTestId("resolve-button"));
  return user;
}

describe("Follow", () => {
  it("renders the Seguir um selo heading and the dense step flow", async () => {
    renderPage();

    expect(await screen.findByTestId("follow-title")).toBeTruthy();
    expect(screen.getByTestId("follow-title").textContent).toBe("Seguir um selo");
    expect(screen.getByText("Identificar")).toBeTruthy();
    expect(screen.getByText("Confirmar")).toBeTruthy();
    expect(screen.getByText("Seguidos")).toBeTruthy();
  });

  it("resolves a preview, follows the label and refreshes the followed list", async () => {
    let followed: FollowedLabel[] = [];
    mocked.getFollowedLabels.mockImplementation(() => Promise.resolve(followed));
    mocked.resolveLabel.mockResolvedValue(resolution);
    mocked.followLabel.mockImplementation(() => {
      followed = [followedNcs];
      return Promise.resolve(followedNcs);
    });

    const user = await resolveInput("USNC10000001");

    expect(mocked.resolveLabel).toHaveBeenCalledWith("USNC10000001");
    const preview = await screen.findByTestId("resolve-preview");
    expect(within(preview).getByTestId("preview-label").textContent).toBe("NCS");
    expect(within(preview).getByTestId("preview-aliases").textContent).toBe("NCS");
    expect(within(preview).getByTestId("preview-owner-keys").textContent).toBe("ncs");
    expect(within(preview).getByTestId("preview-artists").textContent).toBe("NCS Artist");
    expect(screen.getByTestId("resolved-track").textContent).toContain("NCS Track One");
    expect(screen.getByTestId("follow-button").textContent).toBe("Seguir");

    await user.click(screen.getByTestId("follow-button"));

    expect(mocked.followLabel).toHaveBeenCalledWith("USNC10000001");
    expect((screen.getByTestId("follow-button") as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByTestId("follow-button").textContent).toBe("Já seguindo");
    await waitFor(() => {
      expect(screen.getAllByTestId("followed-row")).toHaveLength(1);
    });
    const row = screen.getByTestId("followed-row");
    expect(within(row).getByTestId("followed-label").textContent).toBe("NCS");
    expect(within(row).getByTestId("followed-aliases").textContent).toBe("NCS");
    expect(within(row).getByTestId("followed-owner-keys").textContent).toBe("ncs");
    expect(within(row).getByTestId("followed-count").textContent).toBe("2");
  });

  it("shows Já seguindo when the resolved label is already followed", async () => {
    mocked.resolveLabel.mockResolvedValue({ ...resolution, followed: true });

    await resolveInput("USNC10000001");

    const button = (await screen.findByTestId("follow-button")) as HTMLButtonElement;
    expect(button.textContent).toBe("Já seguindo");
    expect(button.disabled).toBe(true);
    expect(mocked.followLabel).not.toHaveBeenCalled();
  });

  it("renders the followed labels table on load with recorded track counts", async () => {
    mocked.getFollowedLabels.mockResolvedValue([
      {
        displayName: "Monstercat",
        aliases: ["Monstercat"],
        ownerKeys: ["monstercat"],
        artists: ["artist-monstercat"],
        recordedTrackCount: 2,
      },
      followedNcs,
    ]);

    renderPage();

    await waitFor(() => {
      expect(screen.getAllByTestId("followed-row")).toHaveLength(2);
    });
    const rows = screen.getAllByTestId("followed-row");
    expect(within(rows[0]).getByTestId("followed-label").textContent).toBe("Monstercat");
    expect(within(rows[0]).getByTestId("followed-count").textContent).toBe("2");
    expect(within(rows[1]).getByTestId("followed-label").textContent).toBe("NCS");
    expect(within(rows[1]).getByTestId("followed-count").textContent).toBe("2");
  });

  it("disables resolve and shows a pt-BR hint for malformed input", async () => {
    const user = userEvent.setup();
    renderPage();

    await user.type(await screen.findByTestId("track-input"), "not-a-track");

    const button = screen.getByTestId("resolve-button") as HTMLButtonElement;
    expect(button.disabled).toBe(true);
    expect(screen.getByTestId("track-input-hint").textContent).toBe(
      "Entrada inválida. Informe um ISRC ou um link de faixa do Spotify.",
    );
  });

  it("renders a pt-BR error for malformed input rejected by the backend", async () => {
    mocked.resolveLabel.mockRejectedValue(
      new ApiError(400, "invalid_argument", "The request contains an invalid argument."),
    );

    await resolveInput("USRC11700001");

    expect((await screen.findByTestId("follow-error")).textContent).toBe(
      "Entrada inválida. Informe um ISRC ou um link de faixa do Spotify.",
    );
  });

  it("renders a pt-BR error for an unknown track", async () => {
    mocked.resolveLabel.mockRejectedValue(
      new ApiError(404, "resource_not_found", "The requested resource was not found."),
    );

    await resolveInput("USXXX9900001");

    expect((await screen.findByTestId("follow-error")).textContent).toBe(
      "Faixa não encontrada no Spotify.",
    );
  });

  it("renders a pt-BR error for an upstream failure", async () => {
    mocked.resolveLabel.mockRejectedValue(
      new ApiError(502, "upstream_error", "The upstream service failed to respond."),
    );

    await resolveInput("USNC10000001");

    expect((await screen.findByTestId("follow-error")).textContent).toBe(
      "Não foi possível consultar o Spotify agora. Tente novamente.",
    );
  });

  it("renders a pt-BR error when the server is unreachable", async () => {
    mocked.resolveLabel.mockRejectedValue(new TypeError("Failed to fetch"));

    await resolveInput("USNC10000001");

    expect((await screen.findByTestId("follow-error")).textContent).toBe(
      "Não foi possível conectar ao servidor. Tente novamente.",
    );
  });
});
