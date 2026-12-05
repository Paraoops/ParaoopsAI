// Paraoops Ai backend: keeps the paid API keys off the phone.
//   ELEVENLABS_API_KEY  -> voice cloning + cloned narration (optional)
//   OPENAI_API_KEY      -> AI scene images (optional)
//   IMAGE_MODEL         -> image model name (default gpt-image-1.5)
//   GEMINI_API_KEY      -> animated clips from scenes, using Google Veo (optional)
//   VIDEO_MODEL         -> Veo model name (default veo-3.1-fast-generate-preview)
//   APP_TOKEN           -> shared secret the app sends (required)
// Run:  APP_TOKEN=some-long-secret ELEVENLABS_API_KEY=... OPENAI_API_KEY=... npm start
const express = require("express");
const multer = require("multer");

const TOKEN = process.env.APP_TOKEN;
const ELEVEN_KEY = process.env.ELEVENLABS_API_KEY;
const OPENAI_KEY = process.env.OPENAI_API_KEY;
const IMAGE_MODEL = process.env.IMAGE_MODEL || "gpt-image-1.5";
const GEMINI_KEY = process.env.GEMINI_API_KEY;
const VIDEO_MODEL = process.env.VIDEO_MODEL || "veo-3.1-fast-generate-preview";
if (!TOKEN) {
  console.error("Set the APP_TOKEN environment variable.");
  process.exit(1);
}

const ELEVEN = "https://api.elevenlabs.io/v1";
const OPENAI = "https://api.openai.com/v1";
const GEMINI = "https://generativelanguage.googleapis.com/v1beta";
const upload = multer({ storage: multer.memoryStorage(), limits: { fileSize: 25 * 1024 * 1024 } });
const app = express();
app.use(express.json({ limit: "20kb" }));

// Very basic protection: the app must send the shared token.
app.use((req, res, next) => {
  if (req.get("x-app-token") !== TOKEN) return res.status(401).json({ error: "Unauthorized" });
  next();
});

const needEleven = (req, res, next) =>
  ELEVEN_KEY ? next() : res.status(503).json({ error: "Voice features are not configured on the server" });
const needOpenAI = (req, res, next) =>
  OPENAI_KEY ? next() : res.status(503).json({ error: "Image generation is not configured on the server" });

const needGemini = (req, res, next) =>
  GEMINI_KEY ? next() : res.status(503).json({ error: "Animation is not configured on the server" });

const elevenError = (data, fallback) =>
  (data && data.detail && (data.detail.message || (typeof data.detail === "string" && data.detail))) || fallback;
const openaiError = (data, fallback) => (data && data.error && data.error.message) || fallback;
const validVoiceId = (id) => typeof id === "string" && /^[A-Za-z0-9]{10,40}$/.test(id);

// ---------------- Voice ----------------

// Create a voice clone from the user's recorded sample
app.post("/clone", needEleven, upload.single("sample"), async (req, res) => {
  try {
    if (!req.file) return res.status(400).json({ error: "Missing audio sample" });
    const form = new FormData();
    form.append("name", String(req.body.name || "Paraoops voice").slice(0, 50));
    form.append("files", new Blob([req.file.buffer], { type: req.file.mimetype }), req.file.originalname || "sample.m4a");
    form.append("remove_background_noise", "true");

    const r = await fetch(`${ELEVEN}/voices/add`, { method: "POST", headers: { "xi-api-key": ELEVEN_KEY }, body: form });
    const data = await r.json().catch(() => ({}));
    if (!r.ok) return res.status(r.status).json({ error: elevenError(data, "Voice cloning was rejected") });
    res.json({ voiceId: data.voice_id });
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: "Voice cloning failed" });
  }
});

// Speak text in the cloned voice -> MP3
app.post("/speak", needEleven, async (req, res) => {
  try {
    const { voiceId, text } = req.body || {};
    if (!validVoiceId(voiceId)) return res.status(400).json({ error: "Invalid voice" });
    if (typeof text !== "string" || !text.trim() || text.length > 1000)
      return res.status(400).json({ error: "Text must be 1-1000 characters" });

    const r = await fetch(`${ELEVEN}/text-to-speech/${voiceId}?output_format=mp3_44100_128`, {
      method: "POST",
      headers: { "xi-api-key": ELEVEN_KEY, "Content-Type": "application/json", Accept: "audio/mpeg" },
      body: JSON.stringify({ text, model_id: "eleven_multilingual_v2" }),
    });
    if (!r.ok) {
      const data = await r.json().catch(() => ({}));
      return res.status(r.status).json({ error: elevenError(data, "Speech generation failed") });
    }
    res.set("Content-Type", "audio/mpeg");
    res.send(Buffer.from(await r.arrayBuffer()));
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: "Speech generation failed" });
  }
});

// Delete a clone (so the user can remove their voice)
app.delete("/voice/:id", needEleven, async (req, res) => {
  try {
    if (!validVoiceId(req.params.id)) return res.status(400).json({ error: "Invalid voice" });
    const r = await fetch(`${ELEVEN}/voices/${req.params.id}`, { method: "DELETE", headers: { "xi-api-key": ELEVEN_KEY } });
    if (!r.ok && r.status !== 404) {
      const data = await r.json().catch(() => ({}));
      return res.status(r.status).json({ error: elevenError(data, "Could not delete voice") });
    }
    res.json({ deleted: true });
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: "Could not delete voice" });
  }
});

// ---------------- Images ----------------

const validPrompt = (p) => typeof p === "string" && p.trim().length > 0 && p.length <= 4000;

async function sendImage(r, res) {
  const data = await r.json().catch(() => ({}));
  if (!r.ok) return res.status(r.status).json({ error: openaiError(data, "Image generation failed") });
  const b64 = data.data && data.data[0] && data.data[0].b64_json;
  if (!b64) return res.status(502).json({ error: "The image service returned no image" });
  res.set("Content-Type", "image/png");
  res.send(Buffer.from(b64, "base64"));
}

// New picture from a text prompt (portrait 1024x1536)
app.post("/image", needOpenAI, async (req, res) => {
  try {
    const { prompt } = req.body || {};
    if (!validPrompt(prompt)) return res.status(400).json({ error: "Prompt must be 1-4000 characters" });
    const r = await fetch(`${OPENAI}/images/generations`, {
      method: "POST",
      headers: { Authorization: `Bearer ${OPENAI_KEY}`, "Content-Type": "application/json" },
      body: JSON.stringify({ model: IMAGE_MODEL, prompt, size: "1024x1536", n: 1 }),
    });
    await sendImage(r, res);
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: "Image generation failed" });
  }
});

// New scene that keeps the characters from a reference image
app.post("/image/edit", needOpenAI, upload.single("image"), async (req, res) => {
  try {
    const prompt = req.body && req.body.prompt;
    if (!req.file) return res.status(400).json({ error: "Missing reference image" });
    if (!validPrompt(prompt)) return res.status(400).json({ error: "Prompt must be 1-4000 characters" });
    const form = new FormData();
    form.append("model", IMAGE_MODEL);
    form.append("prompt", "Keep the characters exactly the same as in the reference image (same faces, hair, clothes, colors). " + prompt);
    form.append("size", "1024x1536");
    form.append("image[]", new Blob([req.file.buffer], { type: req.file.mimetype || "image/png" }), "reference.png");
    const r = await fetch(`${OPENAI}/images/edits`, {
      method: "POST",
      headers: { Authorization: `Bearer ${OPENAI_KEY}` },
      body: form,
    });
    await sendImage(r, res);
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: "Image generation failed" });
  }
});

// ---------------- Animation (Google Veo, image -> short clip) ----------------
// Jobs take minutes, so the app starts one, then polls /animate/status.

app.post("/animate", needGemini, upload.single("image"), async (req, res) => {
  try {
    const prompt = req.body && req.body.prompt;
    const seconds = Number(req.body && req.body.seconds);
    if (!req.file) return res.status(400).json({ error: "Missing first-frame image" });
    if (!validPrompt(prompt)) return res.status(400).json({ error: "Prompt must be 1-4000 characters" });
    if (![4, 6, 8].includes(seconds)) return res.status(400).json({ error: "Clip length must be 4, 6 or 8 seconds" });

    const body = {
      instances: [{
        prompt,
        image: { bytesBase64Encoded: req.file.buffer.toString("base64"), mimeType: req.file.mimetype || "image/png" },
      }],
      parameters: { aspectRatio: "9:16", durationSeconds: seconds, personGeneration: "allow_adult" },
    };
    const r = await fetch(`${GEMINI}/models/${VIDEO_MODEL}:predictLongRunning`, {
      method: "POST",
      headers: { "x-goog-api-key": GEMINI_KEY, "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    const data = await r.json().catch(() => ({}));
    if (!r.ok) return res.status(r.status).json({ error: (data.error && data.error.message) || "Animation request was rejected" });
    res.json({ operation: data.name });
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: "Animation failed" });
  }
});

app.get("/animate/status", needGemini, async (req, res) => {
  try {
    const op = String(req.query.op || "");
    if (!/^models\/[A-Za-z0-9._-]+\/operations\/[A-Za-z0-9._-]+$/.test(op))
      return res.status(400).json({ error: "Invalid job" });
    const r = await fetch(`${GEMINI}/${op}`, { headers: { "x-goog-api-key": GEMINI_KEY } });
    const data = await r.json().catch(() => ({}));
    if (!r.ok) return res.status(r.status).json({ error: (data.error && data.error.message) || "Could not check the job" });
    if (!data.done) return res.json({ done: false });
    if (data.error) return res.json({ done: true, error: data.error.message || "Video generation failed" });

    const resp = data.response && data.response.generateVideoResponse;
    const sample = resp && resp.generatedSamples && resp.generatedSamples[0];
    const uri = sample && sample.video && sample.video.uri;
    if (!uri) {
      const reason = resp && resp.raiMediaFilteredReasons && resp.raiMediaFilteredReasons[0];
      return res.json({ done: true, error: reason || "No video was returned (it may have been blocked by safety filters)" });
    }
    res.json({ done: true, videoUri: uri });
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: "Could not check the job" });
  }
});

app.get("/animate/video", needGemini, async (req, res) => {
  try {
    const uri = String(req.query.uri || "");
    // Only ever fetch from Google's API host, never an arbitrary address
    if (!uri.startsWith("https://generativelanguage.googleapis.com/")) return res.status(400).json({ error: "Invalid video address" });
    const r = await fetch(uri, { headers: { "x-goog-api-key": GEMINI_KEY }, redirect: "follow" });
    if (!r.ok) return res.status(r.status).json({ error: "Could not download the clip" });
    res.set("Content-Type", "video/mp4");
    res.send(Buffer.from(await r.arrayBuffer()));
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: "Could not download the clip" });
  }
});

const port = process.env.PORT || 3000;
app.listen(port, () => console.log(`Paraoops backend listening on :${port}`));
