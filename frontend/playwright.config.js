import { defineConfig, devices } from '@playwright/test';

export default defineConfig({
  testDir: './e2e',
  fullyParallel: false,
  workers: 1,
  timeout: 60000,
  globalTimeout: 180000,
  expect: { timeout: 10000 },
  reporter: [['list'], ['html', { open: 'never' }]],
  use: { baseURL: 'http://127.0.0.1:15173', reducedMotion: 'reduce', trace: 'retain-on-failure' },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
    { name: 'mobile-chromium', use: { ...devices['Pixel 7'] } },
  ],
  webServer: [
    {
      command: 'java -jar target/accommodation-finder.jar --spring.profiles.active=demo --server.port=18080 --app.geocoding.enabled=false --app.rate-limit.enabled=false',
      cwd: '../backend',
      env: { CORS_ORIGINS: 'http://127.0.0.1:15173' },
      url: 'http://127.0.0.1:18080/actuator/health',
      timeout: 90000,
      reuseExistingServer: false,
    },
    {
      command: 'npm run build && npm run preview -- --host 127.0.0.1 --port 15173 --strictPort',
      env: { API_PROXY_TARGET: 'http://127.0.0.1:18080' },
      url: 'http://127.0.0.1:15173',
      reuseExistingServer: false,
    },
  ],
});
