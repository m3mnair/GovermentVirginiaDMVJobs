const version = document.getElementById("version");
const extension = document.getElementById("extension");
const server = document.getElementById("server");
const page = document.getElementById("page");

chrome.storage.local.get(["pageUrl", "pageTitle", "webVersion"]).then((stored) => {
  version.textContent = stored.webVersion || "1.0.0";
  extension.textContent = "1.0.0";
  page.textContent = stored.pageTitle || "No observer page open";
});

chrome.runtime.sendMessage({ type: "popup" }).then((result) => {
  version.textContent = (result && result.webVersion) || "1.0.0";
  if (result && result.ok) {
    server.textContent = "Connected. Server extension runs the searches.";
    server.className = "ok";
  } else {
    server.textContent = "Offline. Open the observer, then this popup again.";
    server.className = "bad";
  }
});
