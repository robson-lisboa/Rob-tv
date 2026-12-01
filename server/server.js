"use strict";

const http = require("node:http");
const fs = require("node:fs");
const path = require("node:path");
const crypto = require("node:crypto");

const PORT = Number(process.env.PORT || 3000);
const ADMIN_USER = process.env.ADMIN_USER || "admin";
const ADMIN_PASSWORD = process.env.ADMIN_PASSWORD || "";
const DATA_DIR = process.env.DATA_DIR || path.join(__dirname, "data");
const DATA_FILE = path.join(DATA_DIR, "channels.json");
const PUBLIC_DIR = path.join(__dirname, "public");

if (!ADMIN_PASSWORD || ADMIN_PASSWORD.length < 16) {
  console.error("Configure ADMIN_PASSWORD com pelo menos 16 caracteres.");
  process.exit(1);
}

fs.mkdirSync(DATA_DIR, { recursive: true });

function readChannels() {
  try {
    const parsed = JSON.parse(fs.readFileSync(DATA_FILE, "utf8"));
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

function saveChannels(channels) {
  const temp = DATA_FILE + ".tmp";
  fs.writeFileSync(temp, JSON.stringify(channels, null, 2), { mode: 0o600 });
  fs.renameSync(temp, DATA_FILE);
}

function send(res, status, data, headers = {}) {
  res.writeHead(status, { "Content-Type": "application/json; charset=utf-8", "X-Content-Type-Options": "nosniff", ...headers });
  res.end(JSON.stringify(data));
}

function basicAuth(req, res) {
  const header = req.headers.authorization || "";
  if (!header.startsWith("Basic ")) {
    send(res, 401, { error: "Autenticação necessária." }, { "WWW-Authenticate": 'Basic realm="RobTV Server", charset="UTF-8"' });
    return false;
  }
  let decoded = "";
  try { decoded = Buffer.from(header.slice(6), "base64").toString("utf8"); } catch {}
  const split = decoded.indexOf(":");
  const user = split >= 0 ? decoded.slice(0, split) : "";
  const pass = split >= 0 ? decoded.slice(split + 1) : "";
  const userOk = safeEqual(user, ADMIN_USER);
  const passOk = safeEqual(pass, ADMIN_PASSWORD);
  if (!userOk || !passOk) {
    send(res, 401, { error: "Usuário ou senha inválidos." }, { "WWW-Authenticate": 'Basic realm="RobTV Server", charset="UTF-8"' });
    return false;
  }
  return true;
}

function safeEqual(a, b) {
  const aa = Buffer.from(String(a));
  const bb = Buffer.from(String(b));
  return aa.length === bb.length && crypto.timingSafeEqual(aa, bb);
}

function readBody(req, limit = 2 * 1024 * 1024) {
  return new Promise((resolve, reject) => {
    let data = "";
    req.setEncoding("utf8");
    req.on("data", chunk => {
      data += chunk;
      if (Buffer.byteLength(data) > limit) {
        reject(new Error("Corpo da requisição excedeu o limite."));
        req.destroy();
      }
    });
    req.on("end", () => resolve(data));
    req.on("error", reject);
  });
}

function parseM3U(text) {
  const lines = text.replace(/^\uFEFF/, "").split(/\r?\n/);
  const channels = [];
  let pending = null;
  for (const raw of lines) {
    const line = raw.trim();
    if (line.startsWith("#EXTINF:")) {
      const comma = line.lastIndexOf(",");
      const attrs = line.slice(0, comma > -1 ? comma : undefined);
      const name = comma > -1 ? line.slice(comma + 1).trim() : "Canal sem nome";
      const get = key => {
        const match = attrs.match(new RegExp(key + '="([^"]*)"'));
        return match ? match[1] : "";
      };
      pending = {
        name: name || "Canal sem nome",
        group: get("group-title") || "Outros",
        logo: get("tvg-logo"),
        tvgId: get("tvg-id")
      };
    } else if (line && !line.startsWith("#") && pending) {
      if (/^https?:\/\//i.test(line)) {
        channels.push({ id: crypto.randomUUID(), ...pending, url: line, enabled: true });
      }
      pending = null;
    }
  }
  return channels;
}

function validChannel(input) {
  if (!input || typeof input !== "object") return null;
  const name = String(input.name || "").trim().slice(0, 120);
  const url = String(input.url || "").trim();
  if (!name || !/^https?:\/\//i.test(url)) return null;
  return {
    id: String(input.id || crypto.randomUUID()),
    name,
    group: String(input.group || "Outros").trim().slice(0, 80) || "Outros",
    logo: String(input.logo || "").trim().slice(0, 500),
    tvgId: String(input.tvgId || "").trim().slice(0, 120),
    url,
    enabled: input.enabled !== false
  };
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, "http://localhost");
  const pathname = url.pathname;

  if (req.method === "GET" && pathname === "/health") {
    return send(res, 200, { status: "ok", service: "RobTV Server" });
  }

  if (req.method === "GET" && pathname === "/api/v1/channels") {
    const channels = readChannels().filter(c => c.enabled).map(({ id, name, group, logo, tvgId, url }) => ({ id, name, group, logo, tvgId, url }));
    return send(res, 200, { count: channels.length, channels });
  }

  if (req.method === "GET" && pathname === "/playlist.m3u") {
    const channels = readChannels().filter(c => c.enabled);
    const lines = ["#EXTM3U"];
    for (const c of channels) {
      const safe = value => String(value || "").replace(/["\r\n]/g, "");
      lines.push(`#EXTINF:-1 tvg-id="${safe(c.tvgId)}" tvg-logo="${safe(c.logo)}" group-title="${safe(c.group)}",${safe(c.name)}`);
      lines.push(c.url);
    }
    res.writeHead(200, { "Content-Type": "audio/x-mpegurl; charset=utf-8", "Content-Disposition": 'inline; filename="rob tv.m3u"'.replace("rob tv", "rob tv"), "Cache-Control": "no-store" });
    return res.end(lines.join("\n") + "\n");
  }

  if (pathname.startsWith("/api/admin/")) {
    if (!basicAuth(req, res)) return;
    if (req.method === "GET" && pathname === "/api/admin/channels") {
      return send(res, 200, { channels: readChannels() });
    }
    if (req.method === "POST" && pathname === "/api/admin/channels") {
      try {
        const input = JSON.parse(await readBody(req));
        const channel = validChannel(input);
        if (!channel) return send(res, 400, { error: "Informe nome e URL HTTP/HTTPS válida." });
        const channels = readChannels();
        channels.push(channel);
        saveChannels(channels);
        return send(res, 201, { channel });
      } catch (error) { return send(res, 400, { error: error.message || "JSON inválido." }); }
    }
    const match = pathname.match(/^\/api\/admin\/channels\/([\w-]+)$/);
    if (match && req.method === "PUT") {
      try {
        const input = JSON.parse(await readBody(req));
        const channel = validChannel({ ...input, id: match[1] });
        if (!channel) return send(res, 400, { error: "Informe nome e URL HTTP/HTTPS válida." });
        const channels = readChannels();
        const index = channels.findIndex(c => c.id === match[1]);
        if (index < 0) return send(res, 404, { error: "Canal não encontrado." });
        channels[index] = channel;
        saveChannels(channels);
        return send(res, 200, { channel });
      } catch (error) { return send(res, 400, { error: error.message || "JSON inválido." }); }
    }
    if (match && req.method === "DELETE") {
      const channels = readChannels();
      const next = channels.filter(c => c.id !== match[1]);
      if (next.length === channels.length) return send(res, 404, { error: "Canal não encontrado." });
      saveChannels(next);
      return send(res, 200, { ok: true });
    }
    if (req.method === "POST" && pathname === "/api/admin/import") {
      try {
        const body = JSON.parse(await readBody(req));
        if (typeof body.m3u !== "string" || !body.m3u.includes("#EXTM3U")) return send(res, 400, { error: "Cole um conteúdo M3U válido." });
        const imported = parseM3U(body.m3u);
        if (!imported.length) return send(res, 400, { error: "Nenhum canal com URL HTTP/HTTPS foi encontrado." });
        saveChannels(imported);
        return send(res, 200, { imported: imported.length });
      } catch (error) { return send(res, 400, { error: error.message || "Não foi possível importar." }); }
    }
    return send(res, 404, { error: "Rota administrativa não encontrada." });
  }

  if (req.method === "GET" && pathname === "/") {
    res.writeHead(200, { "Content-Type": "text/html; charset=utf-8", "X-Content-Type-Options": "nosniff" });
    return fs.createReadStream(path.join(PUBLIC_DIR, "index.html")).pipe(res);
  }
  return send(res, 404, { error: "Não encontrado." });
});

server.listen(PORT, "0.0.0.0", () => console.log(`RobTV Server ativo na porta ${PORT}`));
