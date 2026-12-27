import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

const PUBLIC_PAGES = ['/', '/rooms/1', '/guides', '/cost', '/login', '/register', '/forgot-password', '/privacy', '/terms', '/no-such-page'];
const TENANT_PAGES = ['/start', '/checklist', '/favorites', '/bookings', '/messages', '/profile'];
const LANDLORD_PAGES = ['/dashboard', '/dashboard/rooms/new'];

/** Signs in through the API, so each test starts on the page it is about. */
async function signIn(page, email) {
  const response = await page.request.post('/api/auth/login', { data: { email, password: 'password123' } });
  expect(response.ok()).toBeTruthy();
  const { token } = await response.json();
  await page.addInitScript((saved) => localStorage.setItem('accomfinder.token', saved), token);
}

async function open(page, path) {
  await page.goto(path);
  await expect(page.locator('main h1, main h2').first()).toBeVisible();
  // The map keeps its placeholder until someone scrolls down to it.
  await expect(page.locator('.spinner, .skeleton:not(.map-column > *)')).toHaveCount(0);
  // Text that is still fading in would be measured as too faint.
  await page.waitForFunction(() => [...document.querySelectorAll('main [style*="opacity"]')]
    .every((element) => getComputedStyle(element).opacity === '1'));
}

/** No accessibility errors, and nothing wider than the screen. */
async function checkPages(page, paths) {
  // The booking journey runs at the same time with the same accounts. Its live updates
  // would open pop-ups that are still fading in while the page is measured.
  await page.route('**/ws/**', (route) => route.abort());
  for (const path of paths) {
    await open(page, path);
    const { violations } = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
      .analyze();
    const problems = violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(' ')).join(' | ')}`);
    expect.soft(problems, `accessibility of ${path}`).toEqual([]);
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    expect.soft(overflow, `sideways scrolling on ${path}`).toBeLessThanOrEqual(0);
  }
}

test('public pages are accessible and fit the screen', async ({ page }) => {
  await checkPages(page, PUBLIC_PAGES);
});

test('tenant pages are accessible and fit the screen', async ({ page }) => {
  await signIn(page, 'akhil@epita.fr');
  await checkPages(page, TENANT_PAGES);
});

test('landlord pages are accessible and fit the screen', async ({ page }) => {
  await signIn(page, 'jean@landlord.fr');
  await checkPages(page, LANDLORD_PAGES);
});

test('admin pages are accessible and fit the screen', async ({ page }) => {
  await signIn(page, 'admin@accomfinder.app');
  await checkPages(page, ['/admin']);
});

test('the site sets no cookies', async ({ page, context }) => {
  await signIn(page, 'akhil@epita.fr');
  await open(page, '/');
  await open(page, '/profile');
  expect(await context.cookies()).toEqual([]);
});

test('says so when a page does not exist or nothing matches', async ({ page }) => {
  await open(page, '/no-such-page');
  await expect(page.locator('main')).toContainText(/does not exist/i);
  await open(page, '/rooms/999999');
  await expect(page.locator('main')).toContainText(/not found|no longer|does not exist/i);
  await open(page, '/');
  await page.getByPlaceholder('Area, street or keyword').fill('zzzz-nothing-matches');
  await expect(page.locator('main')).toContainText('Nothing matches those filters');
});

test('explains a server failure and recovers on retry', async ({ page }) => {
  await page.route('**/api/rooms?**', (route) =>
    route.fulfill({ status: 500, contentType: 'application/json', body: '{"status":500,"message":"Something went wrong"}' }));
  await page.goto('/');
  await expect(page.getByRole('alert').first()).toBeVisible();
  await page.unroute('**/api/rooms?**');
  await page.getByRole('button', { name: /try again|retry/i }).first().click();
  await expect(page.locator('a[href^="/rooms/"]').first()).toBeVisible();
});

test('is usable on a slow 3G connection', async ({ page, context, browserName }) => {
  test.skip(browserName !== 'chromium', 'Only Chromium can slow the network down');
  const devtools = await context.newCDPSession(page);
  await devtools.send('Network.enable');
  await devtools.send('Network.emulateNetworkConditions', {
    offline: false, latency: 400, downloadThroughput: 400 * 1024 / 8, uploadThroughput: 400 * 1024 / 8,
  });
  const start = Date.now();
  await page.goto('/', { waitUntil: 'commit' });
  await expect(page.locator('main h1').first()).toBeVisible({ timeout: 15000 });
  const heading = Date.now() - start;
  await expect(page.locator('a[href^="/rooms/"]').first()).toBeVisible({ timeout: 25000 });
  test.info().annotations.push({ type: 'slow 3G', description: `heading ${heading}ms, listings ${Date.now() - start}ms` });
  console.log(`slow 3G: heading ${heading}ms, listings ${Date.now() - start}ms`);
});
