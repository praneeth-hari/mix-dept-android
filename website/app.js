// Checks GitHub Releases API for the latest published signed APK without fabricating URLs.
(async function () {
  const statusEl = document.getElementById("release-status");
  if (!statusEl) return;
  try {
    const resp = await fetch("https://api.github.com/repos/praneeth-hari/mix-dept-android/releases/latest");
    if (!resp.ok) return;
    const rel = await resp.json();
    const asset = (rel.assets || []).find((a) => a.name === "mix-dept-arm64-v8a.apk");
    if (rel.tag_name && asset && asset.browser_download_url) {
      statusEl.innerHTML =
        `<strong>Latest Release:</strong> <code>${rel.tag_name}</code> • ` +
        `<a href="${asset.browser_download_url}" style="color:#ff4e45;text-decoration:underline;font-weight:600;">Download ${asset.name}</a>`;
    }
  } catch (_) {
    // Keep honest pre-release fallback text when offline or before first release exists.
  }
})();
