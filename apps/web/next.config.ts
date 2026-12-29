import type { NextConfig } from "next";
import { fileURLToPath } from "node:url";

const standalone = process.env.NEXT_OUTPUT === "standalone";

const nextConfig: NextConfig = {
  ...(standalone
    ? {
        output: "standalone" as const,
        outputFileTracingRoot: fileURLToPath(new URL("../..", import.meta.url)),
      }
    : {}),
  allowedDevOrigins: ["fedora.local"],
  devIndicators: false,
  cacheComponents: true,
  partialPrefetching: true,
  experimental: {
    turbopackMemoryEviction: "full",
    turbopackGc: {
      rootTtlMs: 60 * 60 * 1000,
    },
  },
  turbopack: {
    resolveAlias: {
      // Use one ESM bundle so production chunks share Mediabunny's packet classes.
      mediabunny: {
        browser: "./node_modules/mediabunny/dist/bundles/mediabunny.mjs",
      },
    },
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
};

export default nextConfig;
