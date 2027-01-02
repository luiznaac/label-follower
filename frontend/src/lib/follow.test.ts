import { describe, expect, it } from "vitest";
import { ApiError } from "../api/client.ts";
import { followErrorMessage, followErrorState } from "./follow.ts";

describe("followErrorState", () => {
  it("maps bounded error codes to the follow screen states", () => {
    expect(followErrorState("invalid_argument")).toBe("invalid");
    expect(followErrorState("resource_not_found")).toBe("unknown");
    expect(followErrorState("upstream_error")).toBe("upstream");
    expect(followErrorState("upstream_invalid_payload")).toBe("upstream");
    expect(followErrorState("something_else")).toBe("error");
    expect(followErrorState(null)).toBe("error");
  });
});

describe("followErrorMessage", () => {
  it("renders pt-BR messages for malformed input, unknown track, upstream and connectivity failures", () => {
    expect(followErrorMessage(new ApiError(400, "invalid_argument", "Invalid"))).toBe(
      "Entrada inválida. Informe um ISRC ou um link de faixa do Spotify.",
    );
    expect(followErrorMessage(new ApiError(404, "resource_not_found", "Not found"))).toBe(
      "Faixa não encontrada no Spotify.",
    );
    expect(followErrorMessage(new ApiError(502, "upstream_error", "Upstream failed"))).toBe(
      "Não foi possível consultar o Spotify agora. Tente novamente.",
    );
    expect(followErrorMessage(new TypeError("Failed to fetch"))).toBe(
      "Não foi possível conectar ao servidor. Tente novamente.",
    );
  });
});
