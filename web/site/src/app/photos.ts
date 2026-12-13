// Préparation des photos dans le navigateur, comme ImageCodec de l'application : photo réduite à
// 1600 px et miniature à 480 px, encodées en WebP (seul format accepté par le bucket, 2 Mo au plus).

const PHOTO_MAX = 1600;
const THUMB_MAX = 480;
const SVG_SIZE = 1024;
const QUALITY = 0.8;
const BUCKET_LIMIT = 2 * 1024 * 1024;

export class PhotoError extends Error {
  constructor(readonly code: "UNREADABLE" | "NO_WEBP" | "TOO_LARGE") {
    super(code);
  }
}

type Drawable = ImageBitmap | HTMLImageElement | HTMLCanvasElement;

function size(image: Drawable): [number, number] {
  return image instanceof HTMLImageElement ? [image.naturalWidth, image.naturalHeight] : [image.width, image.height];
}

function canvasOf(image: Drawable, max: number, background: string | null): HTMLCanvasElement {
  const [w, h] = size(image);
  const scale = Math.min(1, max / Math.max(w, h));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(w * scale));
  canvas.height = Math.max(1, Math.round(h * scale));
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new PhotoError("UNREADABLE");
  if (background) {
    ctx.fillStyle = background;
    ctx.fillRect(0, 0, canvas.width, canvas.height);
  }
  ctx.imageSmoothingQuality = "high";
  ctx.drawImage(image, 0, 0, canvas.width, canvas.height);
  return canvas;
}

function webp(canvas: HTMLCanvasElement, quality: number): Promise<Blob> {
  return new Promise((resolve, reject) =>
    canvas.toBlob((blob) => {
      // Safari ne sait pas encore écrire le WebP : il renvoie un PNG.
      if (!blob) reject(new PhotoError("UNREADABLE"));
      else if (blob.type !== "image/webp") reject(new PhotoError("NO_WEBP"));
      else resolve(blob);
    }, "image/webp", quality)
  );
}

async function encode(image: Drawable, background: string | null = null): Promise<{ photo: Blob; thumb: Blob }> {
  const big = canvasOf(image, PHOTO_MAX, background);
  let photo = await webp(big, QUALITY);
  for (const q of [0.7, 0.55, 0.4]) {
    if (photo.size <= BUCKET_LIMIT) break;
    photo = await webp(big, q);
  }
  if (photo.size > BUCKET_LIMIT) throw new PhotoError("TOO_LARGE");
  const thumb = await webp(canvasOf(image, THUMB_MAX, background), QUALITY);
  return { photo, thumb };
}

/** Fichier choisi (ou photo prise sur un téléphone), orientation EXIF appliquée. */
export async function fromFile(file: Blob): Promise<{ photo: Blob; thumb: Blob }> {
  let bitmap: ImageBitmap;
  try {
    bitmap = await createImageBitmap(file, { imageOrientation: "from-image" });
  } catch {
    throw new PhotoError("UNREADABLE");
  }
  try {
    return await encode(bitmap);
  } finally {
    bitmap.close();
  }
}

function loadImage(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new PhotoError("UNREADABLE"));
    img.src = src;
  });
}

/** Dessin SVG de l'IA, rendu sur fond blanc (1024 px) ; une balise <img> n'exécute aucun script. */
export async function fromSvg(svg: string): Promise<{ photo: Blob; thumb: Blob }> {
  const url = URL.createObjectURL(new Blob([svg], { type: "image/svg+xml" }));
  try {
    const img = await loadImage(url);
    const canvas = document.createElement("canvas");
    canvas.width = SVG_SIZE;
    canvas.height = SVG_SIZE;
    const ctx = canvas.getContext("2d");
    if (!ctx) throw new PhotoError("UNREADABLE");
    ctx.fillStyle = "#fff";
    ctx.fillRect(0, 0, SVG_SIZE, SVG_SIZE);
    ctx.drawImage(img, 0, 0, SVG_SIZE, SVG_SIZE);
    return await encode(canvas);
  } finally {
    URL.revokeObjectURL(url);
  }
}

/** Image renvoyée en base64 par l'IA. */
export function fromBase64(mime: string, data: string): Promise<{ photo: Blob; thumb: Blob }> {
  const bytes = Uint8Array.from(atob(data), (c) => c.charCodeAt(0));
  return fromFile(new Blob([bytes], { type: mime }));
}

/** Photo libre téléchargée (Openverse ou Wikimedia, 8 Mo au plus, 10 s). */
export async function fromUrl(url: string): Promise<{ photo: Blob; thumb: Blob }> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 10_000);
  try {
    const res = await fetch(url, { signal: controller.signal, referrerPolicy: "no-referrer" });
    if (!res.ok) throw new PhotoError("UNREADABLE");
    const blob = await res.blob();
    if (blob.size > 8 * 1024 * 1024 || (blob.type && !blob.type.startsWith("image/"))) throw new PhotoError("UNREADABLE");
    return await fromFile(blob);
  } finally {
    clearTimeout(timer);
  }
}

/** Le navigateur sait-il écrire le WebP ? (Sinon : envoyer la photo depuis l'application.) */
export function canEncodeWebp(): boolean {
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = 1;
  return canvas.toDataURL("image/webp").startsWith("data:image/webp");
}
