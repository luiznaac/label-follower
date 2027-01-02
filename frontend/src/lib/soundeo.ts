export type SoundeoRole = "source" | "inSoundeo" | "notInSoundeo";

export const SOUNDEO_ROLES: SoundeoRole[] = ["source", "inSoundeo", "notInSoundeo"];

export const ROLE_LABELS: Record<SoundeoRole, string> = {
  source: "Origem",
  inSoundeo: "No Soundeo",
  notInSoundeo: "Fora do Soundeo",
};

const URL_PATTERN = /open\.spotify\.com\/(?:intl-[a-z]+\/)?playlist\/([A-Za-z0-9]+)/i;
const RAW_ID_PATTERN = /^[A-Za-z0-9]{22}$/;

export function parsePlaylistId(raw: string): string | null {
  const value = raw.trim();
  if (!value) return null;
  const url = value.match(URL_PATTERN);
  if (url?.[1] && RAW_ID_PATTERN.test(url[1])) return url[1];
  if (RAW_ID_PATTERN.test(value)) return value;
  return null;
}

export function duplicateRoles(
  ids: Record<SoundeoRole, string | null>,
): Partial<Record<SoundeoRole, SoundeoRole>> {
  const result: Partial<Record<SoundeoRole, SoundeoRole>> = {};
  for (const role of SOUNDEO_ROLES) {
    const id = ids[role];
    if (!id) continue;
    const other = SOUNDEO_ROLES.find((candidate) => candidate !== role && ids[candidate] === id);
    if (other) result[role] = other;
  }
  return result;
}

const REASON_LABELS: Record<string, string> = {
  transport_failure: "Falha de conexão com o Soundeo",
  unparseable_page: "Resposta do Soundeo não pôde ser lida",
  upstream_status: "Erro no Soundeo",
  session_lost: "Sessão do Soundeo expirada",
  upstream_error: "Falha ao mover a faixa",
  permission_denied: "Sem permissão para mover a faixa",
  resource_not_found: "Playlist não encontrada",
  invalid_argument: "Argumento inválido",
};

export function soundeoReasonLabel(reason: string | null): string {
  if (reason && reason in REASON_LABELS) return REASON_LABELS[reason];
  return "Não foi possível verificar a faixa";
}
