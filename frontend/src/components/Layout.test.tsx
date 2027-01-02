// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, describe, expect, it } from "vitest";
import { Layout } from "./Layout.tsx";

afterEach(() => {
  cleanup();
});

describe("Layout", () => {
  it("exposes the Soundeo page in the nav", () => {
    render(
      <MemoryRouter>
        <Layout />
      </MemoryRouter>,
    );

    const link = screen.getByRole("link", { name: "Soundeo" });
    expect(link.getAttribute("href")).toBe("/soundeo");
  });

  it("exposes the Seguir page in the nav and drops the Explorer entry", () => {
    render(
      <MemoryRouter>
        <Layout />
      </MemoryRouter>,
    );

    const link = screen.getByRole("link", { name: "Seguir" });
    expect(link.getAttribute("href")).toBe("/follow");
    expect(screen.queryByRole("link", { name: "Explorar" })).toBeNull();
  });
});
