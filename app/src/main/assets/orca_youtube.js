// orca_youtube v1
// YouTube changes often. If ads come back, this file is the one to replace.
(function () {
  "use strict";
  var ORCA_YOUTUBE_VERSION = "orca_youtube v1";
  try {
    if (window.__orcaYoutube) return;
    window.__orcaYoutube = ORCA_YOUTUBE_VERSION;

    var host = String(location.hostname || "").toLowerCase();
    var isYt = host === "youtube.com" || host.endsWith(".youtube.com") ||
      host === "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com");
    if (!isYt) return;

    var bridge = window.OrcaYt;
    if (!bridge || typeof bridge.getConfig !== "function") return;
    if (String(bridge.getConfig(host) || "").indexOf("yt=1") === -1) return;

    var AD_KEYS = ["adPlacements", "playerAds", "adSlots", "adBreakHeartbeatParams"];

    function pruneObj(t) {
      if (!t || typeof t !== "object") return;
      for (var i = 0; i < AD_KEYS.length; i++) {
        if (Object.prototype.hasOwnProperty.call(t, AD_KEYS[i])) {
          try { delete t[AD_KEYS[i]]; } catch (_) {}
        }
      }
    }

    function prune(obj) {
      if (!obj || typeof obj !== "object") return obj;
      pruneObj(obj);
      if (obj.playerResponse && typeof obj.playerResponse === "object") {
        pruneObj(obj.playerResponse);
      }
      return obj;
    }

    // Hook JSON.parse so decoded payloads strip ad fields immediately.
    if (typeof JSON === "object" && JSON && typeof JSON.parse === "function") {
      var origParse = JSON.parse;
      JSON.parse = function () {
        var res = origParse.apply(this, arguments);
        if (res && typeof res === "object") prune(res);
        return res;
      };
    }

    // Hook fetch for InnerTube player/watch/next endpoints.
    if (typeof window.fetch === "function" && typeof Response === "function") {
      var origFetch = window.fetch;
      window.fetch = function (input) {
        var url = "";
        try {
          url = typeof input === "string" ? input :
            (input && typeof input.url === "string" ? input.url : (input ? String(input) : ""));
        } catch (_) {}
        var match = url.indexOf("/youtubei/v1/player") !== -1 ||
          url.indexOf("/youtubei/v1/get_watch") !== -1 ||
          url.indexOf("/youtubei/v1/next") !== -1;
        if (!match) return origFetch.apply(this, arguments);

        return origFetch.apply(this, arguments).then(function (resp) {
          try {
            if (!resp || typeof resp.clone !== "function") return resp;
            return resp.clone().json().then(function (data) {
              try {
                prune(data);
                return new Response(JSON.stringify(data), {
                  status: resp.status,
                  statusText: resp.statusText,
                  headers: resp.headers
                });
              } catch (_) { return resp; }
            }, function () { return resp; });
          } catch (_) { return resp; }
        });
      };
    }

    // Prune initial player response when YouTube sets window.ytInitialPlayerResponse.
    if (typeof Object.defineProperty === "function") {
      var initResp = window.ytInitialPlayerResponse;
      if (initResp && typeof initResp === "object") prune(initResp);
      try {
        Object.defineProperty(window, "ytInitialPlayerResponse", {
          configurable: true,
          get: function () { return initResp; },
          set: function (v) { initResp = (v && typeof v === "object") ? prune(v) : v; }
        });
      } catch (_) {}
    }

    // Hide ad containers & overlays (never hide the whole .ytp-ad-module).
    var AD_CSS = [
      "ytm-promoted-sparkles-web-renderer", "ytm-promoted-video-renderer",
      "ytm-companion-ad-renderer", "ytm-companion-slot", "ad-slot-renderer",
      "ytm-ad-slot-renderer", "ytd-ad-slot-renderer", "ytd-in-feed-ad-layout-renderer",
      "ytd-display-ad-renderer", "ytd-promoted-sparkles-web-renderer",
      "#masthead-ad", "#player-ads", ".ytp-ad-overlay-container",
      ".ytp-ad-image-overlay", ".ytp-ad-text-overlay"
    ];

    function injectCss() {
      try {
        if (document.getElementById("orca-yt-cosmetic")) return true;
        var root = document.documentElement;
        if (!root) return false;
        var s = document.createElement("style");
        s.id = "orca-yt-cosmetic";
        var css = "";
        for (var i = 0; i < AD_CSS.length; i++) {
          css += AD_CSS[i] + "{display:none!important}\n";
        }
        s.appendChild(document.createTextNode(css));
        root.appendChild(s);
        return true;
      } catch (_) { return false; }
    }
    if (!injectCss() && document.addEventListener) {
      document.addEventListener("DOMContentLoaded", injectCss, { once: true });
    }

    // Runtime fallback for ads that still play: click skip + mute/fast-forward.
    var SKIP = [
      ".ytp-ad-skip-button", ".ytp-skip-ad-button",
      ".ytp-ad-skip-button-modern", ".ytp-ad-skip-button-container button"
    ];
    var mutedByScript = false, prevMuted = false;

    function tick() {
      try {
        if (document.visibilityState !== "visible") return;
        var ad = document.querySelector(".html5-video-player.ad-showing, #movie_player.ad-showing");
        var v = (ad && ad.querySelector("video")) ||
          document.querySelector("video.html5-main-video, #movie_player video, video");
        if (ad) {
          for (var i = 0; i < SKIP.length; i++) {
            var b = document.querySelector(SKIP[i]);
            if (b && typeof b.click === "function") { b.click(); break; }
          }
          if (v && typeof v.duration === "number" && isFinite(v.duration) && v.duration > 0) {
            if (!mutedByScript) {
              prevMuted = Boolean(v.muted);
              mutedByScript = true;
            }
            v.muted = true;
            v.currentTime = v.duration;
          }
        } else if (mutedByScript) {
          if (v) v.muted = prevMuted;
          mutedByScript = false;
        }
      } catch (_) {}
    }
    if (typeof setInterval === "function") setInterval(tick, 500);
  } catch (_) {}
})();
