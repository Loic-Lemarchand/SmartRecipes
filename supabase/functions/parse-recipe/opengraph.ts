// functions/parse-recipe/opengraph.ts
// Extraction Open Graph pour toute page URL (design §6.2).

import { parseHTML } from "linkedom";

export interface OpenGraph {
  title: string | null;
  description: string | null;
  image: string | null;
  siteName: string | null;
}

function meta(doc: Document, prop: string): string | null {
  const el = doc.querySelector(`meta[property="${prop}"], meta[name="${prop}"]`);
  const content = el?.getAttribute("content");
  return content && content.trim().length > 0 ? content.trim() : null;
}

/** Lit les balises Open Graph. Les URL d'image relatives sont résolues contre finalUrl. */
export function extractOpenGraph(html: string, finalUrl: string): OpenGraph {
  const { document } = parseHTML(html);
  const doc = document as unknown as Document;

  const image = meta(doc, "og:image") ?? meta(doc, "og:image:secure_url") ?? meta(doc, "twitter:image");
  let resolvedImage: string | null = null;
  if (image) {
    try {
      const abs = new URL(image, finalUrl);
      if (abs.protocol === "http:" || abs.protocol === "https:") resolvedImage = abs.toString();
    } catch { /* image ignorée */ }
  }

  return {
    title: meta(doc, "og:title"),
    description: meta(doc, "og:description"),
    image: resolvedImage,
    siteName: meta(doc, "og:site_name") ?? meta(doc, "application-name"),
  };
}
