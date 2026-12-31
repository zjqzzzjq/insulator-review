const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

async function modelsPage({ training = [], engine = 'onnx', post, device = {}, clock } = {}) {
  const later = () => new Promise(resolve => setImmediate(resolve));
  const button = { dataset: { model: '2', active: 'N' }, closest() { return this; } };
  const elements = {
    rows: { querySelectorAll() { return [button]; } },
    'train-panel': { isConnected: !!clock, querySelector(selector) { return elements[selector]; } },
    form: { querySelector() { return {}; } },
    '#train-note': {},
    '#device-status': {}, '#gpu-name': {}, '#gpu-cuda': {}, '#gpu-memory': {},
    '#gpu-load': {}, '#gpu-meter': {}, '#gpu-info': {},
    '#train-records': { children: [], appendChild(child) { this.children.push(child); } }
  };
  const document = {
    body: { getAttribute: () => 'models' },
    getElementById(id) { return elements[id] ??= {}; },
    createElement() { return { children: [], appendChild(child) { this.children.push(child); } }; }
  };
  const versions = [
    { modelId: 1, modelVersion: 'old', isActive: 'Y', map50: 0 },
    { modelId: 2, modelVersion: 'next', isActive: 'N', map50: 0.00002 }
  ];
  const api = {
    async get(url) {
      if (url === '/api/auth/me') return { roleCode: 'ADMIN' };
      if (url === '/api/training') return training;
      if (url === '/api/training/device') return device;
      assert.equal(url, '/api/model/list');
      return versions;
    },
    async post(url, change) {
      assert.equal(url, '/api/model/toggle');
      assert.equal(change.modelId, 2);
      assert.equal(change.isActive, 'Y');
      if (post) await post();
      versions[0].isActive = 'N';
      versions[1].isActive = 'Y';
    }
  };
  const window = new EventTarget();
  window.insulatorBridge = { appInfo() { return JSON.stringify({ engine }); } };
  const context = vm.createContext({ document, window, api, clearTimeout, ...clock });
  const toasts = [];
  for (const script of ['ui', 'training', 'app']) {
    const path = require.resolve('../../main/resources/static/app/js/' + script + '.js');
    vm.runInContext(fs.readFileSync(path, 'utf8'), context);
    context.ui = window.ui;
    context.ui.toast = (message, error) => toasts.push({ message, error });
  }
  await later();
  return {
    button, elements, toasts, window,
    click() { return elements.rows.onclick({ target: button }); },
    records: elements['#train-records'].children.map(record =>
      record.children.map(child => child.textContent).join('\n'))
  };
}

function run(epochs, map50) {
  return {
    started: '2026-12-29T00:00:00Z', state: 'COMPLETED', weights: 'best.pt',
    completed: epochs, epochs, metrics: { 'metrics/mAP50(B)': map50, 'train/box_loss': 1.2 }
  };
}

test('GPU information replaces device codes and shows live zero values', async () => {
  const { elements, records } = await modelsPage({
    training: [{ ...run(50, .98), device:'cuda:0' }],
    device: { device:'gpu', name:'Laptop GPU', cuda:'12.8', usedMiB:3256, totalMiB:8151, utilization:0 }
  });
  assert.doesNotMatch(records[0], /cuda:0/);
  assert.match(records[0], /GPU/);
  assert.equal(elements['#device-status'].textContent, 'GPU 加速已启用');
  assert.equal(elements['#gpu-name'].textContent, 'Laptop GPU');
  assert.equal(elements['#gpu-cuda'].textContent, '12.8');
  assert.equal(elements['#gpu-memory'].textContent, '3.18 / 8 GB');
  assert.equal(elements['#gpu-load'].textContent, '0%');
});

test('CPU and unavailable GPU counters do not pretend to be real measurements', async () => {
  const cpu = await modelsPage({ device:{device:'cpu'} });
  assert.match(cpu.elements['#device-status'].textContent, /CPU/);
  assert.equal(cpu.elements['#gpu-info'].hidden, true);
  const gpu = await modelsPage({ device:{device:'gpu', name:'GPU'} });
  assert.equal(gpu.elements['#gpu-load'].textContent, '暂不可用');
  assert.equal(gpu.elements['#gpu-memory'].textContent, '暂不可用');
});

test('completed jobs keep the live meter refreshing until the page closes', async () => {
  const device = { device:'gpu', utilization:12 };
  const timers = new Map();
  const clock = {
    setTimeout(fn, ms) { timers.set(fn, ms); return fn; },
    clearTimeout(fn) { timers.delete(fn); }
  };
  const page = await modelsPage({ device, clock, training:[run(50, .98)] });
  assert.equal(page.elements['#gpu-meter'].value, 12);
  assert.deepEqual([...timers.values()], [2000]);
  device.utilization = 87;
  await [...timers.keys()][0]();
  assert.equal(page.elements['#gpu-load'].textContent, '87%');
  assert.equal(page.elements['#gpu-meter'].value, 87);
  page.window.dispatchEvent(new Event('pagehide'));
  assert.equal(timers.size, 0);
});

test('training displays the best checkpoint separately from the last epoch, including small mAP', async () => {
  const { elements, records } = await modelsPage({ training: [
    { ...run(5, 0.00002), bestEpoch: 3, bestMetrics: { 'metrics/mAP50(B)': 0.25 } },
    run(1, 0.00002), run(4, 0.1), run(1, 0)
  ] });
  assert.match(records[0], /最佳权重（第 3 轮）.*mAP@0.5 0\.25\n末轮（第 5 轮）.*mAP@0.5 0\.00002/);
  assert.match(records[1], /最佳权重（第 1 轮）.*定位损失 1\.2.*mAP@0.5 0\.00002/);
  assert.match(records[2], /缺少最佳权重的验证指标/);
  assert.match(records[2], /末轮（第 4 轮）.*mAP@0.5 0\.1/);
  assert.match(records[3], /mAP@0.5 0\n/);
  assert.match(elements.rows.innerHTML, /<td>0\.00002<\/td>/);
});

test('failed activation keeps the previous selection and displays the server error', async () => {
  const page = await modelsPage({ post() { throw new Error('权重文件缺失'); } });
  const before = page.elements.rows.innerHTML;
  await page.click();
  assert.equal(page.elements.rows.innerHTML, before);
  assert.equal(page.button.disabled, false);
  assert.equal(page.button.textContent, '启用');
  assert.match(page.toasts[0].message, /权重文件缺失/);
  assert.equal(page.toasts[0].error, true);
});

test('model activation waits for confirmation and blocks double clicks', async () => {
  let resolve;
  let calls = 0;
  const page = await modelsPage({ post() {
    calls++;
    return new Promise(done => { resolve = done; });
  } });
  const first = page.click();
  assert.equal(page.button.disabled, true);
  const second = page.click();
  assert.equal(calls, 1);
  assert.equal(page.toasts.length, 0);
  resolve();
  await Promise.all([first, second]);
  assert.match(page.elements.rows.innerHTML, /data-model="2" data-active="Y"/);
  assert.match(page.toasts[0].message, /已启用版本 next/);
  assert.match(page.elements['model-mode'].textContent, /当前使用 ONNX 推理/);
});

test('offline mode clearly identifies that detections read precomputed results', async () => {
  const page = await modelsPage({ engine: 'offline' });
  assert.match(page.elements['model-mode'].textContent, /离线演示模式.*离线结果/);
});
