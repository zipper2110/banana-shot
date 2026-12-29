// The automatic point detection (features page, B-81).
// A copy of the review screen. The app finds the points, then the user checks them:
// accepts a point with one key, moves the end of a point, and adds a point that the detection missed.
// The copy shows the idea of the review. It does not have to look exactly like the app (B-10 decision 11).
(function (D) {
  "use strict";

  var tr = D.tr;

  // The timeline shows 10 minutes of the match: 0:36:00 to 0:46:00. 824 px for 600 s.
  var T0 = 2160, T1 = 2760, TRACK_W = 824;
  // The points that the detection finds: [start, end]. Point 4 ends too early (the real end is 2338).
  // The point from 2405 to 2430 is missing: the list shows a long gap there.
  var FOUND = [[2172, 2190], [2215, 2241], [2268, 2280], [2310, 2331], [2371, 2389], [2444, 2461], [2490, 2516], [2545, 2570], [2600, 2622]];
  var FIXED_END = 2338;
  var MISSING = [2405, 2430];
  var GAP_AFTER = 4; // The index of the point before the long gap.

  function x(t) { return (t - T0) / (T1 - T0) * TRACK_W; }
  function pad(n) { return String(n).padStart(2, "0"); }
  function short(t) { return [Math.floor(t / 3600), Math.floor((t % 3600) / 60), t % 60].map(pad).join(":"); }
  function rulerText(t) { return Math.floor(t / 60) + ":" + pad(t % 60); }

  function detecting(percent) { return tr("Detecting points") + " · " + percent + " %"; }

  D.register("detect", function (demo) {
    var ruler = "";
    for (var r = T0 + 60; r < T1; r += 120) ruler += '<span style="left:' + x(r) + 'px">' + rulerText(r) + "</span>";
    function key(k) { return "<kbd>" + k + "</kbd>"; }

    var ui = D.stage(demo,
      D.nav(1) +
      '<div class="ui-video"><img src="/assets/frames/hero.webp" loading="lazy" alt="">' +
        '<div class="rv-run"><i></i><span class="ui-num">' + detecting(0) + "</span></div>" +
      "</div>" +
      '<div class="rv-bar">' +
        '<span class="rv-btn">' + tr("Start here") + key("I") + "</span>" +
        '<span class="rv-btn">' + tr("End here") + key("O") + "</span>" +
        '<span class="rv-btn">' + tr("Delete") + "</span>" +
        '<span class="rv-btn">' + tr("Add point after") + key("N") + "</span>" +
        '<span class="rv-btn rv-accept">' + tr("Accept, next") + key("R") + "</span>" +
      "</div>" +
      D.playBar() +
      '<div class="ui-side rv-side">' +
        '<div class="pt-head"><b class="ui-num rv-title">' + tr("Review") + '</b><span class="rv-left ui-num"></span><div class="rv-progress"><i></i></div></div>' +
        D.rowsHead() +
        '<div class="ui-rows rv-rows"></div>' +
      "</div>" +
      '<div class="ui-tl">' +
        '<div class="ui-ruler">' + ruler + "</div>" +
        D.gutter(tr("POINTS"), tr("VIDEO")) +
        '<div class="ui-marks"></div><div class="ui-vtrack"></div>' +
        '<div class="ui-ph"></div>' +
      "</div>",
      {
        // The timeline and the bar under the video, closer.
        bottom: { x: 48, y: 300, w: 660, h: 240 },
        // The list and the buttons of the review.
        side: { x: 300, y: 0, w: 660, h: 420 }
      });

    var run = ui.q(".rv-run"), runText = ui.q(".rv-run span");
    var title = ui.q(".rv-title"), left = ui.q(".rv-left"), progress = ui.q(".rv-progress i");
    var rows = ui.q(".rv-rows"), marks = ui.q(".ui-marks"), playhead = ui.q(".ui-ph");
    var acceptButton = ui.q(".rv-accept"), now = ui.q(".ui-now");
    // The points of the review: {start, end, mark, row, done}. The gap row is separate.
    var points = [], gapRow = null, total = 0;

    function setTime(t) {
      now.textContent = short(Math.floor(t)) + ".0";
      playhead.style.left = (76 + x(t)) + "px";
    }

    function rowHtml(number, p) {
      return '<span class="n">' + number + "</span><span>" + short(p.start) + '</span><span class="len">' + D.seconds(p.end - p.start) + '</span><span class="rv-state"></span>';
    }

    function renumber() {
      points.forEach(function (p, i) { p.row.querySelector(".n").textContent = i + 1; });
    }

    function addPoint(start, end, index, fresh) {
      var p = { start: start, end: end, done: false };
      p.mark = document.createElement("div");
      p.mark.className = "ui-mk rv-mk" + (fresh ? " pop" : "");
      p.mark.style.left = x(start) + "px";
      p.mark.style.width = (x(end) - x(start)) + "px";
      marks.appendChild(p.mark);
      p.row = document.createElement("div");
      p.row.className = "ui-row ui-num rv-row" + (fresh ? " new" : "");
      p.row.innerHTML = rowHtml(0, p);
      if (index < points.length) rows.insertBefore(p.row, points[index].row); else rows.appendChild(p.row);
      points.splice(index, 0, p);
      return p;
    }

    function updateHead() {
      var open = points.filter(function (p) { return !p.done; }).length + (gapRow ? 1 : 0);
      total = points.length;
      if (open === 0) {
        title.textContent = tr("All {total} points are reviewed", { total: total });
        left.textContent = "";
      } else {
        left.textContent = tr("To review: {open} of {total}", { open: open, total: total + (gapRow ? 1 : 0) });
      }
      progress.style.width = (100 * (1 - open / (total + (gapRow ? 1 : 0)))) + "%";
    }

    function select(item) {
      rows.querySelectorAll(".sel").forEach(function (row) { row.classList.remove("sel"); });
      marks.querySelectorAll(".on").forEach(function (m) { m.classList.remove("on"); });
      if (!item) return;
      item.row.classList.add("sel");
      if (item.mark) {
        item.mark.classList.add("on");
        title.textContent = tr("Point {number} of {total}", { number: points.indexOf(item) + 1, total: points.length });
        setTime(item.start);
      } else {
        title.textContent = tr("Long gap");
      }
    }

    async function accept(p, next) {
      await ui.press(acceptButton);
      p.done = true;
      p.row.classList.add("done");
      p.mark.classList.add("done");
      updateHead();
      select(next);
      await ui.sleep(420);
    }

    function reset() {
      marks.innerHTML = "";
      rows.innerHTML = "";
      points = [];
      gapRow = null;
      demo.classList.remove("rv-found");
      run.classList.remove("gone");
      runText.textContent = detecting(0);
      title.textContent = tr("Review");
      left.textContent = "";
      progress.style.width = "0%";
      setTime(T0 + 6);
    }

    // The detection: the points come one by one, the progress goes to 100 %.
    async function detect() {
      ui.label("bolt", tr("The app finds the points"));
      for (var i = 0; i < FOUND.length; i++) {
        addPoint(FOUND[i][0], FOUND[i][1], points.length, true);
        renumber();
        runText.textContent = detecting(Math.round(100 * (i + 1) / FOUND.length));
        setTime(FOUND[i][1]);
        if (i === GAP_AFTER) {
          gapRow = document.createElement("div");
          gapRow.className = "ui-row rv-gap new";
          gapRow.innerHTML = '<span class="rv-gap-text">' + tr("Long gap") + " · " + D.seconds(55) + '</span><span class="rv-gap-add">' + tr("Add a point here") + "</span>";
          rows.appendChild(gapRow);
        }
        await ui.sleep(230);
      }
      await ui.sleep(300);
      run.classList.add("gone");
      demo.classList.add("rv-found");
      updateHead();
      await ui.sleep(500);
    }

    async function play() {
      await detect();
      // The review: accept the first points with one key.
      ui.camera("side");
      ui.label("check", tr("One key accepts a point"));
      select(points[0]);
      await ui.sleep(700);
      for (var i = 0; i < 3; i++) await accept(points[i], points[i + 1]);
      // Point 4 ends too early: move its end.
      ui.camera("bottom");
      ui.label("flag", tr("Wrong end? Drag it into place"));
      await ui.sleep(500);
      var p = points[3];
      p.mark.classList.add("drag");
      var from = p.end;
      await ui.tween(800, function (k) {
        p.end = Math.round(from + (FIXED_END - from) * k);
        p.mark.style.width = (x(p.end) - x(p.start)) + "px";
        setTime(p.end);
      });
      p.mark.classList.remove("drag");
      p.row.querySelector(".len").textContent = D.seconds(p.end - p.start);
      await ui.sleep(300);
      await accept(p, points[4]);
      await accept(points[4], { row: gapRow });
      // The long gap: the detection missed a point here.
      ui.camera("side");
      ui.label("plus", tr("Add a point that it missed"));
      setTime(MISSING[0] - 8);
      await ui.sleep(900);
      var add = gapRow.querySelector(".rv-gap-add");
      await ui.press(add);
      var added = addPoint(MISSING[0], MISSING[1], GAP_AFTER + 1, true);
      rows.insertBefore(added.row, gapRow);
      gapRow.remove();
      gapRow = null;
      renumber();
      added.done = true;
      added.row.classList.add("done");
      added.mark.classList.add("done");
      updateHead();
      select(points[GAP_AFTER + 2]);
      await ui.sleep(900);
      // The other points.
      ui.hideLabel();
      for (var j = GAP_AFTER + 2; j < points.length; j++) await accept(points[j], points[j + 1]);
      ui.camera("wide");
      ui.label("check", tr("Every point is checked"));
      await ui.sleep(2600);
    }

    // "Reduce motion": the end state, all points reviewed.
    function end() {
      FOUND.forEach(function (f) { addPoint(f[0], f[1], points.length, false); });
      points[3].end = FIXED_END;
      points[3].mark.style.width = (x(FIXED_END) - x(points[3].start)) + "px";
      points[3].row.innerHTML = rowHtml(0, points[3]);
      addPoint(MISSING[0], MISSING[1], GAP_AFTER + 1, false);
      renumber();
      points.forEach(function (q) { q.done = true; q.row.classList.add("done"); q.mark.classList.add("done"); });
      run.classList.add("gone");
      demo.classList.add("rv-found");
      updateHead();
      setTime(FOUND[FOUND.length - 1][1]);
    }

    ui.run(reset, play, end);
  });
})(window.Demos);
