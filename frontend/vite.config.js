import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import process from 'node:process';

const apiTarget = process.env.API_PROXY_TARGET || 'http://localhost:8080';

// The dev server proxies the API and the WebSocket to Spring Boot on :8080,
// so the browser only ever talks to one origin and CORS never bites in development.
const proxy = {
  '/api': {
    target: apiTarget,
    changeOrigin: true,
  },
  '/ws': {
    target: apiTarget,
    changeOrigin: true,
    ws: true,
  },
};

export default defineConfig({
  plugins: [react()],
  server: { port: 5173, proxy },
  // `npm run build && npm run preview` serves the production bundle with the same
  // proxy - the only honest way to measure load speed on your own machine.
  preview: { port: 4173, proxy },
  define: {
    // sockjs-client expects a browser `global`.
    global: 'globalThis',
  },
  build: {
    outDir: 'dist',
    sourcemap: false,
    chunkSizeWarningLimit: 900,
    rollupOptions: {
      output: {
        // The map and the realtime transport are each large and each only
        // needed by part of the app, so they get their own long-lived chunks
        // instead of riding along in the entry bundle.
        manualChunks(id) {
          if (/node_modules\/(react|react-dom|react-router|react-router-dom)\//.test(id)) return 'react';
          if (/node_modules\/(leaflet|react-leaflet|@react-leaflet)\//.test(id)) return 'map';
          if (/node_modules\/(@stomp\/stompjs|sockjs-client)\//.test(id)) return 'realtime';
        },
      },
    },
  },
});
