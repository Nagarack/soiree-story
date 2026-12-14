// Soirée Story — API pour l'appli web (iPhone / navigateur).
//  POST /text   {system, user}  -> {text}        (IA texte : Cloudflare, sinon Pollinations)
//  POST /image  {prompt}        -> image/jpeg    (FLUX sur Cloudflare, sinon Pollinations)
//  GET  /places ?q=&lat=&lon=   -> JSON Photon   (suggestions d'adresses)
// Les clés (Pollinations) sont des secrets du Worker ; Cloudflare AI passe par le binding "AI".

const ALLOWED = ["https://nagarack.github.io", "http://localhost", "http://127.0.0.1"];

function cors(origin) {
  const ok = origin && ALLOWED.some((a) => origin.startsWith(a));
  return {
    "Access-Control-Allow-Origin": ok ? origin : ALLOWED[0],
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type",
    "Access-Control-Max-Age": "86400",
    Vary: "Origin",
  };
}

const json = (obj, status, h) =>
  new Response(JSON.stringify(obj), { status, headers: { ...h, "Content-Type": "application/json; charset=utf-8" } });

async function text(env, system, user) {
  const messages = [
    { role: "system", content: system },
    { role: "user", content: user },
  ];
  try {
    const r = await env.AI.run("@cf/meta/llama-3.1-8b-instruct", { messages, max_tokens: 600 });
    if (r && r.response) return r.response;
  } catch (e) { /* on tente Pollinations */ }
  const headers = { "Content-Type": "application/json" };
  if (env.POLLINATIONS_KEY) headers.Authorization = "Bearer " + env.POLLINATIONS_KEY;
  const url = env.POLLINATIONS_KEY ? "https://gen.pollinations.ai/v1/chat/completions" : "https://text.pollinations.ai/openai";
  const r = await fetch(url, { method: "POST", headers, body: JSON.stringify({ model: "openai", messages }) });
  if (!r.ok) throw new Error("text " + r.status);
  const j = await r.json();
  return j.choices[0].message.content;
}

function b64ToBytes(b64) {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

async function image(env, prompt) {
  try {
    const r = await env.AI.run("@cf/black-forest-labs/flux-1-schnell", { prompt: prompt.slice(0, 2000), steps: 8 });
    if (r && r.image) return { bytes: b64ToBytes(r.image), source: "cloudflare" };
  } catch (e) { /* quota du jour atteint ou erreur : Pollinations */ }
  const enc = encodeURIComponent(prompt.slice(0, 1500));
  const seed = Math.floor(Math.random() * 1e6);
  const key = env.POLLINATIONS_KEY;
  const url = key
    ? `https://gen.pollinations.ai/image/${enc}?model=flux&width=1080&height=1920&seed=${seed}&nologo=true&safe=true`
    : `https://image.pollinations.ai/prompt/${enc}?width=576&height=1024&seed=${seed}&nologo=true&safe=true`;
  const r = await fetch(url, { headers: key ? { Authorization: "Bearer " + key } : {} });
  if (!r.ok || !(r.headers.get("content-type") || "").startsWith("image")) throw new Error("image " + r.status);
  return { bytes: new Uint8Array(await r.arrayBuffer()), source: "pollinations" };
}

export default {
  async fetch(req, env) {
    const h = cors(req.headers.get("Origin"));
    if (req.method === "OPTIONS") return new Response(null, { headers: h });
    const url = new URL(req.url);
    try {
      if (url.pathname === "/text" && req.method === "POST") {
        const { system, user } = await req.json();
        return json({ text: await text(env, String(system || ""), String(user || "")) }, 200, h);
      }
      if (url.pathname === "/image" && req.method === "POST") {
        const { prompt } = await req.json();
        const img = await image(env, String(prompt || "party"));
        return new Response(img.bytes, { headers: { ...h, "Content-Type": "image/jpeg", "X-Source": img.source, "Access-Control-Expose-Headers": "X-Source" } });
      }
      if (url.pathname === "/places") {
        const q = url.searchParams.get("q") || "";
        const lat = url.searchParams.get("lat") || "46.6";
        const lon = url.searchParams.get("lon") || "2.4";
        const r = await fetch(`https://photon.komoot.io/api/?q=${encodeURIComponent(q)}&limit=7&lang=fr&lat=${lat}&lon=${lon}`, {
          headers: { "User-Agent": "SoireeStory/web (github.com/Nagarack/soiree-story)" },
        });
        return new Response(await r.text(), { status: r.status, headers: { ...h, "Content-Type": "application/json" } });
      }
      if (url.pathname === "/") return json({ ok: true, app: "soiree-story" }, 200, h);
      return json({ error: "not found" }, 404, h);
    } catch (e) {
      return json({ error: String(e && e.message || e) }, 502, h);
    }
  },
};
