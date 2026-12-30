const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

async function queue(role) {
  const elements = {};
  const context = vm.createContext({
    document: {
      body: { getAttribute: () => 'review-queue' },
      getElementById(id) { return elements[id] ??= {}; },
      querySelectorAll() { return []; }
    },
    api: { async get(url) {
      if (url === '/api/auth/me') return { roleCode: role, displayName: 'User' };
      return { list: [{ runId: 7, imageId: 8, lineName: 'Test', candidateCnt: 1 }] };
    }}
  });
  context.window = context;
  for (const script of ['ui', 'app']) {
    vm.runInContext(fs.readFileSync(require.resolve('../../main/resources/static/app/js/' + script + '.js'), 'utf8'), context);
  }
  await new Promise(resolve => setImmediate(resolve));
  return elements.rows.innerHTML;
}

test('administrator and reviewer get the formal review queue action', async () => {
  for (const role of ['ADMIN', 'REVIEWER']) {
    assert.match(await queue(role), /开始复核/);
  }
  assert.match(await queue('INSPECTOR'), /查看与补框/);
});

test('installation and upgrade use the same administrator-capable review procedure', () => {
  const root = path.resolve(__dirname, '../../../..');
  const baseline = fs.readFileSync(path.join(root, 'db/03_plsql.sql'), 'utf8');
  const procedure = baseline.match(/CREATE OR REPLACE PROCEDURE p_submit_review\([\s\S]*?\nEND;\r?\n\//)[0];
  assert.match(procedure, /role_code IN \('REVIEWER','ADMIN'\)/);
  const upgrade = fs.readFileSync(path.join(root, 'db/09_admin_review.sql'), 'utf8');
  assert.ok(upgrade.replaceAll('\r', '').includes(procedure.replaceAll('\r', '')));
});
