/* Soirée Story — appli web (iPhone, Android, ordinateur).
   Même fonctionnement que l'appli Android : formulaire, image IA, affiche, partage, agenda. */
{
const VERSION = "web 1.0";
const API = (window.SOIREE_API || "").replace(/\/$/, "");
const APP_URL = "https://nagarack.github.io/soiree-story/";
const W = 1080, H = 1920, MARGIN = 80;
const $ = (s) => document.querySelector(s);
const FR = "fr-FR";

// ------------------------------------------------------------------
//  Petits outils
// ------------------------------------------------------------------
let toastTimer;
function toast(msg) {
  const t = $("#toast"); t.textContent = msg; t.hidden = false;
  clearTimeout(toastTimer); toastTimer = setTimeout(() => (t.hidden = true), 3200);
}
const store = {
  get: (k, d = "") => { try { return localStorage.getItem(k) ?? d; } catch (e) { return d; } },
  set: (k, v) => { try { localStorage.setItem(k, v); } catch (e) {} },
};
const cap = (s) => s.charAt(0).toUpperCase() + s.slice(1);
const fmtLongDate = (d) => cap(d.toLocaleDateString(FR, { weekday: "long", day: "numeric", month: "long" }));
const fmtHour = (d) => String(d.getHours()).padStart(2, "0") + "h" + String(d.getMinutes()).padStart(2, "0");
const fmtDayAbbr = (d) => d.toLocaleDateString(FR, { weekday: "short" }).replace(".", "").toUpperCase();
const monthName = (y, m) => cap(new Date(y, m, 1).toLocaleDateString(FR, { month: "long" }));
const isIOS = /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);

function loadImage(blob) {
  return new Promise((res, rej) => {
    const url = URL.createObjectURL(blob);
    const img = new Image();
    img.onload = () => res(img);
    img.onerror = rej;
    img.src = url;
  });
}
const toBlob = (canvas, q = 0.92) => new Promise((res) => canvas.toBlob(res, "image/jpeg", q));
const blobToDataURL = (b) => new Promise((res) => { const r = new FileReader(); r.onload = () => res(r.result); r.readAsDataURL(b); });
const dataURLToBlob = async (u) => (await fetch(u)).blob();

// ------------------------------------------------------------------
//  Base de données locale (IndexedDB) : soirées + images
// ------------------------------------------------------------------
const DB = {
  db: null,
  open() {
    if (this.db) return Promise.resolve(this.db);
    return new Promise((res, rej) => {
      const r = indexedDB.open("soiree-story", 1);
      r.onupgradeneeded = () => {
        r.result.createObjectStore("events", { keyPath: "id" });
        r.result.createObjectStore("images");
      };
      r.onsuccess = () => { this.db = r.result; res(this.db); };
      r.onerror = () => rej(r.error);
    });
  },
  async tx(name, mode, fn) {
    const db = await this.open();
    return new Promise((res, rej) => {
      const t = db.transaction(name, mode); const s = t.objectStore(name);
      const out = fn(s);
      t.oncomplete = () => res(out && out.result !== undefined ? out.result : out);
      t.onerror = () => rej(t.error);
    });
  },
  allEvents() { return this.tx("events", "readonly", (s) => s.getAll()); },
  getEvent(id) { return this.tx("events", "readonly", (s) => s.get(id)); },
  putEvent(e) { return this.tx("events", "readwrite", (s) => s.put(e)); },
  async delEvent(id) {
    await this.tx("events", "readwrite", (s) => s.delete(id));
    await this.tx("images", "readwrite", (s) => s.delete(id));
  },
  getImages(id) { return this.tx("images", "readonly", (s) => s.get(id)); },
  putImages(id, v) { return this.tx("images", "readwrite", (s) => s.put(v, id)); },
};

// ------------------------------------------------------------------
//  IA : texte, images, lieux (via le serveur Soirée Story)
// ------------------------------------------------------------------
async function askText(system, user) {
  const r = await fetch(API + "/text", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ system, user }) });
  if (!r.ok) throw new Error("text " + r.status);
  return (await r.json()).text || "";
}
async function fetchImage(prompt) {
  const r = await fetch(API + "/image", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ prompt }) });
  if (!r.ok) throw new Error(r.status === 502 ? "générateur indisponible, réessaie" : "erreur " + r.status);
  return r.blob();
}

const STYLES = {
  "✨ Automatique (l'IA choisit)": "",
  "Illustration": "highly detailed digital illustration, rich vibrant colors, cinematic lighting, depth, intricate details",
  "Photo réaliste": "photorealistic professional event photography, 35mm lens, shallow depth of field, dramatic cinematic lighting, ultra detailed",
  "Néon": "neon glow aesthetic, synthwave, glowing neon tubes and lights, dark night background, vivid magenta, cyan and purple",
  "Affiche rétro": "vintage retro party poster artwork, screen-print texture, bold graphic shapes, warm limited color palette",
  "Aquarelle": "elegant watercolor painting, soft color washes, ink details, textured paper",
  "3D": "3D render in a playful animated movie style, glossy materials, soft global illumination, highly detailed",
};
const AUTO = Object.keys(STYLES)[0];
const REAL = Object.entries(STYLES).filter(([k]) => k !== AUTO);

function guessStyle(theme) {
  const t = theme.toLowerCase(); const has = (l) => l.some((w) => t.includes(w));
  if (has(["disco", "80", "techno", "electro", "rave", "neon", "néon", "fluo", "cyber", "house"])) return "Néon";
  if (has(["rétro", "retro", "vintage", "années", "rock", "guinguette", "western", "gatsby"])) return "Affiche rétro";
  if (has(["enfant", "kids", "anniversaire", "cartoon", "licorne", "bonbon"])) return "3D";
  if (has(["chic", "gala", "blanc", "cocktail", "vin", "dîner", "diner", "mariage", "luxe"])) return "Photo réaliste";
  if (has(["jardin", "printemps", "fleur", "bohème", "pastel", "champêtre"])) return "Aquarelle";
  return "Illustration";
}

async function buildPrompt(theme, styleName, venue, venueType, agenda) {
  const auto = styleName === AUTO || !STYLES[styleName];
  const subject = agenda
    ? "an Instagram story showing a monthly calendar of parties. A list will cover the middle of the image, so put the richest details around the edges and keep the center a bit darker"
    : "an Instagram story announcing a party";
  const styleRule = auto
    ? "First choose the visual style that best fits this theme among: " + REAL.map(([k, v]) => `${k} = ${v}`).join("; ") +
      ". Answer on two lines exactly: 'STYLE: <style name exactly as written before the = sign>' then 'PROMPT: <the prompt, which must include that style's description>'."
    : "Visual style: " + STYLES[styleName] + ". Answer with the prompt only.";
  const venueRule = venue
    ? `The party takes place at this venue: "${venue}"${venueType ? ` (OpenStreetMap category: ${venueType})` : ""}. Set the scene in a setting coherent with this kind of venue (for example the interior of a bar or pub with its counter, bottles and tables, a nightclub dance floor, a restaurant dining room, a wine and beer shop with a tasting bar, a beach, a garden, a village hall...), deduced from the category or from the venue's name, and blend the party theme into that setting. Never write the venue's name in the image. `
    : "";
  const system = "You are an expert art director. The user gives a party theme in French. " +
    `Write ONE English prompt for an AI image generator, for the illustration of ${subject}. ` +
    "It must be a complex, richly detailed SCENE, never a plain or abstract background: a clear main subject plus several secondary elements, characters or silhouettes in action, foreground, midground and background layers, props, decor and costumes typical of the theme, dramatic lighting and many small details that reward a close look. " +
    "Include every element the user mentions. Be concrete and specific to the theme, never generic. " + venueRule +
    "Square image: fill the whole frame with the scene, it can be busy everywhere. " +
    "Absolutely no text, letters, numbers, logos or signs with writing. Maximum 110 words for the prompt. " + styleRule;
  const user = "Thème de la soirée : " + theme + (venue ? "\nLieu : " + venue + (venueType ? ` (${venueType})` : "") : "");
  let chosen = auto ? guessStyle(theme) : styleName;
  let prompt = null;
  try {
    const out = (await askText(system, user)).trim();
    if (auto) {
      const sl = (out.match(/STYLE\s*:\s*(.+)/i) || [])[1];
      const k = REAL.map(([k]) => k).find((k) => sl && sl.toLowerCase().includes(k.toLowerCase()));
      if (k) chosen = k;
      prompt = (out.match(/PROMPT\s*:\s*([\s\S]+)/i) || [])[1] || out.split("\n").filter((l) => !/^\s*STYLE/i.test(l)).join(" ");
    } else prompt = out;
  } catch (e) { /* repli ci-dessous */ }
  const desc = STYLES[chosen] || "";
  prompt = (prompt || "").trim().replace(/^"|"$/g, "").replace(/\s+/g, " ");
  if (prompt.length > 30) {
    if (!prompt.toLowerCase().includes(desc.slice(0, 20).toLowerCase())) prompt += ", " + desc;
    return { prompt: prompt.slice(0, 1000), chosen };
  }
  return {
    prompt: `Complex richly detailed party scene, theme: ${theme}${venue ? ", set in a venue like " + venue : ""}. Main subject in the center, many secondary elements, characters in costume, props and decor typical of ${theme}, foreground and background layers, dramatic festive lighting, intricate details, no text, no letters. ${desc}`,
    chosen,
  };
}

// ------------------------------------------------------------------
//  Rendu des affiches (canvas 1080×1920)
// ------------------------------------------------------------------
const TITLE_FONT = "Oswald, 'Arial Narrow', sans-serif";
const TEXT_FONT = "Inter, system-ui, sans-serif";
let fontsReady = null;
function loadFonts() {
  if (!fontsReady) fontsReady = Promise.all([
    document.fonts.load(`700 100px Oswald`), document.fonts.load(`500 40px Oswald`),
    document.fonts.load(`400 40px Inter`), document.fonts.load(`600 40px Inter`),
  ]).catch(() => {});
  return fontsReady;
}

function hsvToRgb(h, s, v) {
  const f = (n) => { const k = (n + h / 60) % 6; return v - v * s * Math.max(Math.min(k, 4 - k, 1), 0); };
  return `rgb(${Math.round(f(5) * 255)},${Math.round(f(3) * 255)},${Math.round(f(1) * 255)})`;
}
function rgbToHsv(r, g, b) {
  r /= 255; g /= 255; b /= 255;
  const mx = Math.max(r, g, b), mn = Math.min(r, g, b), d = mx - mn;
  let h = 0;
  if (d) h = mx === r ? ((g - b) / d) % 6 : mx === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return [(h * 60 + 360) % 360, mx ? d / mx : 0, mx];
}
function accentFrom(img) {
  const c = document.createElement("canvas"); c.width = 24; c.height = 42;
  const x = c.getContext("2d"); x.drawImage(img, 0, 0, 24, 42);
  const d = x.getImageData(0, 0, 24, 42).data;
  let best = [330, 0.75, 1], score = 0;
  for (let i = 0; i < d.length; i += 4) {
    const hsv = rgbToHsv(d[i], d[i + 1], d[i + 2]);
    if (hsv[1] * hsv[2] > score) { score = hsv[1] * hsv[2]; best = hsv; }
  }
  return hsvToRgb(best[0], Math.min(0.85, Math.max(0.45, best[1])), 1);
}

const PALETTES = [
  [["noel", "noël", "christmas", "hiver", "neige"], ["#0B3D2E", "#8E1B2B", "#F2E6C9", "#FFD166"]],
  [["halloween", "horreur", "zombie", "sorci", "citrouille"], ["#120A1E", "#4B1D6B", "#FF7A1A", "#FF7A1A"]],
  [["disco", "80", "funk", "paillette", "neon", "néon"], ["#1A0633", "#FF2E93", "#2EE6FF", "#FFE14D"]],
  [["tropi", "plage", "beach", "hawa", "été", "cocktail"], ["#00796B", "#FF8A65", "#FFE082", "#FFE082"]],
  [["chic", "gatsby", "gold", "gala", "blanc"], ["#0E0E10", "#3A2F1E", "#D4AF37", "#E8C766"]],
  [["techno", "electro", "rave", "house"], ["#050505", "#0F2A1D", "#39FF88", "#39FF88"]],
];
function paletteFor(theme) {
  const t = theme.toLowerCase();
  const p = PALETTES.find(([k]) => k.some((w) => t.includes(w)));
  if (p) return p[1];
  let h = 0; for (const ch of theme) h = (h * 31 + ch.charCodeAt(0)) % 360;
  return [hsvToRgb(h, 0.85, 0.18), hsvToRgb((h + 40) % 360, 0.8, 0.55), hsvToRgb((h + 300) % 360, 0.7, 0.9), hsvToRgb((h + 180) % 360, 0.65, 1)];
}
function rng(seed) { let s = seed % 2147483647 || 7; return () => (s = (s * 16807) % 2147483647) / 2147483647; }

function glows(x, color, seed, n, aMax) {
  const r = rng(seed);
  for (let i = 0; i < n; i++) {
    const cx = r() * W, cy = r() * H, rad = 120 + r() * 320;
    const g = x.createRadialGradient(cx, cy, 0, cx, cy, rad);
    g.addColorStop(0, color); g.addColorStop(1, "rgba(0,0,0,0)");
    x.globalAlpha = 0.15 + r() * aMax; x.fillStyle = g; x.beginPath(); x.arc(cx, cy, rad, 0, 7); x.fill();
  }
  x.globalAlpha = 1;
}

function drawCover(x, img) {
  const s = Math.max(W / img.width, H / img.height);
  const sw = W / s, sh = H / s;
  x.drawImage(img, (img.width - sw) / 2, (img.height - sh) / 2, sw, sh, 0, 0, W, H);
}

/** Fond : image IA (verticale ou carrée avec bords floutés) ou fond de secours. Renvoie la couleur d'accent. */
function drawBackground(x, img, theme, seed) {
  const pal = paletteFor(theme);
  if (!img) {
    const g = x.createLinearGradient(0, 0, W * 0.3, H);
    g.addColorStop(0, pal[0]); g.addColorStop(0.55, pal[1]); g.addColorStop(1, pal[0]);
    x.fillStyle = g; x.fillRect(0, 0, W, H);
    glows(x, pal[2], seed, 14, 0.35); glows(x, pal[3], seed + 3, 10, 0.3);
    return pal[3];
  }
  if (img.width / img.height < 0.75) drawCover(x, img);
  else {
    const t = document.createElement("canvas"); t.width = 18; t.height = 18;
    t.getContext("2d").drawImage(img, 0, 0, 18, 18);
    x.imageSmoothingQuality = "high"; drawCover(x, t);
    x.fillStyle = "rgba(0,0,0,.2)"; x.fillRect(0, 0, W, H);
    const top = (H - W) / 2;
    const l = document.createElement("canvas"); l.width = W; l.height = W;
    const lx = l.getContext("2d");
    lx.drawImage(img, 0, 0, W, W);
    lx.globalCompositeOperation = "destination-in";
    const m = lx.createLinearGradient(0, 0, 0, W);
    m.addColorStop(0, "rgba(0,0,0,0)"); m.addColorStop(0.18, "#000"); m.addColorStop(0.82, "#000"); m.addColorStop(1, "rgba(0,0,0,0)");
    lx.fillStyle = m; lx.fillRect(0, 0, W, W);
    x.drawImage(l, 0, top);
  }
  return accentFrom(img);
}

function veils(x, topEnd, bottomStart, middle) {
  if (middle) { x.fillStyle = middle; x.fillRect(0, 0, W, H); }
  let g = x.createLinearGradient(0, 0, 0, topEnd);
  g.addColorStop(0, "rgba(0,0,0,.8)"); g.addColorStop(0.5, "rgba(0,0,0,.4)"); g.addColorStop(1, "rgba(0,0,0,0)");
  x.fillStyle = g; x.fillRect(0, 0, W, topEnd);
  g = x.createLinearGradient(0, bottomStart, 0, H);
  g.addColorStop(0, "rgba(0,0,0,0)"); g.addColorStop(0.45, "rgba(0,0,0,.7)"); g.addColorStop(1, "rgba(0,0,0,.94)");
  x.fillStyle = g; x.fillRect(0, bottomStart, W, H - bottomStart);
}

function wrap(x, text, maxW) {
  const words = text.split(/\s+/).filter(Boolean); const lines = []; let cur = "";
  for (const w of words) {
    const t = cur ? cur + " " + w : w;
    if (x.measureText(t).width <= maxW || !cur) cur = t; else { lines.push(cur); cur = w; }
  }
  if (cur) lines.push(cur);
  return lines;
}
/** Plus grande taille de texte qui tient (sans couper les mots). */
function fit(x, text, font, maxSize, minSize, maxW, maxH, maxLines, lh = 0.95) {
  for (let s = maxSize; s >= minSize; s -= 6) {
    x.font = font(s);
    const widest = Math.max(...text.split(/\s+/).map((w) => x.measureText(w).width));
    const lines = wrap(x, text, maxW);
    if (widest <= maxW && lines.length <= maxLines && lines.length * s * lh <= maxH) return { size: s, lines, h: lines.length * s * lh };
  }
  x.font = font(minSize);
  let lines = wrap(x, text, maxW).slice(0, maxLines);
  return { size: minSize, lines, h: lines.length * minSize * lh };
}
function ellipsize(x, text, maxW) {
  if (x.measureText(text).width <= maxW) return text;
  while (text.length > 1 && x.measureText(text + "…").width > maxW) text = text.slice(0, -1);
  return text + "…";
}
function shadow(x, on, blur = 20) {
  x.shadowColor = on ? "rgba(0,0,0,.85)" : "transparent"; x.shadowBlur = on ? blur : 0; x.shadowOffsetY = on ? 4 : 0;
}

function renderParty(p, img, seed) {
  const c = document.createElement("canvas"); c.width = W; c.height = H;
  const x = c.getContext("2d");
  const accent = drawBackground(x, img, p.theme, seed);
  veils(x, 760, 1180);
  const tw = W - 2 * MARGIN;
  x.textBaseline = "alphabetic";
  shadow(x, true, 14);
  x.fillStyle = accent; x.font = `500 40px ${TITLE_FONT}`;
  x.letterSpacing = "10px"; x.fillText("ON FAIT LA FÊTE", MARGIN, 250); x.letterSpacing = "0px";
  let y = 280;
  const title = (p.title || p.theme).toUpperCase();
  const tf = fit(x, title, (s) => `700 ${s}px ${TITLE_FONT}`, 210, 70, tw, 560, 4);
  shadow(x, true, 26); x.fillStyle = "#fff"; x.font = `700 ${tf.size}px ${TITLE_FONT}`;
  tf.lines.forEach((l, i) => x.fillText(l, MARGIN, y + tf.size * 0.86 + i * tf.size * 0.95));
  y += tf.h + 24;
  shadow(x, false); x.fillStyle = accent; x.beginPath(); x.roundRect(MARGIN, y, 170, 14, 7); x.fill();

  // Bas : construit depuis le bas
  const bottom = 1660;
  x.font = `400 44px ${TEXT_FONT}`;
  const det = p.details ? wrap(x, p.details, tw).slice(0, 4) : [];
  x.font = `500 54px ${TEXT_FONT}`;
  const place = wrap(x, "📍 " + p.place, tw).slice(0, 2);
  const df = fit(x, p.dateText.toUpperCase(), (s) => `700 ${s}px ${TITLE_FONT}`, 92, 56, tw, 220, 2);
  let total = df.h + 6 + 130 + 40 + place.length * 66 + (det.length ? 26 + det.length * 56 : 0);
  let by = bottom - total;
  shadow(x, true, 16);
  x.fillStyle = accent; x.font = `700 ${df.size}px ${TITLE_FONT}`;
  df.lines.forEach((l, i) => x.fillText(l, MARGIN, by + df.size * 0.86 + i * df.size * 0.95));
  by += df.h + 6;
  x.fillStyle = "#fff"; x.font = `700 120px ${TITLE_FONT}`; x.fillText("DÈS " + p.timeText, MARGIN, by + 110);
  by += 170;
  shadow(x, false); x.fillStyle = "rgba(255,255,255,.35)"; x.fillRect(MARGIN, by - 22, tw, 2);
  shadow(x, true, 16); x.fillStyle = "#fff"; x.font = `500 54px ${TEXT_FONT}`;
  place.forEach((l, i) => x.fillText(l, MARGIN, by + 52 + i * 66));
  by += place.length * 66;
  if (det.length) {
    by += 26; x.fillStyle = "#E8E2F0"; x.font = `400 44px ${TEXT_FONT}`;
    det.forEach((l, i) => x.fillText(l, MARGIN, by + 42 + i * 56));
  }
  return c;
}

const LOOKS = {
  AI: "✨ Image IA (selon un thème)", DARK: "🖤 Élégant sombre", LIGHT: "🤍 Clair minimaliste",
  MONTH: "🎨 Couleurs du mois", MOSAIC: "🧩 Mosaïque de mes affiches",
};
const MONTHS = [
  ["#0E2A47", "#06111F", "#8FD3FF"], ["#4A1238", "#1A0714", "#FF8FC0"], ["#123D2B", "#071A12", "#9BE58C"], ["#3B2A5C", "#140E22", "#F6B7FF"],
  ["#0F4C47", "#052220", "#FFE07A"], ["#7A3A10", "#2A1205", "#FFD166"], ["#8A2C14", "#2C0C06", "#FFC14D"], ["#064A6B", "#021B29", "#FFE9A8"],
  ["#5A3A12", "#1F1306", "#FFB347"], ["#4B1D6B", "#120A1E", "#FF8A2A"], ["#5C1426", "#1C060C", "#F2C46D"], ["#0B3D2E", "#2A0710", "#FFD166"],
];

function renderAgenda({ theme, month, monthIndex, year, items, img, seed, look, posters }) {
  const c = document.createElement("canvas"); c.width = W; c.height = H;
  const x = c.getContext("2d");
  let ink = "#fff", sub = "#E0DAEA", panel = "rgba(0,0,0,.55)", sh = true, accent;
  const grad = (a, b) => { const g = x.createLinearGradient(0, 0, W * 0.25, H); g.addColorStop(0, a); g.addColorStop(1, b); x.fillStyle = g; x.fillRect(0, 0, W, H); };
  if (look === "DARK") { grad("#221B30", "#0B0910"); glows(x, "#E8C766", seed, 5, 0.15); panel = "rgba(255,255,255,.08)"; accent = "#E8C766"; }
  else if (look === "LIGHT") { x.fillStyle = "#F7F3EC"; x.fillRect(0, 0, W, H); glows(x, "#FFB199", seed, 4, 0.2); ink = "#1A1424"; sub = "#5E5470"; panel = "#fff"; sh = false; accent = "#E2366B"; }
  else if (look === "MONTH") { const m = MONTHS[monthIndex]; grad(m[0], m[1]); glows(x, m[2], seed, 9, 0.3); panel = "rgba(0,0,0,.4)"; accent = m[2]; }
  else if (look === "MOSAIC" && posters.length) {
    const s = document.createElement("canvas"); s.width = 45; s.height = 80;
    const sx = s.getContext("2d"); const cols = 3, rows = Math.max(2, Math.ceil(posters.length / cols));
    for (let i = 0; i < cols * rows; i++) sx.drawImage(posters[i % posters.length], (i % cols) * 15, Math.floor(i / cols) * (80 / rows), 15, 80 / rows);
    x.imageSmoothingQuality = "high"; x.drawImage(s, 0, 0, W, H);
    x.fillStyle = "rgba(0,0,0,.55)"; x.fillRect(0, 0, W, H); accent = accentFrom(posters[0]);
  } else if (look === "MOSAIC") { grad("#221B30", "#0B0910"); accent = "#FF3D7F"; }
  else { accent = drawBackground(x, img, theme, seed); veils(x, 800, 1300, "rgba(0,0,0,.25)"); }

  const tw = W - 2 * MARGIN;
  shadow(x, sh, 14); x.fillStyle = accent; x.font = `500 40px ${TITLE_FONT}`;
  x.letterSpacing = "10px"; x.fillText(`AGENDA DES SOIRÉES · ${year}`, MARGIN, 250); x.letterSpacing = "0px";
  let y = 274;
  const mf = fit(x, month.toUpperCase(), (s) => `700 ${s}px ${TITLE_FONT}`, 220, 90, tw, 250, 1);
  shadow(x, sh, 26); x.fillStyle = ink; x.font = `700 ${mf.size}px ${TITLE_FONT}`;
  x.fillText(mf.lines[0], MARGIN, y + mf.size * 0.86); y += mf.h + 50;

  const shown = items.slice(0, 8), extra = items.length - shown.length;
  const bottom = extra > 0 ? 1600 : 1670, gap = 18;
  const rowH = shown.length ? Math.min(220, (bottom - y - gap * (shown.length - 1)) / shown.length) : 0;
  const chipInk = "#111"; // les couleurs d'accent sont toujours claires
  for (const it of shown) {
    shadow(x, false);
    if (!sh) { x.shadowColor = "rgba(0,0,0,.15)"; x.shadowBlur = 18; x.shadowOffsetY = 4; }
    x.fillStyle = panel; x.beginPath(); x.roundRect(MARGIN - 20, y, tw + 40, rowH, 28); x.fill();
    shadow(x, false);
    const cw = rowH * 0.95 - 28, cl = MARGIN - 6;
    x.fillStyle = accent; x.beginPath(); x.roundRect(cl, y + 14, cw, rowH - 28, 20); x.fill();
    x.fillStyle = chipInk; x.textAlign = "center";
    x.font = `600 ${rowH * 0.17}px ${TEXT_FONT}`; x.fillText(it.dayAbbr, cl + cw / 2, y + 14 + (rowH - 28) * 0.36);
    x.font = `700 ${rowH * 0.42}px ${TITLE_FONT}`; x.fillText(it.dayNum, cl + cw / 2, y + 14 + (rowH - 28) * 0.88);
    x.textAlign = "left";
    const tx = cl + cw + 30, tmax = MARGIN + tw + 4 - tx;
    const ts = Math.min(64, rowH * 0.3), is = Math.min(42, rowH * 0.2), top = y + (rowH - ts - 12 - is) / 2;
    x.font = `700 ${ts}px ${TITLE_FONT}`; x.fillStyle = ink; x.globalAlpha = it.cancelled ? 0.6 : 1;
    const t = ellipsize(x, it.title.toUpperCase(), tmax);
    x.fillText(t, tx, top + ts * 0.85);
    if (it.cancelled) { x.fillRect(tx, top + ts * 0.5, x.measureText(t).width, 4); }
    x.globalAlpha = 1;
    x.font = `400 ${is}px ${TEXT_FONT}`; x.fillStyle = it.cancelled ? "#FF5A6E" : sub;
    x.fillText(ellipsize(x, (it.cancelled ? "ANNULÉE · " : "") + it.info, tmax), tx, top + ts + 12 + is * 0.85);
    y += rowH + gap;
  }
  if (extra > 0) { x.fillStyle = accent; x.font = `500 46px ${TEXT_FONT}`; x.fillText(`+ ${extra} autre${extra > 1 ? "s soirées" : " soirée"}`, MARGIN, y + 46); }
  return c;
}

/** Bandeau rouge « SOIRÉE ANNULÉE » (copie de l'affiche). */
async function stampCancelled(blob) {
  const img = await loadImage(blob);
  const c = document.createElement("canvas"); c.width = img.width; c.height = img.height;
  const x = c.getContext("2d"); const w = c.width, h = c.height;
  x.drawImage(img, 0, 0); x.fillStyle = "rgba(0,0,0,.4)"; x.fillRect(0, 0, w, h);
  x.save(); x.translate(w / 2, h / 2); x.rotate(-14 * Math.PI / 180);
  const bh = w * 0.2;
  x.fillStyle = "rgba(229,36,59,.95)"; x.fillRect(-w * 1.5, -bh / 2, w * 3, bh);
  x.fillStyle = "rgba(255,255,255,.6)"; x.fillRect(-w * 1.5, -bh * 0.38, w * 3, w * 0.006); x.fillRect(-w * 1.5, bh * 0.38, w * 3, w * 0.006);
  x.fillStyle = "#fff"; x.textAlign = "center"; x.font = `700 ${w * 0.105}px ${TITLE_FONT}`;
  x.fillText("SOIRÉE ANNULÉE", 0, w * 0.105 * 0.36);
  x.restore();
  return toBlob(c);
}

// ------------------------------------------------------------------
//  Partage (menu Partager d'iOS / Android : Instagram, Facebook, Enregistrer…)
// ------------------------------------------------------------------
function share(blob, name = "soiree-story.jpg") {
  if (!blob) { toast("Génère d'abord l'image"); return; }
  const file = new File([blob], name, { type: "image/jpeg" });
  if (navigator.canShare && navigator.canShare({ files: [file] })) {
    navigator.share({ files: [file] }).catch((e) => { if (e.name !== "AbortError") toast("Partage impossible : " + e.message); });
  } else {
    const a = document.createElement("a"); a.href = URL.createObjectURL(blob); a.download = name;
    document.body.appendChild(a); a.click(); a.remove();
    toast("Image téléchargée : publie-la depuis ta galerie");
  }
}

// ------------------------------------------------------------------
//  Aperçu plein écran
// ------------------------------------------------------------------
let ovShareBlob = null, ovOnBack = null, ovOnDelete = null;
function openOverlay(blob, { title = "", shareLabel = "🚀 Partager", backLabel = "✏ Modifier", onBack = null, onDelete = null } = {}) {
  ovShareBlob = blob; ovOnBack = onBack; ovOnDelete = onDelete;
  $("#ovImg").src = URL.createObjectURL(blob);
  $("#ovTitle").textContent = title;
  $("#ovShare").textContent = shareLabel;
  $("#ovBack").textContent = backLabel;
  $("#ovDelete").hidden = !onDelete;
  $("#ovChrome").classList.remove("off");
  $("#overlay").hidden = false;
}
const closeOverlay = () => ($("#overlay").hidden = true);
$("#ovClose").onclick = closeOverlay;
$("#ovStage").onclick = () => $("#ovChrome").classList.toggle("off");
$("#ovShare").onclick = () => share(ovShareBlob);
$("#ovBack").onclick = () => { closeOverlay(); ovOnBack && ovOnBack(); };
$("#ovDelete").onclick = () => { if (confirm("Supprimer cette soirée ? Elle sera retirée de l'agenda avec son image.")) { closeOverlay(); ovOnDelete && ovOnDelete(); } };

function sheet(title, body) {
  $("#sheetTitle").textContent = title;
  const b = $("#sheetBody"); b.innerHTML = ""; body(b);
  $("#sheet").hidden = false;
}
$("#sheet").onclick = (e) => { if (e.target.id === "sheet") $("#sheet").hidden = true; };
function sheetButton(parent, label, cls, fn) {
  const b = document.createElement("button"); b.className = cls; b.textContent = label;
  b.onclick = () => { $("#sheet").hidden = true; fn(); }; parent.appendChild(b);
}

// ------------------------------------------------------------------
//  Onglets
// ------------------------------------------------------------------
function show(view) {
  document.querySelectorAll(".view").forEach((v) => v.classList.toggle("active", v.id === "view-" + view));
  document.querySelectorAll(".tabs button").forEach((b) => b.classList.toggle("on", b.dataset.view === view));
  window.scrollTo(0, 0);
  if (view === "agenda") refreshAgenda();
}
document.querySelectorAll(".tabs button").forEach((b) => (b.onclick = () => show(b.dataset.view)));

// ------------------------------------------------------------------
//  Vue Soirée
// ------------------------------------------------------------------
const F = { theme: $("#fTheme"), title: $("#fTitle"), style: $("#fStyle"), date: $("#fDate"), time: $("#fTime"), place: $("#fPlace"), details: $("#fDetails"), cancelled: $("#fCancelled") };
for (const k of Object.keys(STYLES)) { F.style.add(new Option(k, k)); $("#aStyle").add(new Option(k, k)); }
F.style.value = store.get("style", AUTO);
F.style.onchange = () => store.set("style", F.style.value);

const S = { id: null, placeType: "", bg: null, bgBlob: null, bgKey: "", raw: null, shown: null, cancelled: false, busy: false, styleUsed: "" };

function resetForm(keepPlace = true) {
  Object.assign(S, { id: null, placeType: "", bg: null, bgBlob: null, bgKey: "", raw: null, shown: null, cancelled: false, styleUsed: "" });
  F.theme.value = ""; F.title.value = ""; F.details.value = ""; F.cancelled.checked = false;
  F.place.value = keepPlace ? store.get("place") : ""; F.date.value = ""; F.time.value = "21:00";
  $("#partyTitle").textContent = "Soirée Story"; $("#partySub").textContent = "Nouvelle soirée";
  $("#cardStatus").hidden = true; $("#partyResult").hidden = true; $("#partyStatusEmpty").textContent = "";
  $("#btnPublish").hidden = true; $("#btnGenerate").classList.remove("ready"); $("#btnGenerate").textContent = "✨ Générer l'image";
}

function readParty() {
  const theme = F.theme.value.trim(), place = F.place.value.trim();
  const miss = [];
  if (!theme) miss.push("le thème"); if (!F.date.value) miss.push("la date"); if (!F.time.value) miss.push("l'heure"); if (!place) miss.push("le lieu");
  if (miss.length) { toast("Il manque " + miss.join(", ")); return null; }
  const d = new Date(F.date.value + "T" + F.time.value);
  store.set("place", place); store.set("theme", theme);
  return { theme, title: F.title.value.trim(), place, details: F.details.value.trim(), time: d.getTime(), dateText: fmtLongDate(d), timeText: fmtHour(d) };
}

async function updateShown() {
  S.shown = S.raw ? (S.cancelled ? await stampCancelled(S.raw) : S.raw) : null;
  if (S.shown) $("#partyPoster").src = URL.createObjectURL(S.shown);
}

function readyState() {
  $("#partyResult").hidden = false; $("#partyActions").hidden = false;
  $("#btnPublish").hidden = false; $("#btnGenerate").classList.add("ready"); $("#btnGenerate").textContent = "✨ Mettre à jour";
}

async function generate(force = false) {
  if (S.busy) return;
  const p = readParty(); if (!p) return;
  const style = F.style.value;
  const key = [p.theme, p.place, style].join("|");
  const fetchNew = force || !S.bg || S.bgKey !== key;
  S.busy = true; $("#btnGenerate").disabled = true;
  $("#partyResult").hidden = false; $("#partySpin").hidden = false;
  $("#partyStatus").textContent = fetchNew ? `L'IA imagine « ${p.theme} »… (20 à 60 s)` : "Mise en page…";
  document.querySelector("#partyPosterBox").scrollIntoView({ behavior: "smooth", block: "center" });
  let err = null;
  try {
    await loadFonts();
    if (fetchNew) {
      try {
        const { prompt, chosen } = await buildPrompt(p.theme, style, p.place, S.placeType, false);
        S.bgBlob = await fetchImage(prompt); S.bg = await loadImage(S.bgBlob); S.styleUsed = chosen;
      } catch (e) { err = e.message; S.bg = null; S.bgBlob = null; }
      S.bgKey = key;
    }
    const canvas = renderParty(p, S.bg, (p.time / 1000) | 0);
    S.raw = await toBlob(canvas);
    await updateShown();
    await saveEvent(p);
    readyState();
    $("#partyStatus").textContent = S.bg
      ? `Image prête ✔ Style : ${S.styleUsed || "—"}. Touche-la pour l'aperçu plein écran.`
      : `Image IA indisponible (${err || "erreur"}) : fond graphique utilisé. Réessaie avec « Mettre à jour ».`;
  } catch (e) {
    $("#partyStatus").textContent = "Erreur : " + e.message;
  } finally {
    S.busy = false; $("#btnGenerate").disabled = false; $("#partySpin").hidden = true;
  }
}

async function saveEvent(p) {
  const isNew = !S.id;
  S.id = S.id || Date.now();
  await DB.putEvent({ id: S.id, time: p.time, theme: p.theme, title: p.title, place: p.place, placeType: S.placeType, details: p.details, cancelled: S.cancelled, style: F.style.value });
  await DB.putImages(S.id, { poster: S.raw, bg: S.bgBlob, bgKey: S.bgKey, styleUsed: S.styleUsed });
  $("#cardStatus").hidden = false;
  $("#partyTitle").textContent = p.title || p.theme;
  $("#partySub").textContent = "Dans ton agenda · " + p.dateText;
  if (isNew) toast("Ajoutée à l'agenda ✔");
}

async function loadEvent(id) {
  const e = await DB.getEvent(id); if (!e) return;
  resetForm(false);
  const d = new Date(e.time);
  Object.assign(S, { id: e.id, placeType: e.placeType || "", cancelled: !!e.cancelled });
  F.theme.value = e.theme; F.title.value = e.title; F.place.value = e.place; F.details.value = e.details;
  F.date.value = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  F.time.value = `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
  F.cancelled.checked = !!e.cancelled;
  if (e.style && STYLES[e.style] !== undefined) F.style.value = e.style;
  $("#partyTitle").textContent = e.title || e.theme; $("#partySub").textContent = "Dans ton agenda · " + fmtLongDate(d);
  $("#cardStatus").hidden = false;
  const im = await DB.getImages(id);
  if (im && im.poster) {
    S.raw = im.poster; S.bgBlob = im.bg || null; S.bgKey = im.bgKey || ""; S.styleUsed = im.styleUsed || "";
    if (S.bgBlob) S.bg = await loadImage(S.bgBlob);
    await updateShown(); readyState();
    $("#partyStatus").textContent = "Image enregistrée de cette soirée. Modifie un champ puis « Mettre à jour », ou partage-la telle quelle.";
  }
  show("party");
}

$("#btnGenerate").onclick = () => generate(false);
$("#btnAgain").onclick = () => generate(true);
$("#btnPublish").onclick = () => share(S.shown);
$("#btnSave").onclick = () => share(S.shown);
$("#partyPoster").onclick = $("#btnPreview").onclick = () => S.shown && openOverlay(S.shown, { title: F.title.value || F.theme.value, onBack: () => {} });
const newParty = () => { resetForm(true); window.scrollTo(0, 0); };
$("#btnNew").onclick = $("#btnNewParty").onclick = newParty;
F.cancelled.onchange = async () => {
  S.cancelled = F.cancelled.checked;
  if (S.id) { const e = await DB.getEvent(S.id); if (e) { e.cancelled = S.cancelled; await DB.putEvent(e); } }
  await updateShown();
  toast(S.cancelled ? "Soirée marquée annulée : partage l'affiche pour prévenir" : "Soirée rétablie ✔");
};
$("#btnDelete").onclick = async () => {
  if (!S.id || !confirm("Supprimer cette soirée ? Elle sera retirée de l'agenda avec son image.")) return;
  await DB.delEvent(S.id); toast("Soirée supprimée"); newParty();
};

// ---- Lieu : suggestions (proches de toi si tu l'autorises)
let placeTimer, placeTypes = {};
function bias() {
  const v = store.get("bias"); return v ? JSON.parse(v) : null;
}
F.place.addEventListener("focus", () => {
  if (store.get("locAsked") || !navigator.geolocation) return;
  store.set("locAsked", "1");
  navigator.geolocation.getCurrentPosition((p) => store.set("bias", JSON.stringify([p.coords.latitude, p.coords.longitude])), () => {}, { maximumAge: 864e5, timeout: 8000 });
});
F.place.addEventListener("input", () => {
  S.placeType = "";
  clearTimeout(placeTimer);
  const q = F.place.value.trim().replace(/&/g, " and ");
  if (q.length < 3) { $("#placeList").hidden = true; return; }
  placeTimer = setTimeout(() => searchPlaces(q), 300);
});
async function placeQuery(q) {
  const b = bias() || [46.6, 2.4];
  const r = await fetch(`${API}/places?q=${encodeURIComponent(q)}&lat=${b[0]}&lon=${b[1]}`);
  if (!r.ok) return [];
  const j = await r.json(); const fr = [], other = [];
  for (const f of j.features || []) {
    const p = f.properties || {};
    const street = [p.housenumber, p.street].filter(Boolean).join(" ");
    const parts = [...new Set([p.name, street, p.city || p.county].filter(Boolean))];
    if (!parts.length) continue;
    const label = parts.join(", ");
    if (p.osm_value) placeTypes[label] = `${p.osm_key}:${p.osm_value}`;
    (p.countrycode === "FR" ? fr : other).push(label);
  }
  return [...fr, ...other];
}
async function searchPlaces(q) {
  try {
    let list = await placeQuery(q);
    const words = q.split(" ");
    if (list.length < 4 && words.length >= 2) list = [...new Set([...list, ...(await placeQuery(words.slice(0, -1).join(" ")))])];
    const box = $("#placeList"); box.innerHTML = "";
    list.slice(0, 7).forEach((label) => {
      const b = document.createElement("button"); b.textContent = label;
      b.onclick = () => { F.place.value = label; S.placeType = placeTypes[label] || ""; box.hidden = true; };
      box.appendChild(b);
    });
    box.hidden = !list.length;
  } catch (e) { /* hors ligne */ }
}
document.addEventListener("click", (e) => { if (!e.target.closest(".placebox")) $("#placeList").hidden = true; });
$("#btnMap").onclick = (e) => {
  e.preventDefault();
  const q = F.place.value.trim(); if (!q) { toast("Tape d'abord un lieu"); return; }
  window.open("https://www.google.com/maps/search/?api=1&query=" + encodeURIComponent(q), "_blank");
};

// ---- Dictée : la phrase est analysée par l'IA qui remplit les champs
$("#btnVoice").onclick = () => sheet("🎤 Décris ta soirée", (b) => {
  const ta = document.createElement("textarea"); ta.rows = 4;
  ta.placeholder = isIOS ? "Touche ici puis le micro 🎤 du clavier pour dicter…" : "Écris ou dicte ta soirée…";
  b.appendChild(ta);
  const Rec = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (Rec) {
    const mic = document.createElement("button"); mic.className = "secondary"; mic.textContent = "🎙 Parler";
    mic.onclick = () => {
      const r = new Rec(); r.lang = "fr-FR"; r.interimResults = true;
      mic.textContent = "🔴 J'écoute…";
      r.onresult = (ev) => { ta.value = Array.from(ev.results).map((x) => x[0].transcript).join(" "); };
      r.onend = () => (mic.textContent = "🎙 Parler");
      r.onerror = () => { mic.textContent = "🎙 Parler"; toast("Micro indisponible : utilise celui du clavier"); };
      r.start();
    };
    b.appendChild(mic);
  }
  const go = document.createElement("button"); go.className = "primary"; go.textContent = "✨ Remplir les champs";
  go.onclick = async () => {
    const text = ta.value.trim(); if (!text) { toast("Décris d'abord ta soirée"); return; }
    go.disabled = true; go.textContent = "L'IA remplit les champs…";
    await fillFromText(text);
    $("#sheet").hidden = true;
  };
  b.appendChild(go);
  setTimeout(() => ta.focus(), 100);
});

async function fillFromText(text) {
  const today = new Date().toLocaleDateString(FR, { weekday: "long", day: "numeric", month: "long", year: "numeric" });
  const system = "Tu extrais les informations d'une annonce de soirée dictée à voix haute en français. " +
    `Nous sommes le ${today}. Réponds UNIQUEMENT avec un objet JSON, sans texte autour, avec ces clés : ` +
    '"theme" (le thème ou l\'ambiance de la soirée, enrichi des éléments visuels cités : décor, costumes, objets), ' +
    '"title" (un titre court et accrocheur de 1 à 4 mots ; reprends celui dicté s\'il y en a un, sinon invente-le d\'après le thème), ' +
    '"date" (format AAAA-MM-JJ ; calcule les dates relatives comme « samedi prochain » ou « le 18 » à partir d\'aujourd\'hui, toujours dans le futur), ' +
    '"time" (format HH:MM sur 24 h ; « 9 heures du soir » = 21:00), ' +
    '"place" (le lieu tel que dit, avec la ville si elle est citée), ' +
    '"details" (infos pratiques : prix, dress code, DJ, réservation…, en une ou deux phrases courtes, bien écrites). ' +
    "Mets null pour toute information non dite. Corrige les fautes de la dictée.";
  try {
    const raw = await askText(system, "Dictée : " + text);
    const j = JSON.parse(raw.slice(raw.indexOf("{"), raw.lastIndexOf("}") + 1));
    const v = (k) => (j[k] && j[k] !== "null" ? String(j[k]).trim() : "");
    if (v("theme")) F.theme.value = v("theme");
    if (v("title")) F.title.value = v("title");
    if (v("place")) { F.place.value = v("place"); S.placeType = ""; }
    if (v("details")) F.details.value = v("details");
    if (/^\d{4}-\d{2}-\d{2}$/.test(v("date"))) F.date.value = v("date");
    const t = v("time").match(/(\d{1,2})\s*[:hH]\s*(\d{2})?/);
    if (t) F.time.value = String(+t[1]).padStart(2, "0") + ":" + (t[2] || "00");
    const miss = [];
    if (!F.date.value) miss.push("la date"); if (!F.place.value) miss.push("le lieu");
    toast(miss.length ? "Il manque encore " + miss.join(", ") : "Champs remplis ✔ Vérifie-les, puis « Générer »");
  } catch (e) {
    F.theme.value = F.theme.value || text;
    toast("IA indisponible : j'ai mis ta phrase dans le thème");
  }
}

// ------------------------------------------------------------------
//  Vue Agenda
// ------------------------------------------------------------------
const now = new Date();
const A = { y: now.getFullYear(), m: now.getMonth(), list: [], bg: null, bgKey: "", raw: null };
for (const [k, v] of Object.entries(LOOKS)) $("#aLook").add(new Option(v, k));
$("#aLook").value = store.get("look", "AI");
$("#aStyle").value = store.get("aStyle", AUTO);
$("#aTheme").value = store.get("aTheme");
const syncLook = () => { $("#aAi").hidden = $("#aLook").value !== "AI"; store.set("look", $("#aLook").value); };
$("#aLook").onchange = syncLook; syncLook();
$("#aStyle").onchange = () => store.set("aStyle", $("#aStyle").value);
$("#mPrev").onclick = () => { if (--A.m < 0) { A.m = 11; A.y--; } refreshAgenda(); };
$("#mNext").onclick = () => { if (++A.m > 11) { A.m = 0; A.y++; } refreshAgenda(); };
$("#btnAgendaNew").onclick = () => { newParty(); show("party"); };

async function monthEvents() {
  const all = await DB.allEvents();
  return all.filter((e) => { const d = new Date(e.time); return d.getFullYear() === A.y && d.getMonth() === A.m; }).sort((a, b) => a.time - b.time);
}

async function refreshAgenda() {
  $("#mLabel").textContent = monthName(A.y, A.m) + " " + A.y;
  A.list = await monthEvents();
  $("#mCount").textContent = A.list.length ? `${A.list.length} soirée${A.list.length > 1 ? "s" : ""}` : "Aucune soirée";
  $("#eventEmpty").hidden = !!A.list.length;
  const box = $("#eventList"); box.innerHTML = "";
  for (const e of A.list) {
    const d = new Date(e.time);
    const row = document.createElement("div"); row.className = "event" + (e.cancelled ? " cancelled" : "");
    const th = document.createElement("div"); th.className = "thumb"; th.textContent = fmtDayAbbr(d) + "\n" + d.getDate(); th.style.whiteSpace = "pre";
    row.appendChild(th);
    DB.getImages(e.id).then((im) => {
      if (im && im.poster) { const img = document.createElement("img"); img.className = "thumb"; img.alt = ""; img.src = URL.createObjectURL(im.poster); th.replaceWith(img); }
    });
    const txt = document.createElement("div"); txt.className = "txt";
    const when = document.createElement("div"); when.className = "when"; when.textContent = fmtLongDate(d) + " · " + fmtHour(d);
    const name = document.createElement("div"); name.className = "name"; name.textContent = e.title || e.theme;
    const where = document.createElement("div"); where.className = "where"; where.textContent = "📍 " + e.place;
    txt.append(when, name, where);
    if (e.cancelled) { const bd = document.createElement("span"); bd.className = "badge"; bd.textContent = "ANNULÉE"; txt.appendChild(bd); }
    txt.onclick = () => openEvent(e);
    const more = document.createElement("button"); more.className = "more"; more.textContent = "⋮"; more.setAttribute("aria-label", "Options");
    more.onclick = () => eventMenu(e);
    row.append(txt, more);
    box.appendChild(row);
  }
}

function eventMenu(e) {
  sheet(e.title || e.theme, (b) => {
    sheetButton(b, "✏ Modifier", "secondary", () => loadEvent(e.id));
    sheetButton(b, e.cancelled ? "↩ Rétablir la soirée" : "🚫 Marquer comme annulée", "secondary", async () => {
      e.cancelled = !e.cancelled; await DB.putEvent(e); refreshAgenda();
      toast(e.cancelled ? "Soirée marquée annulée" : "Soirée rétablie ✔");
    });
    sheetButton(b, "🗑 Supprimer", "secondary danger", async () => {
      if (!confirm("Supprimer cette soirée ? Elle sera retirée de l'agenda avec son image.")) return;
      await DB.delEvent(e.id); refreshAgenda(); toast("Soirée supprimée");
    });
  });
}

async function openEvent(e) {
  const im = await DB.getImages(e.id);
  if (!im || !im.poster) { toast("Pas encore d'image : génère-la"); loadEvent(e.id); return; }
  const blob = e.cancelled ? await stampCancelled(im.poster) : im.poster;
  openOverlay(blob, {
    title: (e.title || e.theme) + " · " + fmtLongDate(new Date(e.time)),
    shareLabel: e.cancelled ? "📢 Annoncer l'annulation" : "🔁 Repartager",
    onBack: () => loadEvent(e.id),
    onDelete: async () => { await DB.delEvent(e.id); refreshAgenda(); toast("Soirée supprimée"); },
  });
}

$("#btnAgendaGen").onclick = async () => {
  const list = await monthEvents();
  if (!list.length) { toast("Aucune soirée ce mois-ci : crée d'abord des soirées"); return; }
  const look = $("#aLook").value, mName = monthName(A.y, A.m);
  const typed = $("#aTheme").value.trim(); store.set("aTheme", typed);
  const theme = typed || `programme des soirées de ${mName.toLowerCase()} : ` + [...new Set(list.map((e) => e.theme))].slice(0, 4).join(", ");
  const items = list.map((e) => { const d = new Date(e.time); return { dayAbbr: fmtDayAbbr(d), dayNum: String(d.getDate()), title: e.title || e.theme, info: fmtHour(d) + " · " + e.place, cancelled: !!e.cancelled }; });
  $("#agendaResult").hidden = false; $("#agendaSpin").hidden = false; $("#btnAgendaGen").disabled = true;
  $("#agendaStatus").textContent = look === "AI" ? `L'IA imagine « ${theme} »… (20 à 60 s)` : "Mise en page…";
  let err = null;
  try {
    await loadFonts();
    let posters = [];
    if (look === "AI") {
      const counts = {}; list.forEach((e) => (counts[e.place] = (counts[e.place] || 0) + 1));
      const venue = Object.keys(counts).sort((a, b) => counts[b] - counts[a])[0] || "";
      const key = theme + "|" + venue + "|" + $("#aStyle").value;
      if (!A.bg || A.bgKey !== key) {
        try {
          const { prompt } = await buildPrompt(theme, $("#aStyle").value, venue, "", true);
          A.bg = await loadImage(await fetchImage(prompt));
        } catch (e) { err = e.message; A.bg = null; }
        A.bgKey = key;
      }
    } else if (look === "MOSAIC") {
      for (const e of list) { const im = await DB.getImages(e.id); if (im && im.poster) posters.push(await loadImage(im.poster)); }
    }
    const c = renderAgenda({ theme, month: mName, monthIndex: A.m, year: A.y, items, img: A.bg, seed: A.y * 12 + A.m, look, posters });
    A.raw = await toBlob(c);
    $("#agendaPoster").src = URL.createObjectURL(A.raw);
    $("#agendaActions").hidden = false;
    $("#agendaStatus").textContent = look !== "AI" ? "Agenda prêt ✔" : A.bg ? "Agenda prêt ✔" : `Image IA indisponible (${err}) : fond graphique utilisé.`;
    $("#agendaPoster").scrollIntoView({ behavior: "smooth", block: "center" });
  } catch (e) {
    $("#agendaStatus").textContent = "Erreur : " + e.message;
  } finally { $("#agendaSpin").hidden = true; $("#btnAgendaGen").disabled = false; }
};
$("#btnAgendaShare").onclick = () => share(A.raw, "agenda-soirees.jpg");
$("#agendaPoster").onclick = $("#btnAgendaPreview").onclick = () => A.raw && openOverlay(A.raw, { title: "Agenda · " + monthName(A.y, A.m), backLabel: "Fermer" });

// ------------------------------------------------------------------
//  Vue Réglages
// ------------------------------------------------------------------
const standalone = window.matchMedia("(display-mode: standalone)").matches || navigator.standalone;
$("#installHint").textContent = standalone ? "✔ L'appli est installée sur ton écran d'accueil." : "Pour l'utiliser comme une vraie appli :";
$("#installSteps").innerHTML = standalone ? "" : (isIOS
  ? "<li>Ouvre ce lien dans <b>Safari</b>.</li><li>Touche le bouton <b>Partager</b> (carré avec une flèche).</li><li>Choisis <b>« Sur l'écran d'accueil »</b> puis <b>Ajouter</b>.</li>"
  : "<li>Ouvre le menu du navigateur <b>⋮</b>.</li><li>Choisis <b>« Installer l'application »</b> ou <b>« Ajouter à l'écran d'accueil »</b>.</li>");
$("#versionLabel").textContent = "Soirée Story " + VERSION;
$("#btnShareApp").onclick = () => {
  const text = "Je t'envoie Soirée Story, l'appli qui crée les annonces de soirées en story Insta/Facebook 🎉\niPhone : ouvre ce lien dans Safari, puis Partager → « Sur l'écran d'accueil ».";
  if (navigator.share) navigator.share({ title: "Soirée Story", text, url: APP_URL }).catch(() => {});
  else { navigator.clipboard && navigator.clipboard.writeText(text + "\n" + APP_URL); toast("Lien copié ✔"); }
};
$("#btnExport").onclick = async () => {
  const events = await DB.allEvents(); const images = {};
  for (const e of events) {
    const im = await DB.getImages(e.id);
    if (im) images[e.id] = { poster: im.poster ? await blobToDataURL(im.poster) : null, bg: im.bg ? await blobToDataURL(im.bg) : null, bgKey: im.bgKey || "", styleUsed: im.styleUsed || "" };
  }
  const blob = new Blob([JSON.stringify({ app: "soiree-story-web", version: 1, events, images })], { type: "application/json" });
  const file = new File([blob], "soiree-story-sauvegarde.json", { type: "application/json" });
  if (navigator.canShare && navigator.canShare({ files: [file] })) navigator.share({ files: [file] }).catch(() => {});
  else { const a = document.createElement("a"); a.href = URL.createObjectURL(blob); a.download = file.name; a.click(); }
};
$("#importFile").onchange = async (ev) => {
  const f = ev.target.files[0]; if (!f) return;
  try {
    const j = JSON.parse(await f.text());
    if (j.app !== "soiree-story-web") throw new Error();
    for (const e of j.events) await DB.putEvent(e);
    for (const [id, im] of Object.entries(j.images || {})) {
      await DB.putImages(Number(id), { poster: im.poster ? await dataURLToBlob(im.poster) : null, bg: im.bg ? await dataURLToBlob(im.bg) : null, bgKey: im.bgKey, styleUsed: im.styleUsed });
    }
    toast(`${j.events.length} soirée(s) restaurée(s) ✔`);
  } catch (e) { toast("Ce fichier n'est pas une sauvegarde Soirée Story"); }
  ev.target.value = "";
};

// ------------------------------------------------------------------
//  Démarrage
// ------------------------------------------------------------------
resetForm(true);
F.theme.value = store.get("theme");
if (!API) toast("Serveur non configuré : les images IA seront remplacées par un fond graphique");
if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(() => {});
loadFonts();
}
