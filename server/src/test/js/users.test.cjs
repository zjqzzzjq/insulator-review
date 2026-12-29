const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

async function openUsers(list = [], page = 'users', roleCode = 'ADMIN') {
  const elements = {};
  const requests = [];
  const controls = {};
  const dialog = {
    addEventListener() {}, remove() { this.closed = true; },
    querySelector(selector) {
      return controls[selector] ??= {
        addEventListener(name, handler) {this[name] = handler;},
        querySelector: dialog.querySelector, focus() {}
      };
    }
  };
  const document = {
    removeEventListener() {},
    body: {getAttribute: () => page, appendChild() {dialog.closed = false;}},
    querySelectorAll() {return [];},
    getElementById(id) { return elements[id] ??= {value: '', addEventListener() {}}; },
    createElement: () => dialog
  };
  const user = {userId: 2, username: 'self', displayName: 'Self', roleCode};
  const api = {async get(url) {
    if (url === '/api/auth/me') return user;
    if (url === '/api/auth/profile') return {user, stats: {}, recentActivity: []};
    return {list, total: list.length, size: 20};
  }, async post(url, body) {requests.push([url, body.userId]);}};
  const context = vm.createContext({document, api, clearTimeout() {}, setTimeout() {}, removeEventListener() {},
    FormData: class extends Map {constructor(form){super(Object.entries(form.fields || {}));}}});
  context.window = context;
  for (const script of ['ui', 'app']) {
    vm.runInContext(fs.readFileSync(require.resolve('../../main/resources/static/app/js/' + script + '.js'), 'utf8'), context);
  }
  await new Promise(resolve => setImmediate(resolve));
  return {elements, dialog, controls, requests};
}

test('new account shows Chinese role names and submits the original role codes', async () => {
  const {elements, dialog} = await openUsers();
  elements['new-user'].onclick();
  assert.doesNotMatch(dialog.innerHTML, /value="12345678"/);
  const select = dialog.innerHTML.match(/<select name="roleCode">(.*?)<\/select>/)[1];
  const roles = Array.from(select.matchAll(/<option value="([^"]+)">([^<]+)<\/option>/g), m => m.slice(1));
  assert.deepEqual(roles, [['INSPECTOR', '巡检员'], ['REVIEWER', '复核员'], ['ADMIN', '管理员']]);
});

test('account button opens only the selected profile with no credentials or save action', async () => {
  const {elements, dialog} = await openUsers([
    {userId: 2, username: 'another-user', roleCode: 'ADMIN', status: 'ACTIVE'},
    {userId: 17, username: 'reader', displayName: '李<明>', roleCode: 'REVIEWER',
      status: 'DISABLED', createdAt: '2026-12-29 09:24:16', lastLoginAt: null,
      password: 'hidden-value', passwordHash: 'hidden-hash'}
  ]);
  assert.match(elements.rows.innerHTML, /<button[^>]*data-profile="17"[^>]*>reader<\/button>/);
  await elements.rows.onclick({target: {closest(selector) {
    return selector === '[data-profile]' ? {dataset: {profile: '17'}, focus() {}} : null;
  }}});
  assert.match(dialog.innerHTML, /reader/);
  assert.match(dialog.innerHTML, /李&lt;明&gt;/);
  assert.match(dialog.innerHTML, /复核员/);
  assert.match(dialog.innerHTML, /停用/);
  assert.match(dialog.innerHTML, /2026-12-29 09:24:16/);
  assert.match(dialog.innerHTML, /从未登录/);
  assert.doesNotMatch(dialog.innerHTML, /密码|hidden-value|hidden-hash|another-user|type="submit"|<input/);
});

for (const page of ['users', 'profile']) {
  test(page + ' protects admins and requires explicit confirmation to withdraw another account', async () => {
    const {elements, dialog, controls, requests} = await openUsers([
      {userId: 2, username: 'self', roleCode: 'ADMIN', status: 'ACTIVE'},
      {userId: 3, username: 'other', roleCode: 'ADMIN', status: 'ACTIVE'},
      {userId: 4, username: 'user<4>', roleCode: 'INSPECTOR', status: 'DISABLED'},
      {userId: 5, username: 'archived', roleCode: 'REVIEWER', status: 'WITHDRAWN'},
      {userId: 6, username: 'reviewer', roleCode: 'REVIEWER', status: 'ACTIVE'}
    ], page);
    assert.doesNotMatch(elements['page-content'].innerHTML, /id="profile-withdraw"/);
    assert.doesNotMatch(elements.rows.innerHTML, /data-(id|withdraw)="[235]"/);
    assert.match(elements.rows.innerHTML, /data-withdraw="4"/);
    assert.match(elements.rows.innerHTML, /data-withdraw="6"/);
    const click = () => elements.rows.onclick({target: {closest(selector) {
      return selector === '[data-withdraw]' ? {dataset: {withdraw: '4'}, focus() {}} : null;
    }}});
    await click();
    assert.match(dialog.innerHTML, /确定要注销此账户吗？/);
    assert.match(dialog.innerHTML, /user&lt;4&gt;/);
    controls['[data-close]'].onclick();
    assert.ok(dialog.closed);
    assert.deepEqual(requests, []);
    await click();
    await controls.form.submit({preventDefault() {}, currentTarget: controls.form});
    assert.deepEqual(requests, [['/api/user/withdraw', 4]]);
    assert.ok(dialog.closed);
  });
}

test('ordinary profile keeps password confirmation and has no administrator list', async () => {
  const {elements, dialog} = await openUsers([], 'profile', 'INSPECTOR');
  assert.equal(elements.rows, undefined);
  elements['profile-withdraw'].onclick();
  assert.match(dialog.innerHTML, /确定要注销此账户吗？/);
  assert.match(dialog.innerHTML, /name="password"/);
});

test('reset is limited to ordinary accounts and requires matching new passwords', async () => {
  const {elements, dialog, controls, requests} = await openUsers([
    {userId: 2, roleCode: 'ADMIN', status: 'ACTIVE'},
    {userId: 3, roleCode: 'ADMIN', status: 'ACTIVE'},
    {userId: 4, roleCode: 'INSPECTOR', status: 'WITHDRAWN'},
    {userId: 5, roleCode: 'INSPECTOR', status: 'DISABLED'},
    {userId: 6, roleCode: 'REVIEWER', status: 'ACTIVE', username: 'reader<6>'}
  ]);
  assert.doesNotMatch(elements.rows.innerHTML, /data-reset="[234]"/);
  assert.match(elements.rows.innerHTML, /data-reset="5"/);
  assert.match(elements.rows.innerHTML, /data-reset="6"/);
  const click = () => elements.rows.onclick({target: {closest(selector) {
    return selector === '[data-reset]' ? {dataset: {reset: '6'}, focus() {}} : null;
  }}});
  await click();
  assert.match(dialog.innerHTML, /reader&lt;6&gt;/);
  assert.equal(dialog.innerHTML.match(/autocomplete="new-password"/g).length, 2);
  assert.match(dialog.innerHTML, /name="newPassword"[^>]*value="12345678"/);
  assert.match(dialog.innerHTML, /name="confirmPassword"[^>]*value="12345678"/);
  controls['[data-close]'].onclick();
  assert.deepEqual(requests, []);
  await click();
  const form = controls.form;
  const submit = () => form.submit({preventDefault() {}, currentTarget: form});
  form.fields = {newPassword: 'abcdefgh', confirmPassword: 'wrong123'};
  await submit();
  assert.equal(dialog.closed, false);
  assert.match(controls['[data-modal-error]'].textContent, /不一致/);
  assert.deepEqual(requests, []);
  form.fields.confirmPassword = form.fields.newPassword;
  await submit();
  assert.deepEqual(requests, [['/api/user/reset-password', 6]]);
  assert.ok(dialog.closed);
});
