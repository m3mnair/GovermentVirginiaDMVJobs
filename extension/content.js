chrome.runtime.sendMessage({
  type: "page",
  pageUrl: location.href,
  pageTitle: document.title
});
