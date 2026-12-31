import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

export default defineConfig({
  base: "/dashboard/",
  plugins: [react()],
  build: {
    outDir: "../gateway/src/main/resources/static/dashboard",
    emptyOutDir: true,
  },
  server: {
    port: 4174,
    strictPort: true,
    proxy: {
      "/dashboard-api": "http://localhost:8080",
    },
  },
});
