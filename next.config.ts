import type { NextConfig } from "next";

const nextConfig: NextConfig = {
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
