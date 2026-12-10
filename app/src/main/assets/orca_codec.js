// Block unsupported video codecs (e.g., AV1) before page scripts inspect capabilities.
(function () {
    "use strict";
    try {
        if (window.__orcaCodec) return;
        window.__orcaCodec = true;

        var bridge = window.OrcaYt;
        if (!bridge || typeof bridge.getConfig !== "function") return;

        var cfg = String(bridge.getConfig(String(location.hostname || "")) || "");
        var blockAv1 = cfg.indexOf("av1=1") !== -1;
        var h264Only = cfg.indexOf("h264=1") !== -1;
        if (!blockAv1 && !h264Only) return;

        function isBad(type) {
            if (typeof type !== "string") return false;
            var t = type.toLowerCase();
            if ((blockAv1 || h264Only) && t.indexOf("av01") !== -1) return true;
            if (h264Only && (
                t.indexOf("vp09") !== -1 ||
                t.indexOf("vp9") !== -1 ||
                t.indexOf("vp08") !== -1 ||
                t.indexOf("vp8") !== -1
            )) {
                return true;
            }
            return false;
        }

        if (typeof MediaSource === "function" && typeof MediaSource.isTypeSupported === "function") {
            var origIsTypeSupported = MediaSource.isTypeSupported;
            MediaSource.isTypeSupported = function (type) {
                try {
                    if (isBad(type)) return false;
                } catch (_) {}
                return origIsTypeSupported.apply(this, arguments);
            };
        }

        if (typeof HTMLMediaElement === "function" &&
            HTMLMediaElement.prototype &&
            typeof HTMLMediaElement.prototype.canPlayType === "function") {
            var origCanPlayType = HTMLMediaElement.prototype.canPlayType;
            HTMLMediaElement.prototype.canPlayType = function (type) {
                try {
                    if (isBad(type)) return "";
                } catch (_) {}
                return origCanPlayType.apply(this, arguments);
            };
        }

        function wrapDecodingInfo(origFn) {
            return function (config) {
                try {
                    var contentType = config && config.video && config.video.contentType;
                    if (isBad(contentType)) {
                        return Promise.resolve({
                            supported: false,
                            smooth: false,
                            powerEfficient: false
                        });
                    }
                } catch (_) {}
                return origFn.apply(this, arguments);
            };
        }

        if (typeof MediaCapabilities === "function" &&
            MediaCapabilities.prototype &&
            typeof MediaCapabilities.prototype.decodingInfo === "function") {
            MediaCapabilities.prototype.decodingInfo = wrapDecodingInfo(
                MediaCapabilities.prototype.decodingInfo
            );
        }

        if (typeof navigator === "object" &&
            navigator !== null &&
            navigator.mediaCapabilities &&
            Object.prototype.hasOwnProperty.call(navigator.mediaCapabilities, "decodingInfo") &&
            typeof navigator.mediaCapabilities.decodingInfo === "function") {
            navigator.mediaCapabilities.decodingInfo = wrapDecodingInfo(
                navigator.mediaCapabilities.decodingInfo
            );
        }
    } catch (_) {}
})();
