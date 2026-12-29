const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

process.env.TZ = 'Asia/Shanghai';

test('new task defaults to the local calendar day just after midnight', async () => {
  const elements = {};
  let dialog;
  const document = {
    body: { getAttribute: () => 'tasks', appendChild(el) { dialog = el; } },
    getElementById(id) { return elements[id] ??= {}; },
    createElement() {
      return { addEventListener() {}, querySelector() { return { addEventListener() {}, focus() {} }; } };
    }
  };
  const api = {
    async get(url) {
      if (url === '/api/auth/me') return { roleCode: 'ADMIN' };
      return { list: url.startsWith('/api/line/list') ? [{ lineId: 1 }] : [] };
    }
  };
  class LocalMidnight extends Date {
    constructor() { super(2027, 0, 1, 0, 15); }
  }
  const context = vm.createContext({ document, api, Date: LocalMidnight });
  context.window = context;
  for (const script of ['ui', 'app']) {
    const path = require.resolve('../../main/resources/static/app/js/' + script + '.js');
    vm.runInContext(fs.readFileSync(path, 'utf8'), context);
  }
  await new Promise(resolve => setImmediate(resolve));
  await elements['new-task'].onclick();
  assert.match(dialog.innerHTML, /<h2 class="modal-handle"/);
  assert.match(dialog.innerHTML, /name="plannedDate" value="2027-01-01"/);
});
