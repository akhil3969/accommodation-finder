/**
 * Tells our own server about crashes and real page speed. Nothing identifies the visitor:
 * no cookie, no id, and only the path of the page, because a query string can hold a
 * password-reset token.
 */
const API = import.meta.env?.VITE_API_BASE_URL || '';
const MAX_ERRORS_PER_VISIT = 5;
let sent = 0;

export function send(path, body) {
  // keepalive lets the request finish while the page is closing.
  fetch(`${API}${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
    keepalive: true,
  }).catch(() => {});
}

export function describeError(error, page) {
  const message = String(error?.message || error || '').trim() || 'Unknown error';
  return { message: message.slice(0, 500), stack: String(error?.stack || '').slice(0, 4000), page: page.slice(0, 200) };
}

export function reportError(error) {
  if (!import.meta.env.PROD || sent >= MAX_ERRORS_PER_VISIT) return;
  sent += 1;
  send('/api/public/errors', describeError(error, window.location.pathname));
}

/** Counts the visit. Browsers that ask not to be tracked are left out entirely. */
export function countPageView(path) {
  if (!import.meta.env.PROD || navigator.globalPrivacyControl || navigator.doNotTrack === '1') return;
  send('/api/public/page-views', { path: path.slice(0, 200) });
}

export function startMonitoring() {
  if (!import.meta.env.PROD) return;
  window.addEventListener('error', (event) => {
    // Failed images also fire this event, and other sites' scripts only say "Script error."
    if (event.error) reportError(event.error);
  });
  window.addEventListener('unhandledrejection', (event) => {
    // A request that failed because the network did is not a bug in the page.
    if (!event.reason?.isAxiosError) reportError(event.reason);
  });
  import('web-vitals').then(({ onCLS, onFCP, onINP, onLCP, onTTFB }) => {
    const report = ({ name, value }) => send('/api/public/vitals', { name, value });
    [onCLS, onFCP, onINP, onLCP, onTTFB].forEach((measure) => measure(report));
  }).catch(() => {});
}
