/** Longest edge we keep. Matches the limit in the backend's ImageStorageService. */
const MAX_EDGE = 1600;
const MAX_ORIGINAL_BYTES = 40 * 1024 * 1024;

/** Shrinks to fit inside MAX_EDGE without changing the shape. Never enlarges. */
export function fitWithin(width, height, maxEdge = MAX_EDGE) {
  const scale = Math.min(1, maxEdge / Math.max(width, height));
  return {
    width: Math.max(1, Math.round(width * scale)),
    height: Math.max(1, Math.round(height * scale)),
  };
}

/**
 * Turns whatever a phone produced into a small, upright JPEG before it is uploaded.
 *
 * Phones save portrait photos sideways plus an EXIF "rotate me" tag. The server strips
 * that tag, so the rotation has to be applied to the pixels first: `from-image` does it.
 * Shrinking here also means a 24 or 48 megapixel photo fits the server's limits.
 */
export async function preparePhoto(file) {
  if (!['image/jpeg', 'image/png'].includes(file.type)) {
    throw new Error('Choose JPEG or PNG photos.');
  }
  if (file.size > MAX_ORIGINAL_BYTES) {
    throw new Error('Choose photos no larger than 40 MB each.');
  }

  let bitmap;
  try {
    bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' });
  } catch {
    throw new Error(`"${file.name}" is damaged or not a real photo.`);
  }

  try {
    const { width, height } = fitWithin(bitmap.width, bitmap.height);
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext('2d');
    context.fillStyle = '#fff'; // JPEG has no transparency
    context.fillRect(0, 0, width, height);
    context.drawImage(bitmap, 0, 0, width, height);
    const blob = await new Promise((resolve) => {
      canvas.toBlob(resolve, 'image/jpeg', 0.88);
    });
    if (!blob) throw new Error('This browser could not prepare the photo.');
    return new File([blob], 'photo.jpg', { type: 'image/jpeg' });
  } finally {
    bitmap.close();
  }
}

/**
 * Uploaded photos are stored as "/api/images/x.jpg". When the API is on another domain
 * than the site, that path has to point at the API. Full https:// links pass through.
 */
export function photoUrl(path, apiBase = import.meta.env?.VITE_API_BASE_URL) {
  return path?.startsWith('/api/') ? `${(apiBase || '').replace(/\/$/, '')}${path}` : path;
}

/** The small copy of an uploaded photo, for cards and lists. */
export function smallPhotoUrl(path, apiBase) {
  const url = photoUrl(path, apiBase);
  return path?.startsWith('/api/images/') ? `${url}?small=true` : url;
}
