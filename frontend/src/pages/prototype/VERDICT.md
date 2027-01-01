# Soundeo split — prototype verdicts

Throwaway branch. Questions settled by the prototype rounds:

1. **Split page layout** — three variants on `/prototype/split`.
   **Winner: B — Quadro em duas colunas.** Two-column outcome board (green "No Soundeo"
   column with per-track Soundeo link pills, muted "Fora do Soundeo" column), amber
   unresolved tray on top, playlist config collapsed above the board.
2. **Playlist config surface** — three variants on `/prototype/soundeo-config`, inside
   the winning board.
   **Winner: B — Modal.** Summary row of configured playlists (names + track counts) with
   a "Configurar playlists" button opening a dialog of three ID/URL fields, each showing
   live Spotify lookup status (`Verificando no Spotify…` → `✓ name · N faixas` / red
   error), duplicate-ID detection, Save disabled until all three are valid and distinct.

Both routes are gated behind dev only (`import.meta.env.PROD` hides the switcher) and carry
stub data; no backend calls.
