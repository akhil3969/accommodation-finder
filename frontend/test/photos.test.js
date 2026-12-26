import test from 'node:test';
import assert from 'node:assert/strict';
import { fitWithin, photoUrl, preparePhoto, smallPhotoUrl } from '../src/utils/photos.js';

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

test('uploaded photos point at the API, other links are left alone', () => {
  assert.equal(photoUrl('/api/images/a.jpg', 'https://api.example.com/'), 'https://api.example.com/api/images/a.jpg');
  assert.equal(photoUrl('/api/images/a.jpg', ''), '/api/images/a.jpg');
  assert.equal(photoUrl('https://cdn.example.com/a.jpg', 'https://api.example.com'), 'https://cdn.example.com/a.jpg');
  assert.equal(photoUrl(undefined, 'https://api.example.com'), undefined);
});

test('cards ask for the small copy of an uploaded photo only', () => {
  assert.equal(smallPhotoUrl('/api/images/a.jpg', 'https://api.example.com/'), 'https://api.example.com/api/images/a.jpg?small=true');
  assert.equal(smallPhotoUrl('https://elsewhere.example/a.jpg'), 'https://elsewhere.example/a.jpg');
  assert.equal(smallPhotoUrl(undefined), undefined);
});
