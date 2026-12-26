import { test, expect } from '@playwright/test';

async function signIn(page, email) {
  await page.goto('/login');
  await page.getByLabel(/^Email/).fill(email);
  await page.getByLabel(/^Password/).fill('password123');
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page).toHaveURL(/\/$/);
}

test('landlord publishes; tenant searches, books and chats; landlord accepts; tenant cancels', async ({ browser, page }, testInfo) => {
  const landlord = page;
  await signIn(landlord, 'jean@landlord.fr');
  await landlord.goto('/dashboard/rooms/new');
  const title = `Browser test studio ${testInfo.project.name} ${Date.now()}`;
  await landlord.getByLabel(/^Title/).fill(title);
  await landlord.getByLabel(/^City/).fill('Paris');
  await landlord.getByLabel(/^Monthly rent/).fill('850');
  await landlord.getByLabel('Upload listing photos').setInputFiles({
    name: 'not-a-photo.svg', mimeType: 'image/svg+xml', buffer: Buffer.from('<svg/>'),
  });
  await expect(landlord.getByRole('alert')).toContainText('JPEG or PNG');
  await expect(landlord.getByLabel(/^Title/)).toHaveValue(title);
  const png = await landlord.evaluate(() => {
    const canvas = document.createElement('canvas');
    canvas.width = 20;
    canvas.height = 20;
    return canvas.toDataURL('image/png').split(',')[1];
  });
  await landlord.getByLabel('Upload listing photos').setInputFiles({
    name: 'studio.png', mimeType: 'image/png', buffer: Buffer.from(png, 'base64'),
  });
  await expect(landlord.getByLabel('Photo links (uploaded photos appear here)')).toHaveValue(/\/api\/images\/.*\.jpg/);
  await landlord.getByRole('button', { name: 'Publish listing', exact: true }).click();
  await expect(landlord).toHaveURL(/\/rooms\/\d+$/);
  const roomPath = new URL(landlord.url()).pathname;
  await landlord.reload();
  await expect(landlord.getByRole('heading', { name: title, exact: true })).toBeVisible();
  await expect(landlord.locator('img[src^="/api/images/"]').first()).toBeVisible();

  const tenantContext = await browser.newContext({ ...testInfo.project.use, baseURL: 'http://127.0.0.1:15173' });
  const tenant = await tenantContext.newPage();
  try {
    await signIn(tenant, 'akhil@epita.fr');
    await tenant.goto(`/?query=${encodeURIComponent(title)}`);
    await expect(tenant.getByRole('link', { name: title, exact: true }).first()).toBeVisible();
    await tenant.getByRole('link', { name: title, exact: true }).first().click();
    await expect(tenant).toHaveURL(new RegExp(`${roomPath}$`));
    await tenant.getByRole('button', { name: 'Request to book', exact: true }).click();
    await expect(tenant).toHaveURL(/\/bookings$/);
    await expect(tenant.getByRole('article').filter({ hasText: title })).toContainText('Pending');

    await landlord.goto('/dashboard');
    const row = landlord.getByRole('row').filter({ hasText: title }).filter({ hasText: 'Pending' });
    await row.getByRole('button', { name: 'Accept', exact: true }).click();
    await landlord.getByRole('dialog').getByRole('button', { name: 'Confirm', exact: true }).click();
    await expect(tenant.getByRole('article').filter({ hasText: title })).toContainText('Confirmed');
    await tenant.reload();
    await expect(tenant.getByRole('article').filter({ hasText: title })).toContainText('Confirmed');
    const accepted = landlord.getByRole('row').filter({ hasText: title }).filter({ hasText: 'Confirmed' });
    // Before move-in the landlord can call the stay off, but not mark it completed.
    await expect(accepted.getByRole('button', { name: 'Cancel stay', exact: true })).toBeVisible();
    await expect(accepted.getByRole('button', { name: 'Mark completed' })).toHaveCount(0);

    await tenant.goto(roomPath);
    await tenant.getByRole('button', { name: 'Message the landlord', exact: true }).click();
    const message = `Bonjour, browser test ${Date.now()} <script>window.chatXss=true</script>`;
    await tenant.getByRole('textbox', { name: 'Message', exact: true }).fill(message);
    await tenant.getByRole('button', { name: 'Send', exact: true }).click();
    await expect(tenant.locator('.bubble').filter({ hasText: message })).toBeVisible();
    await tenant.reload();
    await expect(tenant.locator('.bubble').filter({ hasText: message })).toBeVisible();
    expect(await tenant.evaluate(() => window.chatXss)).toBeUndefined();

    await tenant.goto('/bookings');
    await tenant.getByRole('article').filter({ hasText: title }).getByRole('button', { name: 'Cancel', exact: true }).click();
    await tenant.getByRole('dialog').getByRole('button', { name: 'Cancel request', exact: true }).click();
    await expect(tenant.getByRole('article').filter({ hasText: title })).toContainText('Cancelled');
  } finally {
    await tenantContext.close();
  }
});

test('failed login preserves input and recovers; keyboard can submit', async ({ page }) => {
  await page.goto('/login');
  await page.getByLabel(/^Email/).fill('akhil@epita.fr');
  await page.getByLabel(/^Password/).fill('wrong-password');
  await page.getByLabel(/^Password/).press('Enter');
  await expect(page.locator('.form-alert')).toBeVisible();
  await expect(page.getByLabel(/^Email/)).toHaveValue('akhil@epita.fr');
  await page.getByLabel(/^Password/).fill('password123');
  await page.getByLabel(/^Password/).press('Enter');
  await expect(page).toHaveURL(/\/$/);
});

test('dashboard distinguishes an API failure from an empty account and retries', async ({ page }) => {
  await signIn(page, 'jean@landlord.fr');
  await page.route('**/api/rooms/mine/stats', route => route.fulfill({
    status: 503, contentType: 'application/json', body: '{"message":"Temporarily unavailable"}',
  }));
  await page.goto('/dashboard');
  await expect(page.getByText('Could not load your dashboard')).toBeVisible();
  await expect(page.getByText('No requests yet')).toHaveCount(0);
  await page.unroute('**/api/rooms/mine/stats');
  await page.getByRole('button', { name: 'Try again', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Landlord dashboard' })).toBeVisible();
});
