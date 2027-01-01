import { defineConfig } from "vitest/config";

// src/lib/** holds the pure logic, src/api/** covers the fetch adapter's ProblemDetail parsing,
// vite.config.test.ts pins the dev server's port wiring, and src/**/*.test.tsx are jsdom render
// tests that opt in with a `// @vitest-environment jsdom` docblock.
export default defineConfig({
  test: {
    include: [
      "src/lib/**/*.test.ts",
      "src/api/**/*.test.ts",
      "src/**/*.test.tsx",
      "vite.config.test.ts",
    ],
    environment: "node",
  },
});
