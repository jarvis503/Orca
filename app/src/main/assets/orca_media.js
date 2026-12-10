(function () {
  "use strict";
  try {
    if (window.top !== window || window.__orcaMedia) return;
    window.__orcaMedia = true;

    var bridge = window.OrcaMedia;
    if (!bridge || typeof bridge.onPlayState !== "function") return;

    var timer = null;
    var lastPlaying = false;

    function anyPlaying() {
      var list = document.querySelectorAll("video,audio");
      for (var i = 0; i < list.length; i++) {
        var m = list[i];
        if (m && !m.paused && !m.ended && m.readyState > 2 &&
            !m.muted && m.volume > 0 && m.currentTime > 0) {
          return true;
        }
      }
      return false;
    }

    function checkState() {
      timer = null;
      try {
        var playing = anyPlaying();
        if (playing !== lastPlaying) {
          lastPlaying = playing;
          bridge.onPlayState(playing);
        }
      } catch (_) {}
    }

    function scheduleCheck() {
      if (timer) clearTimeout(timer);
      timer = setTimeout(checkState, 300);
    }

    var EVENTS = ["playing", "pause", "ended", "emptied", "volumechange"];
    for (var i = 0; i < EVENTS.length; i++) {
      document.addEventListener(EVENTS[i], scheduleCheck, true);
    }
  } catch (_) {}
})();
