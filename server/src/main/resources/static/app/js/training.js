window.mountTraining = function (container) {
  container.innerHTML = `<div class="panel-body">
    <form id="train-form" class="toolbar">
      <label class="field">训练轮数（1–80）<input id="train-epochs" type="number" min="1" max="80" step="1" value="50" required></label>
      <button class="button primary" type="submit">开始训练</button>
    </form>
    <section class="training-device" aria-label="本机训练设备">
      <div class="device-row"><span>训练设备</span><strong id="device-status" role="status">正在读取训练环境…</strong></div>
      <div id="gpu-info" hidden>
        <div class="device-row"><span>显卡型号</span><b id="gpu-name"></b></div>
        <div class="device-row"><span>CUDA 版本</span><b id="gpu-cuda" title="训练环境中 PyTorch 使用的 CUDA 版本"></b></div>
        <div class="device-row"><span>显存占用</span><b id="gpu-memory"></b></div>
        <div class="device-row"><span>GPU 利用率</span><div class="gpu-usage"><b id="gpu-load"></b><progress id="gpu-meter" max="100" aria-label="GPU 利用率"></progress></div></div>
        <small>显存和利用率为整张显卡的实时数据，每 2 秒刷新。</small>
      </div>
    </section>
    <p class="panel-sub">1 轮可检查流程，50 轮用于正式训练。指标来自验证集。训练完成后可导出 best.pt 供检测使用。</p>
    <div id="train-note" role="status"></div><div id="train-records"></div></div>`;
  const form = container.querySelector('form');
  const button = form.querySelector('button');
  const note = container.querySelector('#train-note');
  const records = container.querySelector('#train-records');
  const status = container.querySelector('#device-status');
  const info = container.querySelector('#gpu-info');
  let deviceTimer, stopped = false;
  function showDevice(data) {
    const gpu = data.device === 'gpu';
    const label = gpu ? 'GPU 加速已启用' : data.device === 'cpu' ? '使用 CPU 训练' : '暂时无法读取训练设备';
    if (status.textContent !== label) status.textContent = label;
    status.className = gpu ? 'device-enabled' : '';
    info.hidden = !gpu;
    if (!gpu) return;
    const unavailable = '暂不可用';
    container.querySelector('#gpu-name').textContent = data.name || unavailable;
    container.querySelector('#gpu-cuda').textContent = data.cuda || unavailable;
    const total = data.totalMiB / 1024;
    const capacity = Math.abs(total - Math.round(total)) < 0.1 ? Math.round(total) : total.toFixed(2);
    container.querySelector('#gpu-memory').textContent = Number.isFinite(data.usedMiB) && total > 0
      ? (data.usedMiB / 1024).toFixed(2) + ' / ' + capacity + ' GB' : unavailable;
    const measured = Number.isFinite(data.utilization);
    container.querySelector('#gpu-load').textContent = measured ? data.utilization + '%' : unavailable;
    const meter = container.querySelector('#gpu-meter');
    meter.hidden = !measured;
    if (measured) meter.value = data.utilization;
  }
  async function refreshDevice() {
    if (stopped) return;
    let data = {};
    if (!document.hidden) {
      try { data = await api.get('/api/training/device'); } catch (error) { /* Retry independently of training. */ }
      if (stopped) return;
      showDevice(data);
    }
    if (container.isConnected) deviceTimer = setTimeout(refreshDevice, 2000);
  }
  const states = { STARTING:'正在准备数据和模型', RUNNING:'训练中', COMPLETED:'已完成', FAILED:'失败' };
  let timer, sending = false, serial = 0, busy = true;
  button.disabled = true;
  function el(tag, text) {
    const node = document.createElement(tag);
    node.textContent = text;
    return node;
  }
  const labels = {
    'train/box_loss': '定位损失',
    'metrics/precision(B)': '精确率',
    'metrics/recall(B)': '召回率',
    'metrics/mAP50(B)': 'mAP@0.5'
  };
  function addMetrics(record, title, metrics) {
    if (!metrics) return;
    const values = Object.keys(labels)
      .filter(key => Number.isFinite(metrics[key]))
      .map(key => labels[key] + ' ' + Number(metrics[key].toPrecision(8)));
    if (values.length) record.appendChild(el('p', title + '　' + values.join('　')));
  }
  function render(rows) {
    records.textContent = '';
    if (!rows.length) records.appendChild(el('p','还没有从本机桌面启动的训练。'));
    for (const run of rows) {
      const record = document.createElement('article');
      record.className = 'panel-body';
      record.appendChild(el('strong',new Date(run.started).toLocaleString() + ' · ' + states[run.state]));
      const method = /^cuda/i.test(run.device) ? 'GPU 加速' : /^cpu/i.test(run.device) ? 'CPU 训练' : '';
      record.appendChild(el('p','已完成 ' + (run.completed || 0) + ' / ' + run.epochs + ' 轮' +
        (method ? ' · ' + method : '')));
      if (run.state === 'RUNNING' && run.batches) {
        record.appendChild(el('div','第 ' + run.epoch + ' 轮，训练批次 ' + run.batch + ' / ' + run.batches));
        const bar = document.createElement('progress');
        bar.value = run.batch;
        bar.max = run.batches;
        record.appendChild(bar);
      }
      if (run.state === 'COMPLETED') {
        // A one-epoch legacy run has only one possible source for best.pt.
        const best = run.bestMetrics || (run.completed === 1 ? run.metrics : null);
        const epoch = run.bestEpoch || (run.completed === 1 ? 1 : null);
        const title = epoch ? '最佳权重（第 ' + epoch + ' 轮）' : '最佳权重';
        if (best && run.completed === 1) addMetrics(record, title, Object.assign({}, run.metrics, best));
        else if (best) addMetrics(record, title, best);
        else record.appendChild(el('p', '该记录缺少最佳权重的验证指标。'));
        if (run.completed !== 1) addMetrics(record, '末轮（第 ' + run.completed + ' 轮）', run.metrics);
      } else if (run.completed) {
        addMetrics(record, '第 ' + run.completed + ' 轮', run.metrics);
      }
      if (run.error) record.appendChild(el('p',run.error));
      record.appendChild(el('small', run.weights ? '最佳权重：' + run.weights : '训练记录目录：' + run.directory));
      records.appendChild(record);
    }
  }
  async function refresh() {
    clearTimeout(timer);
    const ticket = ++serial;
    try {
      const rows = await api.get('/api/training');
      if (ticket !== serial) return;
      render(rows);
      busy = rows.some(r => r.state === 'RUNNING' || r.state === 'STARTING');
      note.textContent = '';
    } catch (error) {
      if (ticket !== serial) return;
      busy = true;
      note.textContent = error.message;
    }
    button.disabled = busy || sending;
    if (busy && container.isConnected) timer = setTimeout(refresh, 2000);
  }
  form.onsubmit = async function (event) {
    event.preventDefault();
    if (busy || sending) return;
    sending = true;
    button.disabled = true;
    try {
      await api.post('/api/training',{epochs:Number(form.querySelector('input').value)});
    } catch (error) {
      ui.toast(error.message, true);
    } finally {
      sending = false;
      await refresh();
    }
  };
  window.addEventListener('pagehide', () => {
    stopped = true;
    ++serial;
    clearTimeout(timer);
    clearTimeout(deviceTimer);
  }, { once:true });
  refreshDevice();
  refresh();
};
