import { ApiError } from "../api/client.ts";

export type FollowErrorState = "invalid" | "unknown" | "upstream" | "connectivity" | "error";

const MESSAGES: Record<FollowErrorState, string> = {
  invalid: "Entrada inválida. Informe um ISRC ou um link de faixa do Spotify.",
  unknown: "Faixa não encontrada no Spotify.",
  upstream: "Não foi possível consultar o Spotify agora. Tente novamente.",
  connectivity: "Não foi possível conectar ao servidor. Tente novamente.",
  error: "Não foi possível concluir a ação. Tente novamente.",
};

export const INVALID_TRACK_INPUT_MESSAGE = MESSAGES.invalid;

export function followErrorState(code: string | null): FollowErrorState {
  if (code === "invalid_argument") return "invalid";
  if (code === "resource_not_found") return "unknown";
  if (code === "upstream_error" || code === "upstream_invalid_payload") return "upstream";
  return "error";
}

export function followErrorMessage(error: unknown): string {
  if (error instanceof ApiError) return MESSAGES[followErrorState(error.code)];
  return MESSAGES.connectivity;
}
