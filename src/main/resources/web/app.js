const state = {
  offset: 0,
  limit: 40,
  jobs: [],
  total: 0,
  selected: null
};

const $ = (id) => document.getElementById(id);

function safeUrl(value) {
  try {
    const url = new URL(value, window.location.origin);
    if (url.protocol === "http:" || url.protocol === "https:") return url.href;
  } catch (error) {
    return "";
  }
  return "";
}

async function api(path, options = {}) {
  const headers = new Headers(options.headers || {});
  if (options.body && !(options.body instanceof FormData)) {
    headers.set("Content-Type", "application/json");
  }
  if (options.method && options.method !== "GET") {
    headers.set("X-Obs-Request", "1");
  }
  const response = await fetch(path, { ...options, headers });
  const type = response.headers.get("content-type") || "";
  const payload = type.includes("json") ? await response.json() : await response.text();
  if (!response.ok) {
    const message = payload && payload.error ? payload.error : "Request failed.";
    throw new Error(message);
  }
  return payload;
}

function setPhase(text, kind) {
  const node = $("phase");
  node.textContent = text;
  node.className = "phase" + (kind ? " " + kind : "");
}

function renderStatus(status) {
  $("web-version").textContent = status.webVersion;
  $("ext-version").textContent = status.webVersion;
  $("server-port").textContent = "Port " + status.port;
  $("clock").textContent = status.clock;
  $("window-note").textContent = status.overnightNote;
  $("next-run").textContent = status.nextRunNote || "";
  renderClient(status);

  const now = new Date(status.now);
  const eastern = new Date(now.toLocaleString("en-US", { timeZone: "America/New_York" }));
  const minutes = eastern.getHours() * 60 + eastern.getMinutes();
  $("now-mark").style.left = (minutes / 1440) * 100 + "%";

  document.querySelectorAll(".mode").forEach((button) => {
    button.setAttribute("aria-pressed", button.dataset.mode === status.mode ? "true" : "false");
  });
  if (document.activeElement !== $("interval")) {
    $("interval").value = status.intervalMinutes;
  }
  $("run").disabled = status.running;
  $("stop").disabled = !status.running;

  const kind = status.outcome === "ERROR" ? "error" : status.outcome === "WINDOW" || status.outcome === "STOPPED" ? "warn" : "";
  if (status.running) {
    setPhase(status.phase || "Working…", "");
  } else if (status.outcome === "ERROR") {
    setPhase("The last run stopped with an error. The log has the page it was on.", "error");
  } else if (status.outcome === "WINDOW") {
    setPhase("The overnight window closed at 7:00 AM Eastern. Saved listings are still in the grid.", "warn");
  } else if (status.outcome === "STOPPED") {
    setPhase("The last run was stopped. Saved listings stay in the grid.", "warn");
  } else if (status.jobCount === 0) {
    setPhase("No listings yet. Choose a board and run it.", "");
  } else {
    setPhase(status.phase + " · " + status.jobCount + " listings saved.", kind);
  }
  renderChanges(status);

  const boards = $("boards");
  const known = new Set([...boards.querySelectorAll(".board")].map((node) => node.dataset.id));
  if (known.size !== status.boards.length) {
    boards.replaceChildren();
    const filter = $("board-filter");
    filter.replaceChildren(new Option("All boards", ""));
    status.boards.forEach((board) => filter.append(new Option(board.name, board.id)));
  }
  status.boards.forEach((board) => {
    let button = boards.querySelector('[data-id="' + board.id + '"]');
    if (!button) {
      button = document.createElement("button");
      button.type = "button";
      button.className = "board";
      button.dataset.id = board.id;
      button.addEventListener("click", () => toggleBoard(button));
      const strong = document.createElement("strong");
      const span = document.createElement("span");
      button.append(strong, span);
      boards.append(button);
    }
    button.setAttribute("aria-pressed", board.selected ? "true" : "false");
    button.querySelector("strong").textContent = board.name;
    const progress = board.completed ? "Last pass finished." : board.page ? "Last page " + board.page + "." : "Not captured yet.";
    button.querySelector("span").textContent = board.jobCount + " saved · " + progress;
  });

  const log = $("log");
  log.replaceChildren();
  if (!status.logs || status.logs.length === 0) {
    const item = document.createElement("li");
    item.textContent = "The log is empty. A maintenance page, a layout change, or a finished page will show up here.";
    log.append(item);
  } else {
    status.logs.forEach((line) => {
      const item = document.createElement("li");
      item.className = (line.level || "").toLowerCase();
      const time = document.createElement("time");
      time.textContent = line.at + "  " + line.level;
      const text = document.createElement("div");
      text.textContent = line.message;
      item.append(time, text);
      log.append(item);
    });
  }
}

async function toggleBoard(button) {
  const pressed = button.getAttribute("aria-pressed") !== "true";
  button.setAttribute("aria-pressed", pressed ? "true" : "false");
  const ids = [...document.querySelectorAll(".board[aria-pressed='true']")].map((node) => node.dataset.id);
  try {
    renderStatus(await api("/api/boards", { method: "POST", body: JSON.stringify({ boards: ids }) }));
  } catch (error) {
    setPhase(error.message, "error");
  }
}

function clientKind() {
  const ua = navigator.userAgent || "";
  const ipad = navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1;
  const androidTablet = /Android/i.test(ua) && !/Mobile/i.test(ua);
  const tabletUa = /iPad|Tablet|PlayBook|Silk/i.test(ua) || androidTablet;
  const coarse = window.matchMedia("(pointer: coarse)").matches;
  if (ipad || tabletUa || (coarse && navigator.maxTouchPoints > 1 && Math.min(screen.width, screen.height) >= 600)) {
    return "tablet";
  }
  if (/Chrome\//.test(ua) && !/Edg\/|OPR\//.test(ua)) return "pc-chrome";
  return "pc";
}

function renderClient(status) {
  const extension = status.extension || {};
  const client = extension.client || {};
  const kind = clientKind();
  const searches = $("extension-status");
  searches.dataset.state = "server";
  const version = status.webVersion ? " " + status.webVersion : "";
  searches.textContent = client.state === "connected"
    ? "Server extension" + version + " · client Chrome connected"
    : "Server extension" + version;

  const line = $("client-status");
  const note = $("client-note");
  const help = $("extension-help");
  if (kind === "tablet") {
    line.dataset.state = "server";
    line.textContent = "Tablet";
    note.textContent = "This tablet cannot install the extension. The server extension on the host computer runs the searches, and this page shows the same grid.";
    if (help) help.hidden = true;
  } else if (kind === "pc-chrome" && client.state === "connected") {
    line.dataset.state = "connected";
    line.textContent = "Chrome connected";
    note.textContent = "Chrome on a PC is connected. The server extension still runs the searches, so a tablet on the same network sees the same listings.";
    if (help) help.hidden = false;
  } else if (kind === "pc-chrome") {
    line.dataset.state = client.state || "not_seen";
    line.textContent = "No extension";
    note.textContent = "Chrome on this PC can load the extension. Until it does, the server extension runs the searches.";
    if (help) help.hidden = false;
  } else {
    line.dataset.state = "server";
    line.textContent = "This browser";
    note.textContent = "This browser can run and read the listings. The server extension does the searches. Install the extension only in Chrome on a PC.";
    if (help) help.hidden = false;
  }
  const runner = $("client-runner");
  if (runner) runner.textContent = "Server extension runs the searches.";

  const box = $("client-addresses");
  box.replaceChildren();
  const here = document.createElement("span");
  here.textContent = "This page " + location.origin + "/";
  box.append(here);
  const urls = status.clients || [];
  if (urls.length === 0) {
    const local = document.createElement("span");
    local.textContent = "On the host computer " + (status.localUrl || "http://127.0.0.1:" + status.port + "/");
    box.append(local);
  } else {
    urls.forEach((url) => {
      const link = document.createElement("a");
      link.href = url;
      link.textContent = "PC or tablet " + url;
      box.append(link);
    });
  }
}

function renderChanges(status) {
  const summary = status.changeSummary || {};
  const created = summary.created || 0;
  const updated = summary.updated || 0;
  const removed = summary.removed || 0;
  const label = $("change-summary");
  if (!summary.detectedAt) {
    label.textContent = "No comparison yet.";
  } else {
    const slot = summary.slot ? summary.slot + ": " : "";
    label.textContent = slot + created + " new, " + updated + " updated, " + removed + " removed";
  }
  const list = $("changes");
  list.replaceChildren();
  const changes = status.changes || [];
  if (changes.length === 0) {
    const item = document.createElement("li");
    item.textContent = "When a run finishes, new listings, changed fields, and listings that left the board show up here.";
    list.append(item);
    return;
  }
  changes.forEach((change) => {
    const item = document.createElement("li");
    const kind = (change.type || "").toLowerCase();
    item.className = kind === "new" ? "change-new" : kind === "updated" ? "change-updated" : kind === "removed" ? "change-removed" : "";
    const time = document.createElement("time");
    const kindLabel = kind === "checked" ? "NO CHANGES" : (change.type || "");
    time.textContent = (change.slot || "") + "  " + kindLabel;
    const text = document.createElement("div");
    text.textContent = (change.boardName ? change.boardName + " · " : "") + (change.title || "Listing");
    const detail = document.createElement("div");
    detail.textContent = change.detail || "";
    item.append(time, text, detail);
    const href = safeUrl(change.url);
    if (href) {
      const link = document.createElement("a");
      link.href = href;
      link.target = "_blank";
      link.rel = "noreferrer";
      link.textContent = href;
      item.append(link);
    }
    list.append(item);
  });
}

function renderJobs() {
  const body = $("rows");
  body.replaceChildren();
  $("count").textContent = state.total === 0 ? "No matching listings" : state.total + " listings";
  if (state.jobs.length === 0) {
    const row = document.createElement("tr");
    const cell = document.createElement("td");
    cell.colSpan = 9;
    cell.className = "empty";
    cell.textContent = state.total === 0
      ? "The grid is empty. Run a board to copy titles, URLs, and the rest of each row into the database."
      : "Nothing on this page of the grid.";
    row.append(cell);
    body.append(row);
  }
  state.jobs.forEach((job) => {
    const row = document.createElement("tr");
    row.addEventListener("click", () => openDetail(job));
    const title = document.createElement("td");
    title.textContent = job.title || "";
    const urlCell = document.createElement("td");
    const href = safeUrl(job.url);
    if (href) {
      const link = document.createElement("a");
      link.href = href;
      link.target = "_blank";
      link.rel = "noreferrer";
      link.textContent = href;
      link.addEventListener("click", (event) => event.stopPropagation());
      urlCell.append(link);
    }
    const cells = [job.employmentType, job.location, job.closingDate, job.agency, job.hiringRange, job.boardName, job.pageNumber];
    row.append(title, urlCell);
    cells.forEach((value) => {
      const cell = document.createElement("td");
      cell.textContent = value == null ? "" : String(value);
      row.append(cell);
    });
    body.append(row);
  });
  const page = Math.floor(state.offset / state.limit) + 1;
  const pages = Math.max(1, Math.ceil(state.total / state.limit));
  $("page-label").textContent = "Page " + page + " of " + pages;
  $("prev").disabled = state.offset <= 0;
  $("next").disabled = state.offset + state.limit >= state.total;
}

function openDetail(job) {
  $("detail-title").textContent = job.title || "Listing";
  const body = $("detail-body");
  body.replaceChildren();
  const fields = [
    ["Board", job.boardName],
    ["URL", job.url],
    ["Category", job.category],
    ["Employment", job.employmentType],
    ["Location", job.location],
    ["Closing", job.closingDate],
    ["Agency", job.agency],
    ["Hiring range", job.hiringRange],
    ["Salary", job.salary],
    ["Job number", job.jobNumber],
    ["Opened", job.dateOpened],
    ["Department", job.department],
    ["Grade", job.grade],
    ["Openings", job.openings],
    ["Page", job.pageNumber],
    ["Summary", job.summary]
  ];
  fields.forEach(([label, value]) => {
    if (value == null || value === "") return;
    const dt = document.createElement("dt");
    dt.textContent = label;
    const dd = document.createElement("dd");
    if (label === "URL") {
      const href = safeUrl(value);
      if (href) {
        const link = document.createElement("a");
        link.href = href;
        link.target = "_blank";
        link.rel = "noreferrer";
        link.textContent = href;
        dd.append(link);
      } else {
        dd.textContent = String(value);
      }
    } else {
      dd.textContent = String(value);
    }
    body.append(dt, dd);
  });
  $("detail").showModal();
}

async function loadJobs() {
  const params = new URLSearchParams({
    limit: String(state.limit),
    offset: String(state.offset),
    q: $("query").value.trim(),
    board: $("board-filter").value
  });
  const page = await api("/api/jobs?" + params.toString());
  state.jobs = page.jobs;
  state.total = page.total;
  renderJobs();
}

async function refresh() {
  try {
    const status = await api("/api/status");
    renderStatus(status);
    await loadJobs();
  } catch (error) {
    setPhase("The observer on this port is not answering. " + error.message, "error");
    $("count").textContent = "Could not load listings";
  }
}

document.querySelectorAll(".mode").forEach((button) => {
  button.addEventListener("click", async () => {
    try {
      const status = await api("/api/mode", {
        method: "POST",
        body: JSON.stringify({ mode: button.dataset.mode, intervalMinutes: Number($("interval").value) })
      });
      renderStatus(status);
    } catch (error) {
      setPhase(error.message, "error");
    }
  });
});

$("interval").addEventListener("change", async () => {
  try {
    const status = await api("/api/mode", {
      method: "POST",
      body: JSON.stringify({ mode: document.querySelector(".mode[aria-pressed='true']")?.dataset.mode || "MANUAL", intervalMinutes: Number($("interval").value) })
    });
    renderStatus(status);
  } catch (error) {
    setPhase(error.message, "error");
  }
});

$("run").addEventListener("click", async () => {
  const raw = $("limit").value.trim();
  const maxPages = raw === "" ? 0 : Number(raw);
  if (raw !== "" && (!Number.isInteger(maxPages) || maxPages < 0)) {
    setPhase("Page limit should be a whole number, or left empty.", "error");
    return;
  }
  const boards = [...document.querySelectorAll(".board[aria-pressed='true']")].map((node) => node.dataset.id);
  try {
    await api("/api/run", {
      method: "POST",
      body: JSON.stringify({ boards, maxPages, resume: $("resume").checked })
    });
    setPhase("Opening Chromium…", "");
    refresh();
  } catch (error) {
    setPhase(error.message, "error");
  }
});

$("stop").addEventListener("click", async () => {
  try {
    await api("/api/stop", { method: "POST", body: "{}" });
    setPhase("Stopping after the current page.", "warn");
  } catch (error) {
    setPhase(error.message, "error");
  }
});

$("delete").addEventListener("click", async () => {
  if (!window.confirm("Delete every saved listing? The log stays.")) return;
  try {
    const result = await api("/api/database/delete", { method: "POST", body: JSON.stringify({ confirm: "DELETE" }) });
    setPhase("Deleted " + result.deleted + " listings.", "warn");
    state.offset = 0;
    refresh();
  } catch (error) {
    setPhase(error.message, "error");
  }
});

async function upload(path, file) {
  const body = new FormData();
  body.append("file", file);
  const headers = new Headers();
  headers.set("X-Obs-Request", "1");
  const response = await fetch(path, { method: "POST", body, headers });
  const payload = await response.json();
  if (!response.ok) throw new Error(payload.error || "Upload failed.");
  return payload;
}

$("upload-db").addEventListener("change", async (event) => {
  const file = event.target.files[0];
  event.target.value = "";
  if (!file) return;
  try {
    const result = await upload("/api/database/upload", file);
    setPhase("Loaded " + result.imported + " listings from the database file.", "");
    state.offset = 0;
    refresh();
  } catch (error) {
    setPhase(error.message, "error");
  }
});

$("import-file").addEventListener("change", async (event) => {
  const file = event.target.files[0];
  event.target.value = "";
  if (!file) return;
  try {
    const result = await upload("/api/database/import", file);
    setPhase("Imported " + result.imported + " listings.", "");
    state.offset = 0;
    refresh();
  } catch (error) {
    setPhase(error.message, "error");
  }
});

$("query").addEventListener("input", () => {
  state.offset = 0;
  loadJobs().catch((error) => setPhase(error.message, "error"));
});
$("board-filter").addEventListener("change", () => {
  state.offset = 0;
  loadJobs().catch((error) => setPhase(error.message, "error"));
});
$("prev").addEventListener("click", () => {
  state.offset = Math.max(0, state.offset - state.limit);
  loadJobs();
});
$("next").addEventListener("click", () => {
  state.offset += state.limit;
  loadJobs();
});

refresh();
setInterval(refresh, 3000);
