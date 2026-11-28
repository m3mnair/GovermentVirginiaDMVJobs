const marker = document.querySelector('meta[name="obs-app"]');
const message = {
  type: "page",
  pageUrl: location.href,
  pageTitle: document.title
};
if (marker && marker.content === "GovermentVirginiaDMVJobs") {
  message.server = location.origin;
}
chrome.runtime.sendMessage(message);
