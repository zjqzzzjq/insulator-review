const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

async function workbench(options = {}) {
  const elements = {};
  function element() {
    return {
      style: {}, listeners: {},
      classList: { toggle() {} },
      addEventListener(type, listener) { (this.listeners[type] ??= []).push(listener); },
      getBoundingClientRect() { return { left: 0, top: 0, width: 800, height: 600 }; },
      querySelector() { return elements.hint ??= element(); },
      getContext() { return new Proxy({}, { get: (_, key) => key === 'measureText' ? () => ({ width: 20 }) : () => {} }); }
    };
  }
  const document = Object.assign(element(), {
    activeElement: null,
    getElementById(id) { return elements[id] ??= element(); },
    querySelectorAll() { return []; }
  });
  const sent = [];
  const context = vm.createContext({
    document, URLSearchParams, location: { search: '?runId=1' }, setTimeout, clearTimeout,
    api: {
      async get() { return { runId: 1, imageId: 1, imageWidth: 800, imageHeight: 600,
        canAnnotate: true, canReview: false, boxes: [], suggestions: [], ...options }; },
      async post(url, body) { sent.push({ url, body }); }
    },
    Image: class {
      set src(value) { this.complete = true; this.onload(); }
    }
  });
  context.window = context;
  context.addEventListener = document.addEventListener.bind(document);
  for (const script of ['ui', 'canvas', 'workbench']) {
    vm.runInContext(fs.readFileSync(require.resolve('../../main/resources/static/app/js/' + script + '.js'), 'utf8'), context);
  }
  await context.mountWorkbench(element(), () => '');
  const canvas = elements['review-canvas'];
  function event(target, type, x, y, extra = {}) {
    const ev = { clientX: x, clientY: y, target: canvas, button: 0, preventDefault() {}, ...extra };
    for (const listener of target.listeners[type] ??= []) listener(ev);
  }
  function hover(x, y) { event(document, 'mousemove', x, y); }
  function drag(x, y, endX, endY) {
    event(canvas, 'mousedown', x, y);
    hover(endX, endY);
    event(document, 'mouseup', endX, endY);
  }
  function drawBox() {
    elements['draw-mode'].onclick();
    drag(100, 100, 300, 250);
  }
  return { elements, canvas, document, event, hover, drag, drawBox, sent };
}

test('hovering a newly drawn box shows matching arrows for all eight handles', async () => {
  const w = await workbench();
  w.drawBox();
  for (const [x, y, cursor] of [
    [96, 96, 'nwse-resize'], [200, 96, 'ns-resize'], [304, 96, 'nesw-resize'],
    [304, 175, 'ew-resize'], [304, 254, 'nwse-resize'], [200, 254, 'ns-resize'],
    [96, 254, 'nesw-resize'], [96, 175, 'ew-resize'], [200, 175, 'move'], [600, 450, 'default']
  ]) {
    w.hover(x, y);
    assert.equal(w.canvas.style.cursor, cursor);
  }
});

test('dragging outside half of corner resizes saved annotation and does not pan', async () => {
  const w = await workbench();
  w.drawBox();
  w.drag(96, 96, 76, 66);
  await w.elements['save-annotations'].onclick();
  assert.equal(w.sent.length, 1);
  assert.equal(w.sent[0].url, '/api/review/1/annotations');
  assert.deepEqual(JSON.parse(JSON.stringify(w.sent[0].body.boxes)), [{ x1: 80, y1: 70, x2: 300, y2: 250 }]);
});

test('drawing and explicit image pan show crosshair and move cursors', async () => {
  const w = await workbench();
  w.elements['draw-mode'].onclick();
  w.hover(400, 300);
  assert.equal(w.canvas.style.cursor, 'crosshair');
  w.event(w.document, 'keydown', 400, 300, { code: 'Space', key: ' ' });
  w.hover(400, 300);
  assert.equal(w.canvas.style.cursor, 'move');
  w.event(w.document, 'keyup', 400, 300, { code: 'Space', key: ' ' });
  w.hover(400, 300);
  assert.equal(w.canvas.style.cursor, 'crosshair');
});

test('read-only canvas has no editing cursors or saved annotations', async () => {
  const w = await workbench({ canAnnotate: false, canReview: false });
  w.hover(100, 100);
  assert.equal(w.canvas.style.cursor, 'default');
  w.drag(100, 100, 150, 150);
  assert.equal(w.elements['draw-mode'].disabled, true);
  assert.equal(w.sent.length, 0);
});

for (const [direction, start, end, expected] of [
  ['nw', [100, 100], [80, 80], [80, 80, 300, 250]],
  ['n', [200, 100], [200, 80], [100, 80, 300, 250]],
  ['ne', [300, 100], [320, 80], [100, 80, 320, 250]],
  ['e', [300, 175], [320, 175], [100, 100, 320, 250]],
  ['se', [300, 250], [320, 270], [100, 100, 320, 270]],
  ['s', [200, 250], [200, 270], [100, 100, 300, 270]],
  ['sw', [100, 250], [80, 270], [80, 100, 300, 270]],
  ['w', [100, 175], [80, 175], [80, 100, 300, 250]]
]) {
  test('resizing '+direction+' changes only its corresponding saved edges', async () => {
    const w = await workbench();
    w.drawBox();
    w.drag(...start, ...end);
    await w.elements['save-annotations'].onclick();
    const box = w.sent[0].body.boxes[0];
    assert.deepEqual([box.x1, box.y1, box.x2, box.y2], expected);
  });
}

test('selected manual handles take precedence over overlapping detection boxes', async () => {
  const w = await workbench({ boxes: [{ boxId: 1, x1: 50, y1: 50, x2: 500, y2: 400 }] });
  w.drawBox();
  w.hover(96, 96);
  assert.equal(w.canvas.style.cursor, 'nwse-resize');
  w.drag(96, 96, 76, 66);
  await w.elements['save-annotations'].onclick();
  assert.equal(w.sent[0].body.boxes[0].x1, 80);
});

test('panning after editing leaves the save button available', async () => {
  const w = await workbench();
  w.drawBox();
  w.drag(500, 400, 550, 450);
  assert.equal(w.elements['save-annotations'].disabled, false);
  await w.elements['save-annotations'].onclick();
  assert.equal(w.sent.length, 1);
  const box = w.sent[0].body.boxes[0];
  assert.deepEqual([box.x1, box.y1, box.x2, box.y2], [100, 100, 300, 250]);
});
