import type { RouteObject } from "react-router-dom";
import { Layout } from "./components/Layout.tsx";
import { Consolidate } from "./pages/Consolidate.tsx";
import { Dashboard } from "./pages/Dashboard.tsx";
import { Explorer } from "./pages/Explorer.tsx";
import { LabelCandidates } from "./pages/LabelCandidates.tsx";
import { Soundeo } from "./pages/Soundeo.tsx";
import { SpotifyCallback } from "./pages/SpotifyCallback.tsx";

export const routes: RouteObject[] = [
  {
    path: "/",
    element: <Layout />,
    children: [
      { index: true, element: <Dashboard /> },
      { path: "introspect", element: <Explorer /> },
      { path: "consolidate", element: <Consolidate /> },
      { path: "candidates", element: <LabelCandidates /> },
      { path: "soundeo", element: <Soundeo /> },
    ],
  },
  // OAuth redirect target — no chrome; exchanges the code then bounces to /consolidate.
  { path: "/callback", element: <SpotifyCallback /> },
];
