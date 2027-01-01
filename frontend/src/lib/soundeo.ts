export type SoundeoRole = "source" | "inSoundeo" | "notInSoundeo";

export const SOUNDEO_ROLES: readonly SoundeoRole[] = ["source", "inSoundeo", "notInSoundeo"];

export const ROLE_LABEL: Record<SoundeoRole, string> = {
  source: "Origem",
  inSoundeo: "No Soundeo",
  notInSoundeo: "Fora do Soundeo",
};

const PLAYLIST_ID = /^[A-Za-z0-9]{22}$/;
const SPOTIFY_URL = /open\.spotify\.com\/(?:intl-[a-z]+\/)?playlist\/([A-Za-z0-9]+)/i;
const SPOTIFY_URI = /^spotify:playlist:([A-Za-z0-9]+)$/i;

export function extractPlaylistId(raw: string): string | null {
  const value = raw.trim();
  if (!value) return null;
  const candidate =
    value.match(SPOTIFY_URL)?.[1] ??
    value.match(SPOTIFY_URI)?.[1] ??
    (PLAYLIST_ID.test(value) ? value : null);
  return candidate && PLAYLIST_ID.test(candidate) ? candidate : null;
}

export function duplicateRoles(
  ids: Record<SoundeoRole, string | null>,
): Partial<Record<SoundeoRole, SoundeoRole>> {
  const duplicates: Partial<Record<SoundeoRole, SoundeoRole>> = {};
  for (const role of SOUNDEO_ROLES) {
    const id = ids[role];
    if (!id) continue;
    const other = SOUNDEO_ROLES.find((candidate) => candidate !== role && ids[candidate] === id);
    if (other) duplicates[role] = other;
  }
  return duplicates;
}
