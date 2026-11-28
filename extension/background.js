const WEB_VERSION = "1.0.0";
const SERVER = "http://127.0.0.1:8743";

async function beat(extra) {
  const stored = await chrome.storage.local.get(["pageUrl", "pageTitle"]);
  const payload = {
    version: WEB_VERSION,
    browser: "Chrome",
    pageUrl: stored.pageUrl || "",
    pageTitle: stored.pageTitle || "",
    ...(extra || {})
  };
  try {
    const response = await fetch(SERVER + "/api/extension/heartbeat", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-Obs-Request": "1"
      },
      body: JSON.stringify(payload)
    });
    const status = await fetch(SERVER + "/api/status").then((res) => res.json());
    await chrome.storage.local.set({
      server: "connected",
      webVersion: status.webVersion || WEB_VERSION,
      extensionState: status.extension ? status.extension.label : "Connected"
    });
    return { ok: response.ok, webVersion: status.webVersion || WEB_VERSION };
  } catch (error) {
    await chrome.storage.local.set({ server: "offline", webVersion: WEB_VERSION });
    return { ok: false, webVersion: WEB_VERSION };
  }
}

chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  if (message && message.type === "page") {
    chrome.storage.local.set({
      pageUrl: message.pageUrl || "",
      pageTitle: message.pageTitle || ""
    }).then(() => beat());
    sendResponse({ ok: true });
  }
  return true;
});

chrome.runtime.onInstalled.addListener(() => beat());
chrome.runtime.onStartup.addListener(() => beat());
chrome.alarms.create("heartbeat", { periodInMinutes: 1 });
chrome.alarms.onAlarm.addListener((alarm) => {
  if (alarm.name === "heartbeat") beat();
});
beat();
