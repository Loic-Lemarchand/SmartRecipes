// functions/parse-recipe/text.ts
// Page HTML → texte pour l'IA, une ligne par ligne affichée (2026-12-22). Tout mettre bout à bout
// décalait les quantités : « oranges – 3 » suivi de « porto – 2 cuil. à soupe » devenait
// « oranges – 3 porto – 2 cuil. à soupe », lu « 3 porto ».

const HIDDEN = /<!--[\s\S]*?-->|<(script|style|noscript)\b[\s\S]*?<\/\1>/gi;
/** Puce ou ligne de tableau sans autre puce ni ligne à l'intérieur. */
const ITEM = /<(li|tr)\b[^>]*>((?:(?!<\/?(?:li|tr|ul|ol|table)\b)[\s\S])*)<\/\1>/gi;
const CELL = /<\/t[dh]>\s*(?=<t[dh]\b)/gi;
const BLOCK =
  /<\/?(?:address|article|aside|blockquote|br|dd|div|dl|dt|figcaption|figure|footer|form|h[1-6]|header|hr|li|main|nav|ol|p|pre|section|table|tbody|tfoot|thead|tr|ul)\b[^>]*>/gi;

/**
 * Texte lisible : un titre, un paragraphe, une puce (« - … ») ou une ligne de tableau (« a | b »)
 * par ligne. Le nom et la quantité d'une même puce restent ensemble, même dans deux blocs.
 */
export function plainText(html: string): string {
  return html
    .replace(HIDDEN, " ")
    .replace(/\s+/g, " ")
    .replace(ITEM, (_all, tag: string, inner: string) => {
      const row = inner.replace(CELL, " | ").replace(/<[^>]+>/g, " ");
      return `\n${tag.toLowerCase() === "li" ? "- " : ""}${row}\n`;
    })
    .replace(BLOCK, "\n")
    .replace(/<[^>]+>/g, " ")
    .split("\n")
    .map((line) => line.replace(/\s+/g, " ").trim())
    .filter((line) => line !== "" && line !== "-")
    .join("\n");
}
