/**
 * URL Validator & Instagram URL Normalizer
 */

// Regex to extract URLs from text
const URL_REGEX = /(https?:\/\/[^\s<>"'{}|\\^`]+)/i;

const DIRECT_MEDIA_REGEX = /\.(mp4|m4v|webm|jpg|jpeg|png|webp)(\?.*)?$/i;

/**
 * Extracts the first URL from shared text (which may contain captions, hashtags, etc.)
 */
export function extractUrlFromText(text) {
  if (!text || typeof text !== 'string') return null;
  const match = text.match(URL_REGEX);
  return match ? match[1].trim() : null;
}

/**
 * Normalizes an Instagram URL by stripping tracking parameters (igsh, utm_*, etc.)
 */
export function normalizeInstagramUrl(url) {
  if (!url || typeof url !== 'string') return null;

  try {
    const cleanUrl = url.trim();
    const parsed = new URL(cleanUrl);

    if (parsed.hostname.includes('instagram.com')) {
      const paramsToRemove = [
        'igsh',
        'igshid',
        'utm_source',
        'utm_medium',
        'utm_campaign',
        'utm_content',
        'share_id',
        'taken-at',
        'hl',
        'locale',
      ];
      paramsToRemove.forEach(p => parsed.searchParams.delete(p));

      let pathname = parsed.pathname;
      if (pathname.length > 1 && pathname.endsWith('/')) {
        pathname = pathname.slice(0, -1);
      }

      return `${parsed.origin}${pathname}${parsed.search ? '?' + parsed.searchParams.toString() : ''}`;
    }

    return cleanUrl;
  } catch (e) {
    return url.split('?')[0];
  }
}

/**
 * Classifies an Instagram link so the UI can route it to the right job.
 * Only Reels/Posts and direct media files are supported.
 */
export function classifyInstagramUrl(normalized) {
  if (!normalized) {
    return {
      kind: 'unsupported',
      error: 'Paste an Instagram reel or post link.',
    };
  }

  const value = normalized.trim();

  // Direct media file
  if (DIRECT_MEDIA_REGEX.test(value)) {
    const isVideo = /\.(mp4|m4v|webm)(\?.*)?$/i.test(value);
    return {
      kind: 'direct_media',
      url: value,
      mediaType: isVideo ? 'video' : 'image',
      isDirectMedia: true,
    };
  }

  if (!/^https?:\/\/(?:www\.)?instagram\.com\//i.test(value)) {
    return {
      kind: 'unsupported',
      error: 'Only Instagram reels and photo posts are supported. Paste a reel or post link.',
    };
  }

  // Work on the path only, so tracking queries or trailing slashes never break
  // detection.
  const path = value
    .replace(/^https?:\/\/(?:www\.)?instagram\.com/i, '')
    .split(/[?#]/)[0]
    .replace(/\/+$/, '');

  const post = path.match(/^\/(?:reel|reels|p|tv|share\/reel|share\/p)\/([a-zA-Z0-9_-]+)/i);
  if (post) {
    const shortcode = post[1];
    let mediaType = 'reel';
    if (/^\/(?:p|share\/p)\//i.test(path)) {
      mediaType = 'post';
    } else if (/^\/tv\//i.test(path)) {
      mediaType = 'tv';
    }

    return {
      kind: 'post',
      url: value,
      shortcode,
      mediaType,
      isDirectMedia: false,
    };
  }

  return {
    kind: 'unsupported',
    url: value,
    error: 'Only Instagram reels and photo posts are supported. Profiles, stories and highlights were removed.',
  };
}

/**
 * Validates whether the input is a supported Instagram reel/post link or a
 * direct media URL. Legacy fields (isValid, url, mediaType, shortcode,
 * isDirectMedia) are preserved.
 */
export function validateUrl(rawUrl) {
  if (!rawUrl || typeof rawUrl !== 'string') {
    return {
      isValid: false,
      kind: 'unsupported',
      error: 'Paste an Instagram reel or post link.',
    };
  }

  let input = rawUrl.trim();
  if (!input) {
    return {
      isValid: false,
      kind: 'unsupported',
      error: 'Paste an Instagram reel or post link.',
    };
  }

  // Allow "instagram.com/reel/..." without a scheme.
  if (/^(?:www\.)?instagram\.com\//i.test(input)) {
    input = 'https://' + input;
  }

  if (!/^[a-z][a-z0-9+.-]*:\/\//i.test(input)) {
    return {
      isValid: false,
      kind: 'unsupported',
      error: 'Only Instagram reels and photo posts are supported. Paste a reel or post link.',
    };
  }

  const extracted = extractUrlFromText(input);
  if (!extracted) {
    return {
      isValid: false,
      kind: 'unsupported',
      error: 'No valid web link found in the text.',
    };
  }

  const normalized = normalizeInstagramUrl(extracted);
  const classification = classifyInstagramUrl(normalized);

  if (classification.kind === 'unsupported') {
    return {
      isValid: false,
      kind: 'unsupported',
      url: normalized,
      error: classification.error,
    };
  }

  return {
    isValid: true,
    ...classification,
  };
}
