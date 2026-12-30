import { defineConfig } from "vite";

export default defineConfig({
  base: "/_koi/",
  build: {
    outDir: "../gateway/src/main/resources/static/_koi",
    emptyOutDir: true,
  },
  server: {
    port: 4173,
    strictPort: true,
    proxy: {
      "/_koi/challenges": "http://localhost:8080",
    },
  },
});
