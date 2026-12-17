import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

declare const process: { env: Record<string, string | undefined> };

const backend = process.env.FOODFLOW_BACKEND_URL ?? 'http://localhost:8080';
const proxy = {
  '/api/order-events': { target: backend, ws: true, changeOrigin: false },
  '/api': { target: backend, changeOrigin: false },
};

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true,
    proxy,
  },
  preview: {
    port: 4173,
    proxy,
  },
  test: {
    environment: 'node',
    include: ['src/**/*.test.ts'],
  },
});
