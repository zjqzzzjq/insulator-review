(function () {
  'use strict';
  const taskId = Number(new URLSearchParams(location.search).get('id'));
  if (document.body.dataset.page !== 'task-detail' || !Number.isSafeInteger(taskId) || taskId < 1) return;

  // app.js creates this panel after the session and task requests have finished.
  const shell = document.getElementById('app-shell');
  const observer = new MutationObserver(mount);
  observer.observe(shell, { childList: true, subtree: true });
  mount();

  function mount() {
    const summary = document.getElementById('task-summary');
    const panel = summary && summary.querySelector('.panel');
    if (!panel) return;
    observer.disconnect();
    const head = panel.querySelector('.panel-head');
    const subtitle = head.querySelector('.panel-sub');
    subtitle.textContent = '任务检测会处理未成功检测的图像；单图检测可重新发起一轮。';
    const toolbar = document.createElement('div');
    toolbar.className = 'box-actions';
    toolbar.innerHTML = '<button type="button" class="button" data-refresh>刷新状态</button>' +
      '<button type="button" class="button primary hide" data-batch hidden>检测本任务</button>';
    head.appendChild(toolbar);
    const note = document.createElement('div');
    note.className = 'panel-sub';
    note.setAttribute('role', 'status');
    head.firstElementChild.appendChild(note);
    const refreshButton = toolbar.querySelector('[data-refresh]');
    const batch = toolbar.querySelector('[data-batch]');
    let content = head.nextElementSibling;
    const labels = { PENDING:'排队中', RUNNING:'检测中', SUCCESS:'完成', FAILED:'失败', CANCELLED:'已取消' };
    function active(state) { return state === 'PENDING' || state === 'RUNNING'; }

    let user, taskDetail, timer, requestNumber = 0, posting = false, wasActive = false;
    let statuses = [];
    function writable() {
      return user && ['ADMIN', 'INSPECTOR'].includes(user.roleCode) &&
        taskDetail && ['OPEN', 'DETECTING', 'REVIEWING'].includes(taskDetail.task.taskState);
    }

    function tableCell(row, value) {
      const cell = row.insertCell();
      cell.textContent = (value === null || value === undefined) ? '—' : String(value);
      return cell;
    }
    function draw() {
      const images = new Map(taskDetail.images.map(image => [image.imageId, image]));
      const table = document.createElement('table');
      const row = table.createTHead().insertRow();
      ['图片', '拍摄时间', '天气', '质量', '轮次', '状态', '候选框', '复核', '操作'].forEach(title => {
        const cell = document.createElement('th');
        cell.textContent = title;
        row.appendChild(cell);
      });
      const body = table.createTBody();
      for (const item of statuses) {
        const image = images.get(item.imageId) || {};
        const row = body.insertRow();
        tableCell(row, '#' + item.imageId);
        tableCell(row, ui.date(image.capturedAt));
        tableCell(row, image.weatherCode);
        tableCell(row, image.qualityFlag);
        tableCell(row, item.runId);
        tableCell(row, [labels[item.runState] || '未检测', item.errorMsg].filter(Boolean).join(' · '));
        tableCell(row, item.runState === 'SUCCESS' ? item.candidateCnt : null);
        tableCell(row, image.currentRunId === item.runId && image.reviewed === 'Y' ? '已复核' : '—');
        const actions = tableCell(row, '');
        if (writable()) {
          const start = document.createElement('button');
          start.type = 'button';
          start.className = 'button small';
          start.textContent = item.runId ? '重新检测' : '检测';
          start.disabled = posting || active(item.runState);
          start.onclick = () => submit({ imageId: item.imageId });
          actions.appendChild(start);
        }
        if (item.runState === 'SUCCESS' && ['ADMIN', 'REVIEWER', 'INSPECTOR'].includes(user.roleCode)) {
          const link = document.createElement('a');
          link.className = 'button small';
          link.href = 'workbench.html?runId=' + encodeURIComponent(item.runId);
          const viewOnly = image.reviewed === 'Y' || taskDetail.task.taskState === 'ARCHIVED';
          link.textContent = viewOnly || user.roleCode === 'ADMIN' ? '查看画布' :
            user.roleCode === 'INSPECTOR' ? '查看与补框' : '复核';
          actions.appendChild(link);
        }
      }
      const next = document.createElement('div');
      next.className = statuses.length ? 'table-wrap' : 'empty-state';
      if (statuses.length) next.appendChild(table);
      else next.textContent = '该任务还没有图像。';
      content.replaceWith(next);
      content = next;
      batch.hidden = !writable();
      batch.classList.toggle('hide', batch.hidden);
      batch.disabled = posting || statuses.length === 0;
      const band = summary.querySelector('.summary-band');
      const description = band.querySelector('p');
      description.innerHTML = ui.escape(ui.date(taskDetail.task.plannedDate)) + '　' + ui.status(taskDetail.task.taskState);
      band.lastElementChild.textContent = '图片 ' + taskDetail.progress.imageCnt + '　待复核 ' + taskDetail.progress.pendingCnt;
    }
    async function refresh(metadata) {
      window.clearTimeout(timer);
      const ticket = ++requestNumber;
      try {
        const [session, result, details] = await Promise.all([
          user || api.get('/api/auth/me'),
          api.get('/api/detect/status?taskId=' + taskId),
          metadata || !taskDetail ? api.get('/api/task/' + taskId) : taskDetail
        ]);
        if (ticket !== requestNumber) return;
        const running = result.items.some(item => active(item.runState));
        const updated = wasActive && !running && !metadata ? await api.get('/api/task/' + taskId) : details;
        if (ticket !== requestNumber) return;
        user = session;
        taskDetail = updated;
        statuses = result.items;
        wasActive = running;
        draw();
        note.textContent = '';
        if (running) timer = window.setTimeout(() => refresh(false), 2500);
      } catch (error) {
        if (ticket !== requestNumber) return;
        note.textContent = error.message || '检测状态读取失败，请刷新重试。';
      }
    }
    async function submit(target) {
      if (posting || !writable()) return;
      posting = true;
      ++requestNumber;
      window.clearTimeout(timer);
      draw();
      try {
        const result = await api.post('/api/detect/start', target);
        const message = result.items ? (result.items.length ? '已提交 ' + result.items.length + ' 张图片。' : '没有待检测图片。') :
          '已提交检测轮次 #' + result.runId;
        ui.toast(message);
      } catch (error) {
        ui.toast(error.message || '检测提交失败', true);
      } finally {
        posting = false;
        draw();
        await refresh(true);
      }
    }
    batch.onclick = () => submit({ taskId });
    refreshButton.onclick = () => refresh(true);
    const uploaded = new MutationObserver(() => refresh(true));
    uploaded.observe(document.getElementById('upload-results'), { childList: true });
    window.addEventListener('pagehide', () => {
      ++requestNumber;
      window.clearTimeout(timer);
      uploaded.disconnect();
    }, { once: true });
    refresh(true);
  }
})();
