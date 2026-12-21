import tailwindcss from '@tailwindcss/vite';
import { defineConfig } from 'vite';

const apiProxy = { '/api': process.env.LIFEOS_DEV_API_ORIGIN ?? 'http://127.0.0.1:8090' };

export default defineConfig({
  plugins: [tailwindcss()],
  oxc: { jsx: { runtime: 'automatic' } },
  server: {
    host: '127.0.0.1',
    proxy: apiProxy,
  },
  preview: { proxy: apiProxy },
});
