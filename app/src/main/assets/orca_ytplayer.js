// orca_ytplayer v1
// Both quality control and background playback rely on YouTube's internal page code,
// which changes from time to time. Keep everything best-effort and never throw.
(function () {
  "use strict";
  try {
    if (window.top !== window || window.__orcaYtPlayer) return;
    window.__orcaYtPlayer = "orca_ytplayer v1";

    var host = String(location.hostname || "").toLowerCase();
    var isYt = host === "youtube.com" || host === "music.youtube.com" ||
      host.endsWith(".youtube.com");
    if (!isYt) return;

    var bridge = window.OrcaYt;
    if (!bridge || typeof bridge.getConfig !== "function") return;
    var cfg = String(bridge.getConfig(host) || "");

    var qMatch = /(?:^|,)q=(\d+)/.exec(cfg);
    var qualityNum = qMatch ? parseInt(qMatch[1], 10) : 0;
    var bgEnabled = /(?:^|,)bg=1(?:,|$)/.test(cfg);
    if (!qualityNum && !bgEnabled) return;

    // Part 1: Best-effort playback quality preference.
    if (qualityNum) {
      var ORDER = [
        "highres", "hd2880", "hd2160", "hd1440", "hd1080",
        "hd720", "large", "medium", "small", "tiny"
      ];
      var wantLevel = qualityNum === 1080 ? "hd1080" :
        (qualityNum === 720 ? "hd720" : (qualityNum === 480 ? "large" : ""));

      var lastVideoId = "";
      var lastHref = "";
      var retryTimer = null;
      var attemptsLeft = 0;

      function findPlayer() {
        return document.getElementById("movie_player") ||
          document.querySelector(".html5-video-player");
      }

      function readVideoId(p) {
        try {
          if (p && typeof p.getVideoData === "function") {
            var d = p.getVideoData();
            if (d && d.video_id) return String(d.video_id);
          }
        } catch (_) {}
        return "";
      }

      function applyQuality() {
        try {
          if (!wantLevel) return false;
          var p = findPlayer();
          if (!p || typeof p.setPlaybackQualityRange !== "function" ||
              typeof p.getAvailableQualityLevels !== "function") {
            return false;
          }
          var avail = p.getAvailableQualityLevels();
          if (!avail || !avail.length) return false;

          var idx = ORDER.indexOf(wantLevel);
          if (idx < 0) return false;
          for (var i = idx; i < ORDER.length; i++) {
            var lvl = ORDER[i];
            if (avail.indexOf(lvl) !== -1) {
              p.setPlaybackQualityRange(lvl, lvl);
              return true;
            }
          }
          return false;
        } catch (_) {
          return false;
        }
      }

      function stepRetry() {
        retryTimer = null;
        try {
          var p = findPlayer();
          var vid = readVideoId(p);
          if (applyQuality()) {
            if (vid) lastVideoId = vid;
            lastHref = String(location.href || "");
            attemptsLeft = 0;
            return;
          }
          if (--attemptsLeft > 0) {
            retryTimer = setTimeout(stepRetry, 750);
          }
        } catch (_) {
          attemptsLeft = 0;
        }
      }

      function triggerQuality(pageChanged) {
        try {
          var hrefNow = String(location.href || "");
          var vid = readVideoId(findPlayer());
          if (!pageChanged && hrefNow === lastHref && vid && vid === lastVideoId) {
            return;
          }
          if (pageChanged && hrefNow !== lastHref) {
            lastVideoId = "";
          }
          if (retryTimer) {
            clearTimeout(retryTimer);
            retryTimer = null;
          }
          attemptsLeft = 8;
          stepRetry();
        } catch (_) {}
      }

      document.addEventListener("playing", function () {
        triggerQuality(false);
      }, true);
      window.addEventListener("yt-navigate-finish", function () {
        triggerQuality(true);
      }, true);
      window.addEventListener("popstate", function () {
        triggerQuality(true);
      }, true);
    }

    // Part 2: Keep YouTube playing when Orca is backgrounded or screen turns off.
    if (bgEnabled) {
      function overrideGetter(obj, prop, value) {
        try {
          Object.defineProperty(obj, prop, {
            configurable: true,
            get: function () { return value; }
          });
        } catch (_) {}
      }

      overrideGetter(document, "hidden", false);
      overrideGetter(document, "visibilityState", "visible");
      if ("webkitHidden" in document) overrideGetter(document, "webkitHidden", false);
      if ("webkitVisibilityState" in document) overrideGetter(document, "webkitVisibilityState", "visible");
      try {
        document.hasFocus = function () { return true; };
      } catch (_) {}

      function stopVisibility(ev) {
        try {
          if (ev && typeof ev.stopImmediatePropagation === "function") {
            ev.stopImmediatePropagation();
          }
        } catch (_) {}
      }
      document.addEventListener("visibilitychange", stopVisibility, true);
      window.addEventListener("visibilitychange", stopVisibility, true);
      document.addEventListener("webkitvisibilitychange", stopVisibility, true);
      window.addEventListener("webkitvisibilitychange", stopVisibility, true);
    }
  } catch (_) {}
})();
