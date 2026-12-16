// OpenZiti MC website: the mobile menu button, star counts, and copy buttons on code blocks. Everything works without it.
(function () {
  "use strict";

  var toggle = document.querySelector(".nav-toggle");
  var nav = document.getElementById("site-nav");
  if (toggle && nav) {
    var setOpen = function (open) {
      toggle.setAttribute("aria-expanded", String(open));
      nav.classList.toggle("open", open);
    };
    toggle.addEventListener("click", function () {
      setOpen(toggle.getAttribute("aria-expanded") !== "true");
    });
    document.addEventListener("keydown", function (e) {
      if (e.key === "Escape" && toggle.getAttribute("aria-expanded") === "true") {
        setOpen(false);
        toggle.focus();
      }
    });
    nav.addEventListener("click", function (e) {
      if (e.target.closest("a")) setOpen(false);
    });
  }

  // Prefetch a page of this site when the pointer rests on its link or a finger touches it, so the click that follows
  // loads from cache. Skipped on data-saver connections.
  var conn = navigator.connection;
  if (!(conn && (conn.saveData || /2g/.test(conn.effectiveType || "")))) {
    var fetched = {};
    var timer;
    var prefetch = function (a) {
      if (!a || a.origin !== location.origin || a.hasAttribute("download")) return;
      var url = a.href.split("#")[0];
      if (url === location.href.split("#")[0] || fetched[url]) return;
      fetched[url] = true;
      var link = document.createElement("link");
      link.rel = "prefetch";
      link.href = url;
      document.head.appendChild(link);
    };
    document.addEventListener("mouseover", function (e) {
      var a = e.target.closest && e.target.closest("a[href]");
      if (!a) return;
      clearTimeout(timer);
      timer = setTimeout(function () { prefetch(a); }, 65);
    });
    document.addEventListener("mouseout", function () { clearTimeout(timer); });
    document.addEventListener("touchstart", function (e) {
      prefetch(e.target.closest && e.target.closest("a[href]"));
    }, { passive: true });
  }

  // The star strip and the landing page's star cards carry a built-in count. Refresh each from GitHub's API on load,
  // and keep the built number (or none) if the call fails (60 calls an hour per visitor). The repo comes from the
  // element's data-repo attribute.
  // Each distinct repo is fetched once, and every element that names it is updated.
  var starLinks = {};
  document.querySelectorAll("[data-repo]").forEach(function (link) {
    var repo = link.getAttribute("data-repo");
    (starLinks[repo] = starLinks[repo] || []).push(link);
  });
  // Counts are cached in localStorage for an hour under one key: {t: saved-at ms, c: {repo: count}}. A fresh cache
  // means no API call. Any storage problem (blocked, full, bad JSON, wrong shape) just means no cache.
  var CACHE_KEY = "star-counts";
  var CACHE_MS = 60 * 60 * 1000;
  var cache = { t: Date.now(), c: {} };
  var fresh = false;
  try {
    var saved = JSON.parse(localStorage.getItem(CACHE_KEY));
    if (saved && typeof saved.t === "number" && saved.c && typeof saved.c === "object"
        && Date.now() - saved.t >= 0 && Date.now() - saved.t < CACHE_MS) {
      cache = saved;
      fresh = true;
    }
  } catch (e) {}
  var show = function (repo, n) {
    starLinks[repo].forEach(function (link) {
      var out = link.querySelector(".count, .star-count");
      if (!out) {
        out = document.createElement("span");
        out.className = "count";
        link.appendChild(out);
      }
      out.textContent = n.toLocaleString("en-US");
    });
  };
  Object.keys(starLinks).forEach(function (repo) {
    var hit = fresh && cache.c[repo];
    if (typeof hit === "number" && isFinite(hit)) return show(repo, hit);
    if (!window.fetch) return;
    fetch("https://api.github.com/repos/" + repo)
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (d) {
        if (!d || typeof d.stargazers_count !== "number") return;
        show(repo, d.stargazers_count);
        cache.c[repo] = d.stargazers_count;
        try { localStorage.setItem(CACHE_KEY, JSON.stringify(cache)); } catch (e) {}
      })
      .catch(function () {});
  });

  if (!navigator.clipboard) return;
  document.querySelectorAll(".code").forEach(function (block) {
    var code = block.querySelector("pre code");
    if (!code) return;
    var btn = document.createElement("button");
    btn.type = "button";
    btn.className = "copy";
    btn.textContent = "Copy";
    btn.setAttribute("aria-label", "Copy code to clipboard");
    btn.addEventListener("click", function () {
      navigator.clipboard.writeText(code.textContent).then(function () {
        btn.textContent = "Copied";
        setTimeout(function () { btn.textContent = "Copy"; }, 1600);
      }, function () {
        btn.textContent = "Press Ctrl+C";
      });
    });
    block.appendChild(btn);
  });
})();
