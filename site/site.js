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

  // Star buttons on the landing page show the repo's star count. Without it, or if GitHub's API refuses (60 calls an
  // hour per visitor), the button still works and shows no count.
  document.querySelectorAll("[data-stars]").forEach(function (btn) {
    var out = btn.querySelector(".star-count");
    if (!out || !window.fetch) return;
    fetch("https://api.github.com/repos/" + btn.getAttribute("data-stars"))
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (d) {
        if (!d || typeof d.stargazers_count !== "number") return;
        var n = d.stargazers_count;
        out.textContent = n >= 1000 ? (n / 1000).toFixed(1).replace(/\.0$/, "") + "k" : String(n);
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
