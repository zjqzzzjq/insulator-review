const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

test('new line uses the register suggestion and the title can move the form', async () => {
  const elements = {};
  const form = Object.assign(new EventTarget(), {style: {}, offsetWidth: 550, offsetHeight: 280});
  const title = new EventTarget();
  const wrap = Object.assign(new EventTarget(), {
    clientWidth: 1000, clientHeight: 700,
    querySelector(selector) {
      return {form, h2: title}[selector] || {focus() {}};
    }
  });
  const document = Object.assign(new EventTarget(), {
    body: {getAttribute: () => 'lines', appendChild() {}},
    getElementById(id) { return elements[id] ??= {}; },
    createElement() { return wrap; }
  });
  const window = new EventTarget();
  const api = {async get(url) {
    if (url === '/api/auth/me') return {roleCode: 'ADMIN'};
    if (url === '/api/line/next-code') return 'DEMO-LINE-002';
    return {list: []}; // An empty search result must not reset the numbering.
  }};
  const context = vm.createContext({document, window, api});
  for (const script of ['ui', 'app']) {
    vm.runInContext(fs.readFileSync(require.resolve('../../main/resources/static/app/js/' + script + '.js'), 'utf8'), context);
    context.ui = window.ui;
  }
  await new Promise(resolve => setImmediate(resolve));
  await elements['new-line'].onclick();
  assert.match(wrap.innerHTML, /name="lineCode"[^>]*value="DEMO-LINE-002"/);
  assert.match(wrap.innerHTML, /name="voltageLevel"[^>]*required/);
  assert.match(wrap.innerHTML, /请填写电压等级/);
  assert.doesNotMatch(wrap.innerHTML, /name="voltageLevel"[^>]*\bvalue=/);
  function mouse(target, type, clientX, clientY) {
    target.dispatchEvent(Object.assign(new Event(type), {button: 0, clientX, clientY}));
  }
  mouse(title, 'mousedown', 300, 250);
  mouse(document, 'mousemove', 350, 220);
  assert.equal(form.style.transform, 'translate(50px, -30px)');
  mouse(document, 'mouseup', 350, 220);
  mouse(document, 'mousemove', 500, 460);
  assert.equal(form.style.transform, 'translate(50px, -30px)');
});
