import { defineConfig } from '@playwright/test';

const port = Number(process.env.LIFEOS_LIVE_FRONTEND_PORT ?? 4181);
const url = `http://127.0.0.1:${port}`;

export default defineConfig({
  testDir: './live',
  use: { baseURL: url, viewport: { width: 390, height: 844 } },
  webServer: {
    command: `npm run preview -- --host 127.0.0.1 --port ${port} --strictPort`,
    url,
  },
});
