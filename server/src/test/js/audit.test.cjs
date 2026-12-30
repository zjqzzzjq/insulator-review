const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

async function renderAudit(rows, total = rows.length) {
  const elements = {'audit-event':{value:''},'audit-from':{value:''},'audit-to':{value:''}}, calls = [];
  const context = vm.createContext({
    document: {
      body: { getAttribute: () => 'audit' },
      getElementById(id) { return elements[id] ??= { value: '', disabled: false }; },
      querySelectorAll() { return []; }
    },
    api: { async get(url) {
      if (url === '/api/auth/me') return { roleCode: 'ADMIN', displayName: '管理员' };
      calls.push(url);
      return { list: rows, total, page: url.includes('page=2') ? 2 : 1, size: 20 };
    }}
  });
  context.window = context;
  for (const script of ['ui', 'app']) {
    vm.runInContext(fs.readFileSync(require.resolve('../../main/resources/static/app/js/' + script + '.js'), 'utf8'), context);
  }
  await new Promise(resolve => setImmediate(resolve));
  return { elements, calls };
}

test('audit shows Chinese descriptions, escaped identities and working image links', async () => {
  const { elements } = await renderAudit([{
    eventId: 9, occurredAt: '2026-12-29T12:30:00',
    eventLabel: '提交图片复核', actorLabel: '张三（worker）', targetLabel: '图片 21',
    targetTypeLabel: '图片复核', summary: '已提交复核结论。',
    fields: [{ label: '复核结论', value: '发现绝缘子串' }, { label: '复核备注', value: '<img onerror=alert(1)>' }],
    canvasUrl: 'workbench.html?runId=17', taskUrl: 'task-detail.html?id=3',
    detailJson: '{"password":"secret"}', eventType: 'REVIEW_SUBMIT'
  }]);
  assert.match(elements.rows.innerHTML, /提交图片复核/);
  assert.match(elements.rows.innerHTML, /张三（worker）/);
  assert.match(elements.rows.innerHTML, /发现绝缘子串/);
  assert.match(elements.rows.innerHTML, /workbench.html\?runId=17/);
  assert.match(elements.rows.innerHTML, /&lt;img onerror/);
  assert.doesNotMatch(elements.rows.innerHTML, /REVIEW_SUBMIT|secret|<pre>|<img onerror/);
  assert.doesNotMatch(elements['page-content'].innerHTML, /AUDIT TRAIL/);
});

test('audit filters and pagination can reach records beyond the first page', async () => {
  const { elements, calls } = await renderAudit([], 45);
  assert.equal(elements['audit-next'].disabled, false);
  await elements['audit-next'].onclick();
  assert.match(calls.at(-1), /page=2/);
  elements['audit-event'].value = 'USER_PASSWORD_RESET';
  elements['audit-from'].value = '2026-12-01';
  elements['audit-to'].value = '2026-12-29';
  await elements['audit-search'].onclick();
  assert.match(calls.at(-1), /page=1/);
  assert.match(calls.at(-1), /eventType=USER_PASSWORD_RESET/);
  assert.match(calls.at(-1), /fromDate=2026-12-01/);
  assert.match(elements['audit-pagination'].innerHTML, /共 45 条/);
});

test('personal activity uses the same Chinese event names', async () => {
  const context=vm.createContext({}); context.window=context;
  vm.runInContext(fs.readFileSync(require.resolve('../../main/resources/static/app/js/ui.js'),'utf8'),context);
  assert.equal(context.ui.auditEvent('USER_PASSWORD_RESET'),'重置用户密码');
  assert.equal(context.ui.auditTarget('IMAGE_REVIEW'),'图片复核');
  assert.equal(context.ui.auditEvent('NEW_EVENT'),'其他操作');
});
