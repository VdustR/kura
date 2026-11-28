(function () {
  const bodyText = document.body?.innerText || "";
  const isChallenge = document.title.includes("Just a moment") ||
    !!document.querySelector('iframe[src*="challenges.cloudflare.com"], .cf-turnstile');
  const article = document.querySelector(".thread-content .jkf-editor-viewer");
  const requiresLogin = !article || !article.querySelector("img")
    ? /年滿18歲|沒有權限|請先登入/.test(bodyText)
    : /沒有權限|請先登入後才能/.test(article.innerText);
  const images = new Set();
  let bodyReady = !!article && document.readyState !== "loading";
  if (article && !isChallenge && !requiresLogin) {
    for (const img of article.querySelectorAll("img:not([sticker])")) {
      const src = img.getAttribute("src")?.trim();
      if (!src) { bodyReady = false; continue; }
      try {
        const url = new URL(src, document.baseURI);
        if (url.protocol === "https:" || url.protocol === "http:") images.add(url.href);
        else bodyReady = false;
      } catch { bodyReady = false; }
    }
  }
  return JSON.stringify({
    url: location.href,
    isChallenge,
    bodyReady,
    requiresLogin,
    text: article?.innerText.slice(0, 2000) || "",
    images: [...images]
  });
})()
