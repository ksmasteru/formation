import { fileURLToPath, URL } from "node:url";
import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import tailwindcss from "@tailwindcss/vite";

export default defineConfig({
  plugins: [
    react(),
    tailwindcss(),
  ],
  // "@/components/ui/button": the shadcn/ui import paths (components.json, jsconfig.json)
  resolve: {
    alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) },
  },
  server: {
    // 5273, not Vite's 5173: DocuMind's dev server uses 5173 on the same Mac
    port: 5273,
    strictPort: true,
    // API calls go through the dev server, so the browser talks to one origin.
    // "backend" is the compose service name: Vite runs in the front_end container, where localhost is itself.
    proxy: {
      "/api": "http://backend:8080",
    },
  },
  // `npm run demo` serves the production build from the Mac (not Docker), so the backend is the
  // compose backend's host port.
  preview: {
    // the build can be shared through an ngrok tunnel (README, "Share the production build"); other
    // hostnames are refused by Vite. The backend also needs the tunnel's address in FRONT_END_URL (CORS)
    allowedHosts: [".ngrok-free.dev", ".ngrok-free.app", ".ngrok.app", ".ngrok.dev", ".ngrok.io"],
    proxy: {
      "/api": "http://localhost:8180",
    },
  },
});
