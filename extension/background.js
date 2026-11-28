const WEB_VERSION = "1.0.0";
const FALLBACK = "http://127.0.0.1:8743";

async function serverOrigin() {
  const stored = await chrome.storage.local.get(["serverOrigin"]);
  return stored.serverOrigin || FALLBACK;
}

async function beat(extra) {
  const origin = await serverOrigin();
  const stored = await chrome.storage.local.get(["pageUrl", "pageTitle"]);
  const payload = {
    version: WEB_VERSION,
    browser: "Chrome",
    source: "client",
    pageUrl: stored.pageUrl || "",
    pageTitle: stored.pageTitle || "",
    ...(extra || {})
  };
  try {
    const response = await fetch(origin + "/api/extension/heartbeat", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Obs-Request": "1"
      },
      body: JSON.stringify(payload)
    });
    const status = await fetch(origin + "/api/status").then((res) => res.json());
    await chrome.storage.local.set({
      server: "connected",
      serverOrigin: origin,
      webVersion: status.webVersion || WEB_VERSION,
      extensionState: status.extension && status.extension.client
        ? status.extension.client.label
        : "Connected",
      searchRunner: "Server extension"
    });
    return { ok: response.ok, webVersion: status.webVersion || WEB_VERSION, origin };
  } catch (error) {
    await chrome.storage.local.set({ server: "offline", webVersion: WEB_VERSION });
    return { ok: false, webVersion: WEB_VERSION, origin };
  }
}

chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  if (!message) return false;
  if (message.type === "page") {
    const next = { pageUrl: message.pageUrl || "", pageTitle: message.pageTitle || "" };
    if (message.server) next.serverOrigin = message.server;
    chrome.storage.local.set(next).then(() => beat()).then(() => sendResponse({ ok: true }));
    return true;
  }
  if (message.type === "popup") {
    beat().then(sendResponse);
    return true;
  }
  return false;
});

chrome.runtime.onInstalled.addListener(() => beat());
chrome.runtime.onStartup.addListener(() => beat());
chrome.alarms.create("heartbeat", { periodInMinutes: 1 });
chrome.alarms.onAlarm.addListener((alarm) => {
  if (alarm.name === "heartbeat") beat();
});
beat();
