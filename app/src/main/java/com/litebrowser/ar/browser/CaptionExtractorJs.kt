package com.litebrowser.ar.browser

/**
 * Lightweight, throttled/debounced JavaScript caption extractor for HTML5 video sites.
 * - Uses textContent (never innerText) to avoid layout reflows and keep video playback silky smooth.
 * - Prefers English textTracks on <video> elements.
 * - Tracks SPA route changes (YouTube / Vimeo / etc.) cleanly without duplicate observers.
 */
object CaptionExtractorJs {

    val SCRIPT: String = """
        (function() {
            if (window.__liteArHooked) return;
            window.__liteArHooked = true;

            var lastSent = '';
            var lastSentAt = 0;
            var scanScheduled = false;
            var lastUrl = location.href;

            function send(raw) {
                if (!raw || !window.LiteArBridge) return;
                var text = raw.replace(/\s+/g, ' ').trim();
                if (text.length < 2 || text.length > 320) return;
                var now = Date.now();
                if (text === lastSent && (now - lastSentAt) < 3500) return;
                lastSent = text;
                lastSentAt = now;
                try {
                    window.LiteArBridge.onCaption(text);
                } catch (e) {}
            }

            function hookVideo(video) {
                if (!video || video.__liteArTracked) return;
                video.__liteArTracked = true;
                try {
                    var tracks = video.textTracks;
                    if (!tracks) return;
                    var preferred = null;
                    for (var i = 0; i < tracks.length; i++) {
                        var t = tracks[i];
                        if (t.kind !== 'subtitles' && t.kind !== 'captions') continue;
                        var lang = (t.language || '').toLowerCase();
                        if (lang === 'en' || lang.indexOf('en-') === 0 || lang.indexOf('english') !== -1) {
                            preferred = t;
                            break;
                        }
                        if (!preferred && lang === '') {
                            preferred = t;
                        }
                    }
                    if (!preferred) return;
                    if (preferred.mode === 'disabled') {
                        preferred.mode = 'hidden';
                    }
                    preferred.addEventListener('cuechange', function() {
                        var cues = preferred.activeCues;
                        if (!cues || cues.length === 0) return;
                        var out = [];
                        for (var j = 0; j < cues.length; j++) {
                            var c = (cues[j].text || '').replace(/<[^>]+>/g, ' ').trim();
                            if (c) out.push(c);
                        }
                        if (out.length) send(out.join(' '));
                    });
                } catch (e) {}
            }

            var SELECTORS = [
                '.ytp-caption-segment',
                '.ytm-caption-window',
                '.caption-visual-line',
                '.vjs-text-track-display',
                '.vp-captions',
                '.jw-text-track-cue',
                '.plyr__captions',
                '.shaka-text-container',
                '[data-purpose="captions-cue-text"]'
            ];

            function scan() {
                scanScheduled = false;

                if (location.href !== lastUrl) {
                    lastUrl = location.href;
                    lastSent = '';
                }

                var videos = document.getElementsByTagName('video');
                for (var v = 0; v < videos.length; v++) {
                    hookVideo(videos[v]);
                }

                for (var s = 0; s < SELECTORS.length; s++) {
                    var els = document.querySelectorAll(SELECTORS[s]);
                    if (!els || els.length === 0) continue;
                    var parts = [];
                    for (var k = 0; k < els.length; k++) {
                        var txt = (els[k].textContent || '').trim();
                        if (txt) parts.push(txt);
                    }
                    if (parts.length > 0) {
                        send(parts.join(' '));
                        return;
                    }
                }
            }

            function scheduleScan() {
                if (scanScheduled) return;
                scanScheduled = true;
                setTimeout(scan, 180);
            }

            if (document.body) {
                var mo = new MutationObserver(scheduleScan);
                mo.observe(document.body, { childList: true, subtree: true, characterData: true });
            }
            setInterval(scheduleScan, 900);
            scheduleScan();
        })();
    """.trimIndent()
}
