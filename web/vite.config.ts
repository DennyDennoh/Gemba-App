import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import { VitePWA } from "vite-plugin-pwa";

export default defineConfig({
  base: "./",
  plugins: [
    react(),
    VitePWA({
      registerType: "autoUpdate",
      includeAssets: ["gemba-icon.png", "kengen-logo.png", "pwa-192x192.png", "pwa-512x512.png"],
      manifest: {
        name: "Gemba",
        short_name: "Gemba",
        description: "KenGen Staff Task Board",
        start_url: "./",
        scope: "./",
        display: "standalone",
        background_color: "#F6F6F6",
        theme_color: "#F96400",
        icons: [
          {
            src: "./gemba-icon.png",
            sizes: "400x400",
            type: "image/png",
            purpose: "any maskable",
          },
          {
            src: "./pwa-192x192.png",
            sizes: "192x192",
            type: "image/png",
            purpose: "any maskable",
          },
          {
            src: "./pwa-512x512.png",
            sizes: "512x512",
            type: "image/png",
            purpose: "any maskable",
          },
        ],
      },
      workbox: {
        globPatterns: ["**/*.{js,css,html,png,webmanifest}"],
        navigateFallback: "./index.html",
      },
    }),
  ],
});
