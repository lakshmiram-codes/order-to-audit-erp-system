import fs from 'node:fs';
import path from 'node:path';
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

const rootEnvExists = fs.existsSync(path.resolve(__dirname, '../.env'));

export default defineConfig({
  plugins: [react()],
  envDir: rootEnvExists ? '..' : '.',
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
      },
    },
  },
});
