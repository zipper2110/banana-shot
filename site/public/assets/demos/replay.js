// Instant replay (features page, B-81).
// A still copy of the replay editor: the lime frame on the video sets the zoom,
// and the lime part on the bar under the video sets the part of the point that plays again.
// It does not move, so it does not use ui.run().
(function (D) {
  "use strict";

  D.register("replay", function (demo) {
    var ui = D.stage(demo,
      D.nav(1) +
      '<div class="ui-video"><img src="/assets/frames/points.webp" loading="lazy" alt="">' +
        '<div class="rp-zoom"><i></i><i></i><i></i><i></i></div>' +
        '<div class="rp-badge"><b>REPLAY</b><span class="ui-num">0.5×</span></div>' +
      "</div>" +
      '<div class="rp-bar">' +
        '<span class="rp-label">Replay part</span>' +
        '<div class="rp-track"><div class="rp-point"></div><div class="rp-part"><i></i><i></i></div></div>' +
        '<span class="rp-chip ui-num">Speed 0.5×</span><span class="rp-chip">Still frame</span><span class="rp-save">Save</span>' +
      "</div>",
      // The video and the bar under it.
      { editor: { x: 48, y: 0, w: 632, h: 358 } });

    ui.camera("editor");
  });
})(window.Demos);
