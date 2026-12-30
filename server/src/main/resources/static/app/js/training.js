window.mountTraining = function (container) {
  container.innerHTML = '<div class="panel-body"><form id="train-form" class="toolbar"><label class="field">训练轮数（1–80）<input id="train-epochs" type="number" min="1" max="80" step="1" value="50" required></label><button class="button primary" type="submit">开始训练</button></form><p class="panel-sub">1 轮可检查流程，50 轮用于正式训练。指标来自验证集。训练完成后可导出 best.pt 供检测使用。</p><div id="train-note" role="status"></div><div id="train-records"></div></div>';
  const form = container.querySelector('form');
  const button = form.querySelector('button');
  const note = container.querySelector('#train-note');
  const records = container.querySelector('#train-records');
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
      record.appendChild(el('p','已完成 ' + (run.completed || 0) + ' / ' + run.epochs + ' 轮' +
        (run.device ? ' · ' + run.device : '')));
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
  window.addEventListener('pagehide', () => { ++serial; clearTimeout(timer); }, { once:true });
  refresh();
};
