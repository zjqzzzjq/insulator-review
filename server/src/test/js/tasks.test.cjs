const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

process.env.TZ = 'Asia/Shanghai';

async function renderTasks(rows) {
  const elements = {};
  const context = vm.createContext({
    document: {
      body: { getAttribute: () => 'tasks' },
      getElementById(id) { return elements[id] ??= { value: '' }; },
      querySelectorAll() { return []; }
    },
    api: { async get(url) {
      if (url === '/api/auth/me') return { roleCode: 'REVIEWER', displayName: 'Reviewer' };
      return { list: rows };
    }}
  });
  context.window = context;
  for (const script of ['ui', 'app']) {
    vm.runInContext(fs.readFileSync(require.resolve('../../main/resources/static/app/js/' + script + '.js'), 'utf8'), context);
  }
  await new Promise(resolve => setImmediate(resolve));
  return elements;
}

test('fully reviewed task displays a green reviewed badge while retaining workflow state', async () => {
  const elements = await renderTasks([{ taskId: 1, taskCode: 'DONE', taskState: 'REVIEWING',
    displayState: 'REVIEWED', imageCnt: 1, detectedCnt: 1, reviewedCnt: 1, completionRate: 1 }]);
  assert.match(elements.rows.innerHTML, /class="pill done">已复核<\/span>/);
  assert.doesNotMatch(elements.rows.innerHTML, /待复核/);
});

test('incomplete and archived tasks keep their respective labels', async () => {
  const elements = await renderTasks([
    { taskId: 2, taskState: 'REVIEWING', displayState: 'REVIEWING' },
    { taskId: 3, taskState: 'ARCHIVED', displayState: 'ARCHIVED' }
  ]);
  assert.match(elements.rows.innerHTML, /class="pill warn">待复核/);
  assert.match(elements.rows.innerHTML, /已归档/);
});

test('task state filter includes a distinct reviewed option', async () => {
  const elements = await renderTasks([]);
  assert.match(elements['page-content'].innerHTML, /<option value="REVIEWED">已复核<\/option>/);
});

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

test('task detail uses the line name supplied by the task progress view', async () => {
  const elements = {};
  const document = {
    body: { getAttribute: () => 'task-detail' },
    getElementById(id) {
      return elements[id] ??= { addEventListener() {}, querySelector() { return {}; } };
    }
  };
  const api = { async get(url) {
    if (url === '/api/auth/me') return { roleCode: 'ADMIN' };
    assert.equal(url, '/api/task/21');
    return {
      task: { taskCode: 'TK-21', taskState: 'ARCHIVED', plannedDate: '2026-12-29' },
      progress: { lineName: '东线 A&B', imageCnt: 0, pendingCnt: 0 },
      images: []
    };
  }};
  const context = vm.createContext({
    document, window: new EventTarget(), api, URLSearchParams, location: { search: '?id=21' }
  });
  for (const script of ['ui', 'app']) {
    const path = require.resolve('../../main/resources/static/app/js/' + script + '.js');
    vm.runInContext(fs.readFileSync(path, 'utf8'), context);
    context.ui = context.window.ui;
  }
  await new Promise(resolve => setImmediate(resolve));
  assert.match(elements['task-summary'].innerHTML, /TK-21 · 东线 A&amp;B/);
  assert.equal(elements['archive-task'].disabled, true);
});
