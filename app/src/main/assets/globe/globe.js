/*
 * 3D fly-over view for Santa Tracker TV.
 *
 * The Android app calls santa.update(...) a few times a second with Santa's position
 * and the next stop. This page eases the camera and the sleigh toward that position,
 * so the view stays smooth between updates.
 *
 * Imagery: Sentinel-2 cloudless by EOX. Terrain: Mapzen/AWS Terrain Tiles.
 */
(function () {
  'use strict';

  function report(status) {
    try { if (window.Android && Android.onStatus) Android.onStatus(status); } catch (e) { /* ignore */ }
    console.log('globe status: ' + status);
  }

  function hasWebGL() {
    try {
      var c = document.createElement('canvas');
      return !!(c.getContext('webgl2') || c.getContext('webgl'));
    } catch (e) { return false; }
  }

  if (!hasWebGL()) { report('error:WebGL is not available in this TV\'s WebView'); return; }
  if (typeof maplibregl === 'undefined') { report('error:the map library did not load (WebView too old?)'); return; }

  // ---- Sleigh and reindeer: an original drawing, facing right. ----
  var SLEIGH_SVG =
    '<svg viewBox="0 0 300 120" xmlns="http://www.w3.org/2000/svg">' +
    // harness line from sleigh to the lead reindeer
    '<path d="M86 70 C140 66 190 58 280 44" stroke="#d9b36c" stroke-width="2.5" fill="none"/>' +
    // reindeer (three, rising toward the front)
    reindeer(120, 64, 1.0) + reindeer(178, 55, 0.95) + reindeer(236, 46, 0.9) +
    // sleigh body
    '<path d="M8 58 Q8 40 26 40 L74 40 Q90 40 92 56 L96 80 Q96 88 86 88 L22 88 Q10 88 8 76 Z" fill="#c62828" stroke="#7f1010" stroke-width="2"/>' +
    '<path d="M14 50 L88 50" stroke="#ffd666" stroke-width="3"/>' +
    // runner
    '<path d="M4 98 L92 98 Q108 98 108 84" stroke="#e8e8e8" stroke-width="4" fill="none" stroke-linecap="round"/>' +
    '<path d="M24 88 L24 98 M72 88 L72 98" stroke="#e8e8e8" stroke-width="3"/>' +
    // sack of presents
    '<ellipse cx="30" cy="34" rx="16" ry="14" fill="#8d6e3f"/>' +
    '<rect x="40" y="26" width="14" height="14" fill="#2e7d32"/><rect x="46" y="26" width="2" height="14" fill="#ffd666"/>' +
    // Santa
    '<circle cx="66" cy="30" r="13" fill="#c62828"/>' +
    '<circle cx="70" cy="20" r="7" fill="#f5d0b0"/>' +
    '<path d="M62 22 Q70 36 78 22 Q74 32 70 32 Q66 32 62 22 Z" fill="#ffffff"/>' +
    '<path d="M62 17 Q70 4 80 14 L74 16 Z" fill="#c62828"/><circle cx="81" cy="14" r="3" fill="#fff"/>' +
    '</svg>';

  function reindeer(x, y, s) {
    return '<g transform="translate(' + x + ',' + y + ') scale(' + s + ')">' +
      '<ellipse cx="0" cy="0" rx="20" ry="9" fill="#8a5a2b"/>' +             // body
      '<path d="M14 -4 L24 -16" stroke="#8a5a2b" stroke-width="6" stroke-linecap="round"/>' + // neck
      '<ellipse cx="28" cy="-18" rx="7" ry="5" fill="#8a5a2b"/>' +            // head
      '<circle cx="35" cy="-17" r="2.5" fill="#5b3a1a"/>' +                   // nose
      '<path d="M24 -22 L20 -32 M20 -32 L15 -34 M20 -32 L22 -38 M28 -22 L30 -33 M30 -33 L26 -37 M30 -33 L35 -36" stroke="#e0c9a0" stroke-width="2" fill="none"/>' + // antlers
      '<path d="M-14 6 L-22 16 M-8 7 L-10 18 M10 7 L16 17 M15 5 L24 13" stroke="#6d4520" stroke-width="3" stroke-linecap="round"/>' + // legs, galloping
      '<path d="M-20 -2 L-26 -6" stroke="#f0e6d2" stroke-width="3" stroke-linecap="round"/>' + // tail
      '</g>';
  }


  // ---- Diagnostics: shown in a corner of the page and sent to the app. ----
  var diag = {
    chrome: (navigator.userAgent.match(/Chrome\/([\d.]+)/) || [])[1] || 'unknown',
    gl: 'unknown', stage: '-', tilesOk: 0, tilesFailed: 0, terrainOk: 0, terrainFailed: 0, frames: 0, lastError: ''
  };
  var diagEl = document.createElement('div');
  diagEl.style.cssText = 'position:absolute;top:8px;left:50%;transform:translateX(-50%);z-index:3;color:#cfd8dc;' +
    'font:13px monospace;text-align:center;text-shadow:0 0 3px #000;pointer-events:none;white-space:pre';
  diagEl.style.display = 'none'; // the app shows these natively; set to '' to see them in a browser
  document.body.appendChild(diagEl);
  function diagText() {
    return 'WebView ' + diag.chrome + ' | ' + diag.gl + '\n' + 'mode ' + diag.stage +
      ' | imagery ' + diag.tilesOk + ' ok/' + diag.tilesFailed + ' failed' +
      ' | terrain ' + diag.terrainOk + '/' + diag.terrainFailed + ' | frames ' + diag.frames +
      (diag.lastError ? '\n' + diag.lastError : '');
  }
  setInterval(function () {
    diagEl.textContent = diagText();
    try { if (window.Android && Android.onDiag) Android.onDiag(diagText()); } catch (e) { /* ignore */ }
  }, 1000);
  window.addEventListener('error', function (e) { diag.lastError = 'js: ' + (e.message || e); });

  (function probeGL() {
    try {
      var c = document.createElement('canvas');
      var gl = c.getContext('webgl2') || c.getContext('webgl');
      if (!gl) { diag.gl = 'no WebGL'; return; }
      var ext = gl.getExtension('WEBGL_debug_renderer_info');
      diag.gl = (gl instanceof WebGL2RenderingContext ? 'WebGL2 ' : 'WebGL1 ') +
        (ext ? gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) : gl.getParameter(gl.RENDERER));
    } catch (e) { diag.gl = 'probe failed: ' + e.message; }
  })();

  // Tried in order. Each later mode asks less of the TV's graphics chip.
  var STAGES = [
    { name: 'globe+terrain', globe: true, terrain: true },
    { name: 'globe', globe: true, terrain: false },
    { name: 'flat+terrain', globe: false, terrain: true },
    { name: 'flat', globe: false, terrain: false }
  ];

  function buildStyle(stage) {
    var style = {
      version: 8,
      sky: {
        'sky-color': '#071428',
        'horizon-color': '#2a4f80',
        'sky-horizon-blend': 0.5,
        'fog-color': '#0e2342',
        'horizon-fog-blend': 0.3,
        'fog-ground-blend': 0.92,
        'atmosphere-blend': ['interpolate', ['linear'], ['zoom'], 0, 1, 4, 0.8, 6, 0.25, 8, 0.1]
      },
      sources: {
        satellite: {
          type: 'raster',
          tiles: ['https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2020_3857/default/g/{z}/{y}/{x}.jpg'],
          tileSize: 256,
          maxzoom: 15,
          attribution: 'Sentinel-2 cloudless 2020 by <a href="https://s2maps.eu">EOX IT Services GmbH</a> (contains modified Copernicus Sentinel data 2020)'
        }
      },
      layers: [
        { id: 'background', type: 'background', paint: { 'background-color': '#0d2a4d' } },
        { id: 'satellite', type: 'raster', source: 'satellite', paint: { 'raster-fade-duration': 0 } }
      ]
    };
    if (stage.globe) style.projection = { type: 'globe' };
    if (stage.terrain) {
      style.sources.terrain = {
        type: 'raster-dem',
        tiles: ['https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png'],
        tileSize: 256,
        maxzoom: 12,
        encoding: 'terrarium',
        attribution: 'Terrain: <a href="https://github.com/tilezen/joerd/blob/master/docs/attribution.md">Mapzen, AWS Terrain Tiles</a>'
      };
      style.terrain = { source: 'terrain', exaggeration: 2.0 };
    }
    return style;
  }

  /** True if the map canvas really shows something (not an empty, transparent canvas). */
  function canvasHasContent() {
    try {
      var src = map.getCanvas();
      var w = 48, h = 27;
      var tmp = document.createElement('canvas');
      tmp.width = w; tmp.height = h;
      var t = tmp.getContext('2d');
      t.drawImage(src, 0, 0, w, h);
      var d = t.getImageData(0, 0, w, h).data, lit = 0;
      for (var i = 0; i < d.length; i += 4) {
        if (d[i + 3] > 0 && d[i] + d[i + 1] + d[i + 2] > 15) lit++;
      }
      return lit > w * h * 0.3;
    } catch (e) {
      diag.lastError = 'check: ' + e.message;
      return true; // cannot check; assume it works
    }
  }

  var map = null;
  var loaded = false;
  var stageIndex = 0;

  function start() {
    if (stageIndex >= STAGES.length) {
      report('error:the TV could not draw the 3D map (WebView ' + diag.chrome + ', ' + diag.gl + ')');
      return;
    }
    var stage = STAGES[stageIndex];
    diag.stage = stage.name;
    loaded = false;
    try {
      map = new maplibregl.Map({
        container: 'map',
        attributionControl: { compact: true },
        interactive: false,
        center: current ? [current.lng, current.lat] : [168, 80],
        zoom: 3,
        pitch: 70,
        maxPitch: 80,
        fadeDuration: 0,
        canvasContextAttributes: { preserveDrawingBuffer: true, powerPreference: 'default' },
        style: buildStyle(stage)
      });
    } catch (e) {
      diag.lastError = stage.name + ': ' + e.message;
      stageIndex++;
      start();
      return;
    }

    var thisMap = map;
    var settled = false;
    function giveUp(why) {
      if (settled || thisMap !== map) return;
      settled = true;
      diag.lastError = stage.name + ': ' + why;
      removeMarkers();
      try { thisMap.remove(); } catch (e) { /* ignore */ }
      map = null;
      stageIndex++;
      start();
    }
    function verify() {
      if (settled || thisMap !== map) return;
      if (canvasHasContent()) {
        settled = true;
        loaded = true;
        report('ready');
      } else {
        giveUp('nothing was drawn');
      }
    }

    map.on('render', function () { diag.frames++; });
    map.on('webglcontextlost', function () { giveUp('graphics context lost'); });
    map.on('data', function (e) {
      if (e.dataType === 'source' && e.tile) {
        if (e.sourceId === 'satellite') diag.tilesOk++;
        if (e.sourceId === 'terrain') diag.terrainOk++;
      }
    });
    map.on('error', function (e) {
      var msg = (e && e.error && e.error.message) || 'unknown error';
      if (e && e.sourceId === 'satellite') { diag.tilesFailed++; return; }
      if (e && e.sourceId === 'terrain') { diag.terrainFailed++; return; }
      diag.lastError = stage.name + ': ' + msg;
    });
    map.on('load', function () {
      addMarkers();
      // Give the first frames time to draw, then check the canvas really shows something.
      setTimeout(verify, 4000);
    });
    setTimeout(function () { if (!settled) giveUp('did not load in 25 s'); }, 25000);
  }

  // ---- Markers (re-created for each map attempt) ----
  var sleighEl = document.createElement('div');
  sleighEl.className = 'sleigh';
  sleighEl.innerHTML = '<div class="bob"><div class="sleigh-inner">' + SLEIGH_SVG + '</div></div>';
  var sleighInner = sleighEl.querySelector('.sleigh-inner');
  var nextEl = document.createElement('div');
  nextEl.className = 'stop-label';
  var sleigh = null, nextMarker = null;
  var visitedMarkers = {};

  function addMarkers() {
    sleigh = new maplibregl.Marker({ element: sleighEl, anchor: 'left', offset: [-66, 0], opacity: '1', opacityWhenCovered: '1' })
      .setLngLat(current ? [current.lng, current.lat] : [168, 84]).addTo(map);
    nextMarker = new maplibregl.Marker({ element: nextEl, anchor: 'left', offset: [-11, 0], opacity: '1', opacityWhenCovered: '1' })
      .setLngLat(lastNext || [0, 0]).addTo(map);
  }
  function removeMarkers() {
    if (sleigh) sleigh.remove();
    if (nextMarker) nextMarker.remove();
    Object.keys(visitedMarkers).forEach(function (k) { visitedMarkers[k].remove(); });
    sleigh = nextMarker = null;
    visitedMarkers = {};
  }
  var lastNext = null;

  function markVisited(id, lng, lat) {
    if (!map || !loaded || visitedMarkers[id]) return;
    var el = document.createElement('div');
    el.className = 'visited';
    visitedMarkers[id] = new maplibregl.Marker({ element: el, opacityWhenCovered: '1' }).setLngLat([lng, lat]).addTo(map);
    var ids = Object.keys(visitedMarkers);
    if (ids.length > 40) { visitedMarkers[ids[0]].remove(); delete visitedMarkers[ids[0]]; }
  }

  // ---- Camera ----
  var target = null;     // latest position from the app
  var current = null;    // eased position on screen
  var heading = 0;       // direction of travel, degrees clockwise from north
  var camBearing = 0;
  var zoom = 6.5;
  var targetZoom = 6.5;
  // The camera looks across Santa's path, so the sleigh is seen from the side, flying up and to the right.
  var SIDE_ANGLE = 60;

  function wrap(d) { return ((d % 360) + 540) % 360 - 180; }
  function toRad(d) { return d * Math.PI / 180; }
  function bearingTo(lat1, lng1, lat2, lng2) {
    var y = Math.sin(toRad(lng2 - lng1)) * Math.cos(toRad(lat2));
    var x = Math.cos(toRad(lat1)) * Math.sin(toRad(lat2)) -
      Math.sin(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.cos(toRad(lng2 - lng1));
    return Math.atan2(y, x) * 180 / Math.PI;
  }

  function frame() {
    if (target) {
      if (!current) {
        current = { lat: target.lat, lng: target.lng };
        camBearing = wrap(heading - SIDE_ANGLE);
      }
      var k = 0.08;
      current.lat += (target.lat - current.lat) * k;
      current.lng = wrap(current.lng + wrap(target.lng - current.lng) * k);
      zoom += (targetZoom - zoom) * 0.06;
      camBearing = wrap(camBearing + wrap(heading - SIDE_ANGLE - camBearing) * 0.02);

      if (map && loaded) {
        map.jumpTo({ center: [current.lng, current.lat], zoom: zoom, bearing: camBearing, pitch: 70 });
      }
      if (sleigh) sleigh.setLngLat([current.lng, current.lat]);
      // Screen angle of travel = heading - camera bearing (clockwise from up). The drawing faces right (90).
      var rot = wrap(heading - camBearing) - 90;
      sleighInner.style.transform = 'rotate(' + rot.toFixed(1) + 'deg)';
    }
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);

  // ---- Snow ----
  var snow = document.getElementById('snow');
  var ctx = snow.getContext('2d');
  var flakes = [];
  function resize() { snow.width = window.innerWidth; snow.height = window.innerHeight; }
  window.addEventListener('resize', resize); resize();
  for (var i = 0; i < 90; i++) {
    flakes.push({ x: Math.random(), y: Math.random(), r: 1 + Math.random() * 2.5, s: 0.0006 + Math.random() * 0.0012, d: Math.random() * 6 });
  }
  function drawSnow(t) {
    ctx.clearRect(0, 0, snow.width, snow.height);
    ctx.fillStyle = 'rgba(255,255,255,0.75)';
    for (var i = 0; i < flakes.length; i++) {
      var f = flakes[i];
      f.y += f.s; if (f.y > 1) { f.y = 0; f.x = Math.random(); }
      var x = (f.x + Math.sin(t / 2000 + f.d) * 0.01) * snow.width;
      ctx.beginPath(); ctx.arc(x, f.y * snow.height, f.r, 0, 6.283); ctx.fill();
    }
    requestAnimationFrame(drawSnow);
  }
  requestAnimationFrame(drawSnow);

  // ---- Start once the page has a real size (the WebView can start at 0 x 0) ----
  (function waitForSize() {
    if (window.innerWidth > 10 && window.innerHeight > 10) start();
    else setTimeout(waitForSize, 200);
  })();
  window.addEventListener('resize', function () { if (map) map.resize(); });

  // ---- Mirror mode ----
  // Some TV WebViews draw WebGL but never show it on screen. In mirror mode every frame is
  // copied into an ordinary 2D canvas, which those WebViews do show.
  var mirror = null, mirrorCtx = null;
  function drawMirror() {
    if (!mirror || !map) return;
    var src = map.getCanvas();
    var w = Math.max(1, Math.round(src.clientWidth / 2)), h = Math.max(1, Math.round(src.clientHeight / 2));
    if (mirror.width !== w || mirror.height !== h) { mirror.width = w; mirror.height = h; }
    try { mirrorCtx.drawImage(src, 0, 0, w, h); } catch (e) { diag.lastError = 'mirror: ' + e.message; }
  }
  function enableMirror() {
    if (mirror || !map) return;
    var src = map.getCanvas();
    mirror = document.createElement('canvas');
    mirror.style.cssText = 'position:absolute;left:0;top:0;width:100%;height:100%;pointer-events:none';
    src.parentNode.insertBefore(mirror, src.nextSibling);
    mirrorCtx = mirror.getContext('2d');
    map.on('render', drawMirror);
    diag.stage += ' (mirror)';
    drawMirror();
    map.triggerRepaint();
  }

  // ---- API for the app ----
  window.santa = {
    /** Called by the app when its own screenshot shows the map is not visible. */
    mirror: function () { enableMirror(); },

    /**
     * lat, lng: Santa now. nextLat, nextLng, nextName: the stop he is at or heading to.
     * atStop: true while delivering. prevId/prevLat/prevLng: last stop reached, shown as a gold dot.
     * zoomLevel: 3 (far) to 11 (close).
     */
    update: function (lat, lng, nextLat, nextLng, nextName, atStop, prevId, prevLat, prevLng, zoomLevel) {
      target = { lat: lat, lng: lng };
      if (!atStop) {
        var dLat = nextLat - lat, dLng = wrap(nextLng - lng);
        if (Math.abs(dLat) + Math.abs(dLng) > 0.0005) heading = bearingTo(lat, lng, nextLat, nextLng);
      }
      targetZoom = zoomLevel;
      lastNext = [nextLng, nextLat];
      if (nextMarker) nextMarker.setLngLat(lastNext);
      nextEl.textContent = atStop ? '' : nextName;
      nextEl.style.display = atStop ? 'none' : '';
      if (prevId && prevId !== 'takeoff') markVisited(prevId, prevLng, prevLat);
    }
  };
})();
