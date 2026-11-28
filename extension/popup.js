const version = document.getElementById("version");
const extension = document.getElementById("extension");
const server = document.getElementById("server");
const page = document.getElementById("page");

chrome.runtime.sendMessage({ type: "ping" });
chrome.storage.local.get(["pageUrl", "pageTitle", "server", "webVersion"]).then(async (stored) => {
  version.textContent = stored.webVersion || "1.0.0";
  extension.textContent = "1.0.0";
  page.textContent = stored.pageTitle || "No job board open";
  try {
    const response = await fetch("http://127.0.0.1:8743/api/extension/heartbeat", {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-Obs-Request": "1" },
      body: JSON.stringify({
        version: "1.0.0",
        browser: "Chrome",
        pageUrl: stored.pageUrl || "",
        pageTitle: stored.pageTitle || ""
      })
    });
    if (!response.ok) throw new Error("status");
    const status = await fetch("http://127.0.0.1:8743/api/status").then((res) => res.json());
    version.textContent = status.webVersion || "1.0.0";
    server.textContent = "Connected on port " + status.port;
    server.className = "ok";
  } catch (error) {
    server.textContent = "Offline — start the observer on port 8743";
    server.className = "bad";
  }
});
