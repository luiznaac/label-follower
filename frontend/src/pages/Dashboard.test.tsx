// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { Dashboard } from "./Dashboard.tsx";

const mocked = vi.hoisted(() => ({
  getSpotifyStatus: vi.fn(),
}));

vi.mock(import("../api/client.ts"), async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    api: {
      ...actual.api,
      getSpotifyStatus: mocked.getSpotifyStatus,
    },
  };
});

beforeEach(() => {
  mocked.getSpotifyStatus.mockReset();
  mocked.getSpotifyStatus.mockResolvedValue({ connected: true, hasPlaylistReadScopes: true });
});

afterEach(() => {
  cleanup();
});

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <Dashboard />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("Dashboard", () => {
  it("describes following a label from a track and links to the follow screen", async () => {
    renderPage();

    expect(await screen.findByTestId("dashboard-title")).toBeTruthy();
    expect(screen.getByText(/Parta de uma faixa/)).toBeTruthy();
    expect(screen.getByText(/siga o selo/)).toBeTruthy();

    const link = screen.getByRole("link", { name: /Seguir/ });
    expect(link.getAttribute("href")).toBe("/follow");
    expect(screen.queryByRole("link", { name: /Explorar/ })).toBeNull();
  });
});
