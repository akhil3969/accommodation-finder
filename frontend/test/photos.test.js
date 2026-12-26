import test from 'node:test';
import assert from 'node:assert/strict';
import { fitWithin, preparePhoto } from '../src/utils/photos.js';

test('large photos shrink to a 1600 px longest edge and keep their shape', () => {
  assert.deepEqual(fitWithin(4284, 5712), { width: 1200, height: 1600 });
  assert.deepEqual(fitWithin(5712, 4284), { width: 1600, height: 1200 });
});

test('small photos are never enlarged', () => {
  assert.deepEqual(fitWithin(800, 600), { width: 800, height: 600 });
});

test('other file types are refused before any upload', async () => {
  await assert.rejects(preparePhoto({ type: 'image/svg+xml', size: 10 }), /JPEG or PNG/);
});
