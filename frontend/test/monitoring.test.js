import test from 'node:test';
import assert from 'node:assert/strict';
import { describeError } from '../src/monitoring.js';

test('error reports fit the limits the server accepts', () => {
  const error = new Error('m'.repeat(900));
  error.stack = 's'.repeat(9000);
  const report = describeError(error, `/${'p'.repeat(400)}`);
  assert.equal(report.message.length, 500);
  assert.equal(report.stack.length, 4000);
  assert.equal(report.page.length, 200);
});

test('something thrown that is not an Error still gets a message', () => {
  assert.equal(describeError('plain text', '/').message, 'plain text');
  assert.equal(describeError(undefined, '/').message, 'Unknown error');
});
