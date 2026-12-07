// Recettes depuis YouTube : description, sous-titres, choix de la piste, anti-SSRF.
import { assert, assertEquals } from "std/assert";
import { captionText, extractYouTube, isYouTube, pickTrack, youtubeContent } from "./youtube.ts";

const player = {
  videoDetails: {
    title: "Crêpes faciles",
    shortDescription: "Ingrédients :\n250 g de farine\n3 œufs\n50 cl de lait\nMélanger puis cuire.",
  },
  captions: {
    playerCaptionsTracklistRenderer: {
      captionTracks: [
        { baseUrl: "https://www.youtube.com/api/timedtext?v=x&lang=en", languageCode: "en" },
        {
          baseUrl: "https://www.youtube.com/api/timedtext?v=x&lang=fr&kind=asr",
          languageCode: "fr",
          kind: "asr",
        },
        { baseUrl: "https://www.youtube.com/api/timedtext?v=x&lang=fr", languageCode: "fr" },
      ],
    },
  },
};
const html = `<html><script>var ytInitialPlayerResponse = ${
  JSON.stringify(player)
};var other = {};</script></html>`;

Deno.test("youtube : hôtes reconnus", () => {
  assert(isYouTube("www.youtube.com"));
  assert(isYouTube("youtu.be"));
  assert(!isYouTube("youtube.com.evil.example"));
});

Deno.test("youtube : titre, description et pistes lus dans la page", () => {
  const video = extractYouTube(html)!;
  assertEquals(video.title, "Crêpes faciles");
  assert(video.description!.includes("250 g de farine"));
  assertEquals(video.tracks.length, 3);
  assertEquals(extractYouTube("<html>rien</html>"), null);
});

Deno.test("youtube : piste française publiée avant l'automatique", () => {
  const track = pickTrack(extractYouTube(html)!.tracks, "fr")!;
  assertEquals(track.baseUrl, "https://www.youtube.com/api/timedtext?v=x&lang=fr");
  assertEquals(pickTrack([], "fr"), null);
});

Deno.test("youtube : sous-titres XML, entités décodées, doublons retirés", () => {
  const xml = `<transcript><text start="0" dur="2">On prend 250 g de farine</text>` +
    `<text start="2" dur="2">On prend 250 g de farine</text>` +
    `<text start="4" dur="2">puis 3 &amp;#39;œufs&amp;#39; &amp;amp; le lait</text></transcript>`;
  assertEquals(captionText(xml), "On prend 250 g de farine puis 3 'œufs' & le lait");
});

Deno.test("youtube : contenu pour l'IA avec description et transcription", async () => {
  const urls: string[] = [];
  const http = (url: string) => {
    urls.push(url);
    return Promise.resolve(
      new Response(`<transcript><text>Faites chauffer la poêle.</text></transcript>`),
    );
  };
  const content = (await youtubeContent(html, "fr", http))!;
  assertEquals(urls, ["https://www.youtube.com/api/timedtext?v=x&lang=fr"]);
  assert(content.startsWith("Crêpes faciles"));
  assert(content.includes("Description de la vidéo :\nIngrédients :"));
  assert(content.includes("Transcription de la vidéo :\nFaites chauffer la poêle."));
});

Deno.test("youtube : piste hors YouTube ignorée (anti-SSRF), description seule", async () => {
  const evil = structuredClone(player);
  evil.captions.playerCaptionsTracklistRenderer.captionTracks = [
    { baseUrl: "http://169.254.169.254/latest", languageCode: "fr" },
  ];
  let called = false;
  const http = () => {
    called = true;
    return Promise.resolve(new Response("x"));
  };
  const page = `<script>ytInitialPlayerResponse = ${JSON.stringify(evil)};</script>`;
  const content = (await youtubeContent(page, "fr", http))!;
  assert(!called);
  assert(!content.includes("Transcription"));
});
