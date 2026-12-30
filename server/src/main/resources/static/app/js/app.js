(function () {
  var page = document.body.getAttribute('data-page');
  var titles = {
    home:['巡检总览','CONTROL ROOM / 线路资产','从线路、任务到复核记录，查看现场工作。'],
    lines:['线路台账','LINE REGISTER / 线路档案','维护巡检线路与站点信息。'],
    users:['用户与权限','ACCESS / 操作账号','管理巡检、复核与管理员账号。'],
    tasks:['巡检任务','FIELD WORK / 巡检安排','创建任务、登记图像并跟踪检测进展。'],
    'task-detail':['任务详情','WORK ORDER / 原始图像','检查图片、检测轮次与复核进度。'],
    'review-queue':['待复核队列','REVIEW DESK / 人工判读','按图片逐条核验整串绝缘子检测结果。'],
    workbench:['复核画布','IMAGE REVIEW / 原图坐标','对齐候选框，逐条记录修改与结论。'],
    query:['历史记录','ARCHIVE SEARCH / 联合筛选','按线路、日期、复核结果与天气检索。'],
    models:['模型训练与版本','模型训练','训练 YOLO26n 整串检测器，查看训练记录与部署版本。'],
    audit:['操作审计','操作留痕','查看谁在什么时间进行了什么操作，展开详情可查看复核结果和关联图片。']
    ,profile:['个人中心','PERSONAL SPACE / 账号与安全','管理你的个人资料、登录安全和工作动态。']
  };
  var nav=[['home','home.html','总览','⌂'],['lines','lines.html','线路台账','⌁'],['tasks','tasks.html','巡检任务','▤'],['review-queue','review-queue.html','复核队列','◎'],['query','query.html','历史查询','⌕'],['models','models.html','模型训练与版本','◇'],['users','users.html','用户管理','♙'],['audit','audit.html','操作审计','≋']];
  if (!page) {
    var login=document.getElementById('login-form');
    if(login)login.addEventListener('submit',async function(event){event.preventDefault();var values=new FormData(login);var note=document.getElementById('login-message');var username=String(values.get('username')||'').trim();note.textContent='正在验证账号…';try{await api.post('/api/auth/login',{username:username,password:values.get('password')});location.href='home.html';}catch(error){if(error.code===404){register.hidden=false;login.hidden=true;register.elements.username.value=username;document.getElementById('register-message').textContent='该账号尚未注册，请先完成普通巡检账号注册。';}else{note.textContent=error.message||'登录失败';}}});
    var register=document.getElementById('register-form');
    var showRegister=document.getElementById('show-register');
    var showLogin=document.getElementById('show-login');
    if(showRegister)showRegister.addEventListener('click',function(){login.hidden=true;register.hidden=false;document.getElementById('register-message').textContent='';});
    if(showLogin)showLogin.addEventListener('click',function(){register.hidden=true;login.hidden=false;document.getElementById('login-message').textContent='';});
    if(register)register.addEventListener('submit',async function(event){event.preventDefault();var values=new FormData(register);var note=document.getElementById('register-message');var password=String(values.get('password')||'');if(password!==String(values.get('confirmPassword')||'')){note.textContent='两次输入的密码不一致';return;}note.textContent='正在创建账号…';try{var created=await api.post('/api/auth/register',{username:values.get('username'),displayName:values.get('displayName'),password:password});login.elements.username.value=created.username;register.reset();register.hidden=true;login.hidden=false;document.getElementById('login-message').textContent='普通巡检账号已创建，请登录。';}catch(error){note.textContent=error.message||'注册失败';}});
    return;
  }
  var definition=titles[page]||titles.home;
  var shell=document.getElementById('app-shell');
  shell.innerHTML='<div class="shell"><aside class="rail"><a href="home.html" class="rail-brand"><span class="brand-mark">绎</span><span><strong>绝缘子巡检</strong><small>线路巡检与图像复核</small></span></a><div class="rail-cap">巡检工作</div><nav class="nav-list">'+nav.map(function(item){return '<a class="nav-link '+(item[0]===page?'active':'')+'" href="'+item[1]+'"><span class="nav-glyph">'+item[3]+'</span><span>'+item[2]+'</span></a>';}).join('')+'</nav><div class="rail-foot"><span class="live-dot"></span><span class="foot-copy">本机服务 · 操作结果可见连接状态</span></div></aside><div class="main"><header class="topbar"><div class="crumb">线路资产　/　<b>'+definition[0]+'</b></div><div class="top-actions"><a class="user-chip" id="user-chip" href="profile.html" title="打开个人中心"></a><button class="icon-btn" id="logout" title="退出登录" aria-label="退出登录">↗</button></div></header><main class="content" id="page-content"></main></div></div><div id="toast" class="toast" role="status" aria-live="polite"></div>';
  var content=document.getElementById('page-content');
  function heading(actions){return '<div class="page-heading"><div><span class="eyebrow">'+definition[1]+'</span><h1>'+definition[0]+'</h1><p>'+definition[2]+'</p></div><div class="heading-actions">'+(actions||'')+'</div></div>';}
  function panel(title,body,sub,action){return '<section class="panel"><div class="panel-head"><div><div class="panel-title">'+title+'</div>'+(sub?'<div class="panel-sub">'+sub+'</div>':'')+'</div>'+(action||'')+'</div>'+body+'</section>';}
  function table(headers,rows){return '<div class="table-wrap"><table><thead><tr>'+headers.map(function(h){return '<th>'+h+'</th>';}).join('')+'</tr></thead><tbody>'+rows+'</tbody></table></div>';}
  function text(value){return ui.escape(value===null||value===undefined?'—':value);}
  function enableModalDrag(wrap,form){
    var title=wrap.querySelector('h2');
    var x=0,y=0,startX,startY;
    function position(dx,dy){
      // The backdrop centers the form. Keep its edges inside the desktop window.
      var limitX=Math.max(0,(wrap.clientWidth-form.offsetWidth)/2-8);
      var limitY=Math.max(0,(wrap.clientHeight-form.offsetHeight)/2-8);
      x=Math.max(-limitX,Math.min(limitX,dx));
      y=Math.max(-limitY,Math.min(limitY,dy));
      form.style.transform='translate('+x+'px, '+y+'px)';
    }
    function move(event){
      position(event.clientX-startX,event.clientY-startY);
    }
    function stop(){
      document.removeEventListener('mousemove',move);
      document.removeEventListener('mouseup',stop);
      window.removeEventListener('blur',stop);
    }
    function resize(){stop();position(x,y);}
    title.addEventListener('mousedown',function(event){
      if(event.button!==0)return;
      event.preventDefault();
      startX=event.clientX-x;
      startY=event.clientY-y;
      document.addEventListener('mousemove',move);
      document.addEventListener('mouseup',stop);
      window.addEventListener('blur',stop);
      window.addEventListener('resize',resize);
    });
    return function(){stop();window.removeEventListener('resize',resize);};
  }
  function modal(title,body,onSave,options){
    var wrap=document.createElement('div');
    var draggable=options&&options.draggable;
    wrap.className='modal-backdrop';
    var handle=draggable?' class="modal-handle" title="按住标题拖动窗口"':'';
    var withdrawing=options&&options.withdraw;
    var submitLabel=options&&options.submitLabel||'保存';
    var actions='<button type="button" class="button primary" data-close>关闭</button>';
    if(onSave){
      actions='<button type="button" class="button" data-close>取消</button>'+
        (withdrawing?'<button type="submit" class="button danger">确认注销</button>':'<button type="submit" class="button primary">'+text(submitLabel)+'</button>');
    }
    wrap.innerHTML='<form class="modal" role="dialog" aria-modal="true" aria-labelledby="modal-title"><h2'+handle+' id="modal-title">'+title+'</h2>'+body+
      '<div class="modal-actions">'+actions+'</div></form>';
    document.body.appendChild(wrap);
    var form=wrap.querySelector('form');
    var releaseDrag=draggable&&enableModalDrag(wrap,form);
    var busy=false;
    function close(){
      if(busy)return;
      if(releaseDrag)releaseDrag();
      wrap.remove();
      if(options&&options.trigger)options.trigger.focus();
    }
    wrap.querySelector('[data-close]').onclick=close;
    wrap.addEventListener(draggable?'mousedown':'click',function(e){if(e.target===wrap)close();});
    if(onSave)wrap.addEventListener('keydown',function(e){if(e.key==='Escape')close();});
    if(!onSave){
      wrap.addEventListener('keydown',function(e){
        if(e.key==='Escape')close();
        if(e.key==='Tab')e.preventDefault();
      });
      wrap.querySelector('[data-close]').focus();
      return form;
    }
    form.addEventListener('submit',async function(e){
      e.preventDefault();
      if(busy)return;
      var submit=e.currentTarget.querySelector('[type=submit]');
      busy=submit.disabled=true;
      try{await onSave(Object.fromEntries(new FormData(e.currentTarget)));busy=false;close();}
      catch(error){
        busy=submit.disabled=false;
        var message=form.querySelector('[data-modal-error]');
        if(message)message.textContent=error.message;
        else ui.toast(error.message,true);
      }
    });
    wrap.querySelector(withdrawing?'[data-close]':'input').focus();
    return form;
  }
  async function renderHome(){content.innerHTML=heading('<a class="button primary" href="tasks.html">＋ 创建巡检任务</a>')+'<div class="grid stats" id="stats"></div><div class="grid dashboard-grid"><div>'+panel('最近任务','<div id="recent"></div>',null,'<a class="button small" href="tasks.html">全部任务 ↗</a>')+'</div><div>'+panel('当前复核队列','<div class="panel-body" id="queue">读取中…</div>')+'</div></div>';try{var s=await api.get('/api/home/summary');var tasks=await api.get('/api/task/list?page=1&size=6');var stats=[['巡检任务',s.tasks],['已导入图片',s.images],['待人工复核',s.pending],['已归档任务',s.completed]];document.getElementById('stats').innerHTML=stats.map(function(x){return '<article class="panel stat"><label>'+x[0]+'</label><strong>'+x[1]+'</strong><small>本机 Oracle 业务数据</small></article>';}).join('');document.getElementById('recent').innerHTML=tasks.list.length?table(['任务编号','线路','计划日期','状态','图片','完成率',''],tasks.list.map(function(r){return '<tr><td>'+text(r.taskCode)+'</td><td>'+text(r.lineName)+'</td><td>'+ui.date(r.plannedDate)+'</td><td>'+ui.status(r.displayState||r.taskState)+'</td><td>'+text(r.imageCnt)+'</td><td>'+Math.round(Number(r.completionRate||0)*100)+'%</td><td><a class="button small" href="task-detail.html?id='+encodeURIComponent(r.taskId)+'">查看</a></td></tr>';}).join('')):ui.empty('没有巡检任务。先创建一条任务。');}catch(e){ui.toast(e.message,true);}try{var q=await api.get('/api/review/queue?page=1&size=1');document.getElementById('queue').innerHTML='<div class="summary-band"><div><strong>'+q.total+' 张图片等待复核</strong><p>零候选图片也会进入复核队列。</p></div><a class="button small" href="review-queue.html">查看队列</a></div>';}catch(e){document.getElementById('queue').innerHTML='<div class="callout info">当前账号无法查看复核队列。</div>';}}
  async function renderLines(){content.innerHTML=heading('<button class="button primary" id="new-line">＋ 新增线路</button>')+panel('线路名册','<div class="toolbar"><input class="search-input" id="search" placeholder="搜索编号、名称或站点"></div><div id="rows"></div>','线路和站点信息');async function draw(){try{var rows=await api.get('/api/line/list?page=1&size=100&keyword='+encodeURIComponent(document.getElementById('search').value));document.getElementById('rows').innerHTML=rows.list.length?table(['线路编号','线路名称','电压等级','起点','终点','状态','操作'],rows.list.map(function(r){return '<tr><td>'+text(r.lineCode)+'</td><td>'+text(r.lineName)+'</td><td>'+text(r.voltageLevel)+'</td><td>'+text(r.startStation)+'</td><td>'+text(r.endStation)+'</td><td>'+ui.status(r.status)+'</td><td><button class="button small" data-id="'+r.lineId+'" data-state="'+text(r.status)+'">'+(r.status==='ACTIVE'?'停用':'启用')+'</button></td></tr>';}).join('')):ui.empty('没有匹配线路。');}catch(e){ui.toast(e.message,true);}}document.getElementById('search').oninput=draw;
    var addButton=document.getElementById('new-line');
    addButton.onclick=async function(){
      addButton.disabled=true;
      var code='';
      try{code=await api.get('/api/line/next-code');}
      catch(error){ui.toast('无法获取建议编号，请手动填写。',true);}
      finally{addButton.disabled=false;}
      var form=modal('新增线路','<div class="field-grid line-fields">'+
        '<label class="field"><span>线路编号 <b>*</b></span><input name="lineCode" value="'+ui.escape(code)+'" required maxlength="32" pattern=".*\\S.*">'+
          '<span class="line-error" role="alert">请填写线路编号</span></label>'+
        '<label class="field"><span>线路名称 <b>*</b></span><input name="lineName" required maxlength="128" pattern=".*\\S.*">'+
          '<span class="line-error" role="alert">请填写线路名称</span></label>'+
        '<label class="field"><span>电压等级 <b>*</b></span><input name="voltageLevel" required maxlength="16" pattern=".*\\S.*" placeholder="例如 220kV">'+
          '<span class="line-error" role="alert">请填写电压等级</span></label>'+
        '<label class="field">起点站<input name="startStation" maxlength="64"></label>'+
        '<label class="field">终点站<input name="endStation" maxlength="64"></label></div>',async function(b){
          await api.post('/api/line/save',b);
          ui.toast('线路已保存');
          draw();
        },{draggable:true});
      form.addEventListener('invalid',function(event){
        event.preventDefault();
        form.classList.add('show-errors');
        form.querySelector('input:invalid').focus();
      },true);
    };
    document.getElementById('rows').onclick=async function(e){var b=e.target.closest('[data-id]');if(!b)return;try{await api.post('/api/line/toggle',{lineId:Number(b.dataset.id),status:b.dataset.state==='ACTIVE'?'DISABLED':'ACTIVE'});draw();}catch(err){ui.toast(err.message,true);}};await draw();}
  async function renderUsers(current,container){
    var listPanel=panel('用户列表','<div class="toolbar"><div class="toolbar-start"><input class="search-input" id="user-search" placeholder="搜索账号或姓名"></div>'+
      '<span class="fineprint" id="user-count"></span></div><div id="rows"></div><div class="pagination" id="user-pagination"></div>',
      '点击账号查看个人信息。管理员账户受保护，不能停用或注销。');
    if(container)container.innerHTML=listPanel;
    else content.innerHTML=heading('<button class="button primary" id="new-user">＋ 新增账号</button>')+listPanel;
    var pageNumber=1,pageSize=20,users=[];
    function showUser(user,trigger){
      var lastLogin=user.lastLoginAt?ui.date(user.lastLoginAt):user.status==='WITHDRAWN'?'—':'从未登录';
      var details=[
        ['用户编号',text(user.userId)],['登录账号',text(user.username)],
        ['显示姓名',text(user.displayName)],['角色',text(ui.role(user.roleCode))],
        ['账号状态',ui.status(user.status)],['注册时间',text(ui.date(user.createdAt))],
        ['上次登录',text(lastLogin)]
      ];
      var body='<dl class="account-details">'+details.map(function(item){
        return '<div><dt>'+item[0]+'</dt><dd>'+item[1]+'</dd></div>';
      }).join('')+'</dl>';
      modal('个人信息',body,null,{draggable:true,trigger:trigger});
    }
    function protectedUser(row){return row.roleCode==='ADMIN'||row.userId===current.userId;}
    function canReset(row){
      return !container && current.roleCode==='ADMIN' && row.userId!==current.userId &&
        row.status!=='WITHDRAWN' && (row.roleCode==='INSPECTOR'||row.roleCode==='REVIEWER');
    }
    function resetPassword(row,trigger){
      var defaultPassword='12345678';
      var note=row.status==='ACTIVE'?'请在核实用户身份后重置，并提醒用户登录后在个人中心修改密码。':
        '该账号目前'+(row.status==='LOCKED'?'已锁定':'已停用')+'，重置密码不会自动启用账号。';
      modal('重置密码','<p><strong>'+text(row.username)+'</strong>　'+text(row.displayName)+' · '+text(ui.role(row.roleCode))+'</p>'+
        '<div class="callout info">'+note+'</div>'+
        '<label class="field">新密码<input type="password" name="newPassword" value="'+defaultPassword+'" autocomplete="new-password" minlength="8" required placeholder="至少 8 位"></label>'+
        '<label class="field">确认新密码<input type="password" name="confirmPassword" value="'+defaultPassword+'" autocomplete="new-password" minlength="8" required placeholder="再次输入新密码"></label>'+
        '<div class="reset-error" data-modal-error role="alert"></div>',async function(values){
          var password=values.newPassword||'';
          if(!password.trim()||Array.from(password).length<8)throw new Error('新密码至少需要 8 位，不能全为空格');
          if(password!==values.confirmPassword)throw new Error('两次输入的新密码不一致，请重新确认');
          await api.post('/api/user/reset-password',{userId:row.userId,newPassword:password});
          ui.toast('账号 '+row.username+' 的密码已重置');
        },{trigger:trigger,draggable:true,submitLabel:'确认重置'});
    }
    function accountActions(row){
      if(row.status==='WITHDRAWN')return '<span class="fineprint">资料留档</span>';
      if(protectedUser(row))return '<span class="fineprint">'+(row.userId===current.userId?'当前账户':'管理员账户')+'</span>';
      var reset=canReset(row)?'<button class="button small" data-reset="'+row.userId+'" aria-haspopup="dialog">重置密码</button>':'';
      return '<div class="account-actions">'+reset+'<button class="button small" data-id="'+row.userId+'" data-state="'+text(row.status)+'">'+
        (row.status==='ACTIVE'?'停用':'启用')+'</button><button class="button small danger" data-withdraw="'+row.userId+'">注销</button></div>';
    }
    async function draw(){try{
      var keyword=document.getElementById('user-search').value.trim();
      var d=await api.get('/api/user/list?page='+pageNumber+'&size='+pageSize+'&keyword='+encodeURIComponent(keyword));
      var totalPages=Math.max(1,Math.ceil(d.total/d.size));
      if(pageNumber>totalPages){pageNumber=totalPages;return draw();}
      document.getElementById('user-count').textContent='\u5171 '+d.total+' \u4e2a\u8d26\u53f7';
      users=d.list;
      document.getElementById('rows').innerHTML=users.length?table(['账号','姓名','角色','状态','注册时间','上次登录','操作'],users.map(function(r){
        var action=accountActions(r);
        var account='<button type="button" class="text-button account-link" data-profile="'+text(r.userId)+'" aria-haspopup="dialog" title="查看个人信息">'+text(r.username)+'</button>';
        return '<tr><td>'+account+'</td><td>'+text(r.displayName)+'</td><td>'+ui.role(r.roleCode)+'</td><td>'+ui.status(r.status)+'</td><td>'+ui.date(r.createdAt)+'</td><td>'+ui.date(r.lastLoginAt)+'</td><td>'+action+'</td></tr>';
      }).join('')):ui.empty('没有匹配的用户账号。');
      document.getElementById('user-pagination').innerHTML='<button class="button small" id="user-prev" '+(pageNumber<=1?'disabled':'')+'>\u4e0a\u4e00\u9875</button><span>\u7b2c '+pageNumber+' / '+totalPages+' \u9875</span><button class="button small" id="user-next" '+(pageNumber>=totalPages?'disabled':'')+'>\u4e0b\u4e00\u9875</button>';
      document.getElementById('user-prev').onclick=function(){if(pageNumber>1){pageNumber--;draw();}};
      document.getElementById('user-next').onclick=function(){if(pageNumber<totalPages){pageNumber++;draw();}};
    }catch(e){ui.toast(e.message,true);}}
    document.getElementById('user-search').oninput=function(){pageNumber=1;draw();};
    if(!container)document.getElementById('new-user').onclick=function(){
      var roles=['INSPECTOR','REVIEWER','ADMIN'].map(function(code){
        return '<option value="'+code+'">'+ui.role(code)+'</option>';
      }).join('');
      modal('\u65b0\u589e\u8d26\u53f7','<div class="field-grid"><label class="field">\u767b\u5f55\u8d26\u53f7<input name="username" required></label><label class="field">\u663e\u793a\u59d3\u540d<input name="displayName" required></label><label class="field">\u89d2\u8272<select name="roleCode">'+roles+'</select></label><label class="field">\u521d\u59cb\u5bc6\u7801<input type="password" name="password" minlength="8" required></label></div>',async function(b){b.status='ACTIVE';await api.post('/api/user/save',b);draw();});
    };
    document.getElementById('rows').onclick=async function(e){
      var trigger=e.target.closest('[data-profile]');
      if(trigger){
        var user=users.find(function(row){return String(row.userId)===trigger.dataset.profile;});
        if(user)showUser(user,trigger);
        return;
      }
      var reset=e.target.closest('[data-reset]');
      if(reset){
        var account=users.find(function(row){return String(row.userId)===reset.dataset.reset;});
        if(account&&canReset(account))resetPassword(account,reset);
        return;
      }
      var withdraw=e.target.closest('[data-withdraw]');
      if(withdraw){
        var target=users.find(function(row){return String(row.userId)===withdraw.dataset.withdraw;});
        if(!target||protectedUser(target)||target.status==='WITHDRAWN')return;
        modal('确定要注销此账户吗？','<p>登录账号　<strong>'+text(target.username)+'</strong></p>'+
          '<p>姓名　'+text(target.displayName)+'　·　'+text(ui.role(target.roleCode))+'</p>'+
          '<div class="callout">注销后该账户将无法登录或重新启用。巡检任务、图片、复核和操作记录将保留。</div>',
          async function(){
            await api.post('/api/user/withdraw',{userId:target.userId});
            ui.toast('账户 '+target.username+' 已注销');
            await draw();
          },{withdraw:true,trigger:withdraw});
        return;
      }
      var b=e.target.closest('[data-id]');
      if(!b)return;
      try{await api.post('/api/user/toggle',{userId:Number(b.dataset.id),status:b.dataset.state==='ACTIVE'?'DISABLED':'ACTIVE'});draw();}
      catch(err){ui.toast(err.message,true);}
    };
    await draw();
  }
  function localToday(){
    var today=new Date();
    return [today.getFullYear(),String(today.getMonth()+1).padStart(2,'0'),String(today.getDate()).padStart(2,'0')].join('-');
  }
  async function renderTasks(){content.innerHTML=heading('<button class="button primary" id="new-task">＋ 新建任务</button>')+panel('巡检任务','<div class="toolbar"><span class="fineprint">选择任务可查看图像与复核进度。</span><select class="search-input" id="state"><option value="">全部状态</option><option value="DRAFT">草稿</option><option value="OPEN">待巡检</option><option value="DETECTING">检测中</option><option value="REVIEWING">待复核</option><option value="REVIEWED">已复核</option><option value="ARCHIVED">已归档</option></select></div><div id="rows"></div>','任务按线路和计划日期排序');async function draw(){try{var state=document.getElementById('state').value;var d=await api.get('/api/task/list?page=1&size=100'+(state?'&state='+state:''));document.getElementById('rows').innerHTML=d.list.length?table(['任务编号','线路','计划日期','状态','图片','已检测','已复核','完成率',''],d.list.map(function(r){return '<tr><td>'+text(r.taskCode)+'</td><td>'+text(r.lineName)+'</td><td>'+ui.date(r.plannedDate)+'</td><td>'+ui.status(r.displayState||r.taskState)+'</td><td>'+text(r.imageCnt)+'</td><td>'+text(r.detectedCnt)+'</td><td>'+text(r.reviewedCnt)+'</td><td>'+Math.round(Number(r.completionRate||0)*100)+'%</td><td><a class="button small" href="task-detail.html?id='+encodeURIComponent(r.taskId)+'">查看</a></td></tr>';}).join('')):ui.empty('没有符合条件的任务。');}catch(e){ui.toast(e.message,true);}}document.getElementById('state').onchange=draw;document.getElementById('new-task').onclick=async function(){try{var d=await api.get('/api/line/list?page=1&size=100&status=ACTIVE');var opts=d.list.map(function(r){return '<option value="'+r.lineId+'">'+ui.escape(r.lineName)+' · '+ui.escape(r.lineCode)+'</option>';}).join('');if(!opts){ui.toast('请先建立一条启用线路',true);return;}modal('新建巡检任务','<div class="field-grid"><label class="field">线路<select name="lineId">'+opts+'</select></label><label class="field">计划日期<input type="date" name="plannedDate" value="'+localToday()+'"></label><label class="field">任务类型<select name="taskType"><option>ROUTINE</option><option>SPECIAL</option><option>FAULT</option></select></label></div>',async function(b){await api.post('/api/task/create',b);draw();},{draggable:true});}catch(e){ui.toast(e.message,true);}};await draw();}
  async function renderTaskDetail(){var id=new URLSearchParams(location.search).get('id');if(!id){content.innerHTML=heading()+ui.empty('任务编号缺失');return;}content.innerHTML=heading('<button class="button" id="open-task">开始巡检</button><button class="button" id="archive-task">归档任务</button>')+'<div id="task-summary"></div>'+panel('导入现场图片','<div class="panel-body"><div class="field-grid"><label class="field">巡检天气<select id="weather"><option>UNKNOWN</option><option>CLEAR</option><option>CLOUDY</option><option>FOG</option><option>RAIN</option><option>SNOW</option></select></label><label class="field span-all">选择 JPG 或 PNG 图片<input id="upload-files" type="file" accept="image/jpeg,image/png" multiple></label></div><div class="box-actions"><button class="button" id="bridge-pick">桌面选择文件</button><button class="button primary" id="upload">上传所选图片</button></div><div id="upload-results"></div></div>','单张最大 20 MB；每个文件独立报告结果');try{var data=await api.get('/api/task/'+encodeURIComponent(id));var task=data.task;var lineName=task.lineName||data.progress.lineName;content.querySelector('.eyebrow').textContent='WORK ORDER / '+ui.escape(task.taskCode);document.getElementById('task-summary').innerHTML='<div class="summary-band"><div><strong>'+text(task.taskCode)+' · '+text(lineName)+'</strong><p>'+ui.date(task.plannedDate)+'　'+ui.status(data.progress.displayState||task.taskState)+'</p></div><div>图片 '+text(data.progress.imageCnt)+'　待复核 '+text(data.progress.pendingCnt)+'</div></div>'+panel('任务图像与检测轮次',data.images.length?table(['图片','拍摄时间','天气','质量','轮次','状态','复核',''],data.images.map(function(r){return '<tr><td>#'+text(r.imageId)+'</td><td>'+ui.date(r.capturedAt)+'</td><td>'+text(r.weatherCode)+'</td><td>'+text(r.qualityFlag)+'</td><td>'+text(r.currentRunId)+'</td><td>'+ui.status(r.runState)+'</td><td>'+text(r.reviewed)+'</td><td>'+(r.currentRunId?'<a class="button small" href="workbench.html?runId='+encodeURIComponent(r.currentRunId)+'">查看画布</a>':'—')+'</td></tr>';}).join('')):ui.empty('该任务还没有图像。'),'现有检测启动与状态接口由视觉模块接入');document.getElementById('open-task').disabled=task.taskState!=='DRAFT';document.getElementById('open-task').onclick=async function(){try{await api.post('/api/task/'+id+'/open',{});location.reload();}catch(e){ui.toast(e.message,true);}};document.getElementById('archive-task').disabled=task.taskState==='ARCHIVED';document.getElementById('archive-task').onclick=async function(){try{await api.post('/api/task/'+id+'/archive',{});location.reload();}catch(e){ui.toast(e.message,true);}};}catch(e){document.getElementById('task-summary').innerHTML='<div class="callout">'+ui.escape(e.message)+'</div>';}
  var desktopTickets=[], selecting=false;
  var pickButton=document.getElementById('bridge-pick');
  var pasteButton;
  var uploadButton=document.getElementById('upload');
  var input=document.getElementById('upload-files');
  function setSelecting(value){
    selecting=value;
    pickButton.disabled=!!value;
    uploadButton.disabled=!!value;
    if(pasteButton)pasteButton.disabled=!!value;
  }
  function updateSelectionLabel(){
    pickButton.textContent=desktopTickets.length?'已选 '+desktopTickets.length+' 张 · 重新选择':'桌面选择文件';
  }
  window.insulatorImagesSelected=function(selection,problem){
    if(!selecting)return;
    var wasPaste=selecting==='clipboard';
    setSelecting(false);
    if(problem){ui.toast(problem,true);return;}
    try{
      var picked=JSON.parse(selection);
      if(!Array.isArray(picked))throw new Error('选图结果无效');
      if(picked.length){
        desktopTickets=picked;
        input.value='';
        updateSelectionLabel();
        ui.toast(picked.length+' 张图片已选择，请点击「上传所选图片」。');
      }else if(wasPaste){ui.toast('剪贴板中没有可用图片文件。请将截图先保存为文件，再从资源管理器复制 JPG 或 PNG，每张不超过 20 MB。',true);}
    }catch(error){ui.toast('没有可用的桌面选图结果',true);}
  };
  function chooseDesktopImages(source){
    if(selecting)return;
    setSelecting(source);
    try{
      var accepted=source==='clipboard'?window.insulatorBridge.pasteImagesAsync():window.insulatorBridge.chooseImagesAsync();
      if(accepted)return;
    }catch(error){}
    setSelecting(false);
    ui.toast('桌面选择器暂时不可用，请稍后重试。',true);
  }
  pickButton.onclick=function(){
    if(window.insulatorBridge)chooseDesktopImages('chooser');
    else input.click();
  };
  input.addEventListener('click',function(event){
    if(window.insulatorBridge){
      event.preventDefault();
      chooseDesktopImages('chooser');
    }
  });
  input.addEventListener('change',function(){
    if(input.files.length){desktopTickets=[];updateSelectionLabel();}
  });
  function addClipboardButton(){
    if(!window.insulatorBridge||pasteButton)return;
    pasteButton=document.createElement('button');
    pasteButton.type='button';
    pasteButton.id='bridge-paste';
    pasteButton.className='button';
    pasteButton.textContent='粘贴已复制的图片文件';
    pasteButton.onclick=function(){chooseDesktopImages('clipboard');};
    uploadButton.parentNode.insertBefore(pasteButton,uploadButton);
    var hint=document.createElement('p');
    hint.className='fineprint';
    hint.textContent='在 Windows 资源管理器选中 JPG 或 PNG 文件，按 Ctrl+C，然后在这里粘贴并点击「上传所选图片」。';
    uploadButton.parentNode.insertAdjacentElement('afterend',hint);
  }
  addClipboardButton();
  if(!pasteButton){
    if(document.readyState==='complete')setTimeout(addClipboardButton,0);
    else window.addEventListener('load',function(){setTimeout(addClipboardButton,0);},{once:true});
  }
  window.addEventListener('pagehide',function(){setSelecting(false);});
  document.getElementById('upload').onclick=async function(){var files=document.getElementById('upload-files').files;try{var rows;if(desktopTickets.length){var tokens=desktopTickets.map(function(file){return file.token;});await api.post('/api/upload/claim',{tickets:tokens});rows=await api.post('/api/upload-by-path',{taskId:Number(id),tickets:tokens,weatherCode:document.getElementById('weather').value});desktopTickets=[];updateSelectionLabel();}else{if(!files.length){ui.toast('先选择现场图片',true);return;}var form=new FormData();form.append('taskId',id);form.append('weatherCode',document.getElementById('weather').value);Array.prototype.forEach.call(files,function(file){form.append('files',file,file.name);});rows=await api.upload('/api/upload',form);}document.getElementById('upload-results').innerHTML='<div class="panel-body">'+rows.map(function(r){return '<div>'+ui.escape(r.fileName)+'　'+(r.ok?'<span class="pill">已保存，图片 #'+r.imageId+'</span>':'<span class="pill off">'+ui.escape(r.error)+'</span>')+'</div>';}).join('')+'</div>';ui.toast('上传结果已返回');}catch(e){ui.toast(e.message,true);}};}
  async function renderQueue(user){content.innerHTML=heading() +panel('当前成功轮次','<div class="panel-body" id="rows">读取中…</div>','零候选图片也会进入队列');try{var d=await api.get('/api/review/queue?page=1&size=100');document.getElementById('rows').innerHTML=d.list.length?'<div class="queue-list">'+d.list.map(function(r){return '<article class="queue-item"><img class="queue-thumb" src="/api/image/'+encodeURIComponent(r.imageId)+'/thumb" alt="现场图片"><div><strong>'+ui.escape(r.lineName)+' · 图片 #'+ui.escape(r.imageId)+'</strong><small>'+ui.date(r.capturedAt)+' · '+ui.escape(r.weatherCode)+' · 候选框 '+ui.escape(r.candidateCnt)+'</small></div><a class="button primary small" href="workbench.html?runId='+encodeURIComponent(r.runId)+'">'+(user.roleCode==='INSPECTOR'?'查看与补框':'开始复核')+'</a></article>';}).join('')+'</div>':ui.empty('队列为空。检测成功后，未复核图像会出现在这里。');}catch(e){document.getElementById('rows').innerHTML='<div class="callout">'+ui.escape(e.message)+'</div>';}}
  async function renderModels() {
    content.innerHTML=heading('<button class="button primary" id="new-model">＋ 登记模型</button>')+
      panel('YOLO26n 模型训练','<div id="train-panel"></div>','CPLID · 单类整串检测')+
      panel('真实权重版本','<div id="rows"></div>','<span id="model-mode"></span>');
    window.mountTraining(document.getElementById('train-panel'));
    const rows=document.getElementById('rows');
    const register=document.getElementById('new-model');
    let switching=false;
    let engine;
    if(window.insulatorBridge) {
      try { engine=JSON.parse(window.insulatorBridge.appInfo()).engine; }
      catch(error) { engine=null; }
    }
    const modes={
      onnx:'当前使用 ONNX 推理。启用时校验权重，新发起的检测使用已启用版本。',
      offline:'当前为离线演示模式，检测读取离线结果。要使用模型推理，请以 ONNX 模式启动。'
    };
    document.getElementById('model-mode').textContent=modes[engine] ||
      '检测模式由启动配置决定。ONNX 模式下，新发起的检测使用已启用版本。';

    async function draw() {
      const versions=await api.get('/api/model/list');
      rows.innerHTML=versions.length ? table(['模型','版本','输入','权重 SHA-256','mAP@0.5','状态',''],versions.map(function(r) {
        const active=r.isActive==='Y';
        return '<tr><td>'+text(r.modelCode)+'</td><td>'+text(r.modelVersion)+'</td><td>'+text(r.inputSize)+
          '</td><td><code>'+ui.escape(String(r.weightSha256||'').slice(0,16))+'…</code></td><td>'+text(r.map50)+
          '</td><td>'+ui.status(active?'ACTIVE':'DISABLED')+'</td><td><button class="button small" data-model="'+
          text(r.modelId)+'" data-active="'+(active?'Y':'N')+'">'+(active?'停用':'启用')+'</button></td></tr>';
      }).join('')) : ui.empty('没有登记的模型。');
      return versions;
    }
    register.onclick=function() {
      modal('登记真实 ONNX 权重','<div class="field-grid">'+
        '<label class="field">模型编号<input name="modelCode" required></label>'+
        '<label class="field">版本<input name="modelVersion" required></label>'+
        '<label class="field">输入尺寸<input name="inputSize" type="number" value="1280"></label>'+
        '<label class="field span-all">文件 SHA-256<input name="weightSha256" minlength="64" maxlength="64" required></label>'+
        '</div>',async function(model) {
        model.modelKind='DET';
        model.isActive='N';
        model.map50=null;
        await api.post('/api/model/save',model);
        try { await draw(); }
        catch(error) { ui.toast('已登记，请刷新列表。'+error.message,true); }
      });
    };
    rows.onclick=async function(event) {
      const button=event.target.closest('[data-model]');
      if(!button || switching) return;
      const modelId=Number(button.dataset.model);
      const isActive=button.dataset.active==='Y'?'N':'Y';
      const action=isActive==='Y'?'启用':'停用';
      switching=true;
      register.disabled=true;
      rows.querySelectorAll('[data-model]').forEach(item=>item.disabled=true);
      button.textContent=action+'中…';
      let posted=false;
      try {
        await api.post('/api/model/toggle',{modelId,isActive});
        posted=true;
        const versions=await draw();
        const selected=versions.find(item=>Number(item.modelId)===modelId);
        if(!selected || selected.isActive!==isActive) {
          ui.toast('模型状态已变化，请核对最新列表。',true);
          return;
        }
        ui.toast('已'+action+'版本 '+selected.modelVersion);
      } catch(error) {
        ui.toast((posted?'状态刷新失败，请重新打开模型页。':action+'失败。')+error.message,true);
      } finally {
        switching=false;
        register.disabled=false;
        button.textContent=action;
        rows.querySelectorAll('[data-model]').forEach(item=>item.disabled=false);
      }
    };
    try { await draw(); }
    catch(error) { ui.toast(error.message,true); }
  }
  async function renderAudit(){
    content.innerHTML=heading()+panel('操作记录',
      '<div class="panel-body audit-filters"><label class="field">操作类型<select id="audit-event"><option value="">全部操作</option><option value="REVIEW_SUBMIT">提交图片复核</option><option value="TASK_ARCHIVE">归档巡检任务</option><option value="USER_PASSWORD_RESET">重置用户密码</option><option value="USER_WITHDRAW">注销用户账号</option></select></label><label class="field">开始日期<input type="date" id="audit-from"></label><label class="field">结束日期<input type="date" id="audit-to"></label><button class="button primary" id="audit-search">查询</button><button class="button" id="audit-reset">重置筛选</button></div><div id="rows"></div><div class="audit-pager"><button class="button small" id="audit-prev">上一页</button><span id="audit-pagination" aria-live="polite"></span><button class="button small" id="audit-next">下一页</button></div>',
      '按时间从新到旧排列，日期筛选包含所选当天。仅记录已接入审计的业务操作。');
    var currentPage=1, busy=false, activeFilters={event:'',from:'',to:''};
    async function loadPage(nextPage){
      if(busy)return;
      busy=true;
      document.getElementById('audit-search').disabled=true;
      document.getElementById('audit-prev').disabled=true;
      document.getElementById('audit-next').disabled=true;
      document.getElementById('rows').innerHTML='<div class="panel-body" role="status">正在读取操作记录…</div>';
      try{
        var url='/api/audit/list?page='+nextPage+'&size=20';
        if(activeFilters.event)url+='&eventType='+encodeURIComponent(activeFilters.event);
        if(activeFilters.from)url+='&fromDate='+encodeURIComponent(activeFilters.from);
        if(activeFilters.to)url+='&toDate='+encodeURIComponent(activeFilters.to);
        var d=await api.get(url);
        currentPage=d.page||nextPage;
        var pages=Math.max(1,Math.ceil((d.total||0)/(d.size||20)));
        document.getElementById('rows').innerHTML=d.list.length?table(['操作时间','操作人','操作内容','操作对象','详情'],d.list.map(function(r){
          var fields=(r.fields||[]).map(function(f){return '<div><dt>'+text(f.label)+'</dt><dd>'+text(f.value)+'</dd></div>';}).join('');
          var links='';
          if(/^workbench\.html\?runId=\d+$/.test(r.canvasUrl||''))links+='<a class="button primary small" href="'+ui.escape(r.canvasUrl)+'">查看图片与复核画布</a>';
          if(/^task-detail\.html\?id=\d+$/.test(r.taskUrl||''))links+='<a class="button small" href="'+ui.escape(r.taskUrl)+'">查看所属任务</a>';
          return '<tr><td class="audit-time">'+text(ui.date(r.occurredAt))+'</td><td>'+text(r.actorLabel)+'</td><td><span class="pill">'+text(r.eventLabel)+'</span></td><td>'+text(r.targetLabel)+'<small class="audit-type">'+text(r.targetTypeLabel)+'</small></td><td><details class="audit-details"><summary>查看详情</summary><div class="audit-detail-body"><p>'+text(r.summary)+'</p><dl>'+fields+'</dl><div class="box-actions">'+links+'</div></div></details></td></tr>';
        }).join('')):ui.empty('没有符合条件的操作记录。');
        document.getElementById('audit-pagination').innerHTML='共 '+Number(d.total||0)+' 条 · 第 '+currentPage+' / '+pages+' 页';
        document.getElementById('audit-prev').disabled=currentPage<=1;
        document.getElementById('audit-next').disabled=currentPage>=pages;
      }catch(e){
        document.getElementById('rows').innerHTML='<div class="callout">'+ui.escape(e.message||'读取失败，请重新查询')+'</div>';
        document.getElementById('audit-pagination').innerHTML='读取失败，请重新查询';
      }finally{busy=false;document.getElementById('audit-search').disabled=false;}
    }
    document.getElementById('audit-prev').onclick=function(){return loadPage(Math.max(1,currentPage-1));};
    document.getElementById('audit-next').onclick=function(){return loadPage(currentPage+1);};
    document.getElementById('audit-search').onclick=function(){
      if(busy)return;
      var from=document.getElementById('audit-from').value,to=document.getElementById('audit-to').value;
      if(from&&to&&from>to){ui.toast('开始日期不能晚于结束日期',true);return;}
      activeFilters={event:document.getElementById('audit-event').value,from:from,to:to};
      return loadPage(1);
    };
    document.getElementById('audit-reset').onclick=function(){
      if(busy)return;
      ['audit-event','audit-from','audit-to'].forEach(function(id){document.getElementById(id).value='';});
      activeFilters={event:'',from:'',to:''};return loadPage(1);
    };
    await loadPage(1);
  }
  async function renderProfile(){
    content.innerHTML=heading('<button class="button" id="profile-logout">↗ 退出登录</button>')+'<div class="profile-layout"><div class="profile-main"><section class="profile-hero panel"><div class="profile-avatar" id="profile-avatar">U</div><div class="profile-identity"><span class="eyebrow">个人资料</span><h2 id="profile-name">正在读取…</h2><div class="profile-meta" id="profile-meta"></div></div><span class="status-pill active" id="profile-status">正常</span></section><section class="panel profile-panel"><div class="panel-head"><div><div class="panel-title">基本资料</div><div class="panel-sub">这里只修改你的个人姓名，账号和角色由系统管理。</div></div></div><form class="profile-form" id="profile-info-form"><label class="field">登录账号<input id="profile-username" disabled></label><label class="field">显示姓名<input name="displayName" id="profile-display-name" maxlength="64" required></label><div class="profile-actions"><span class="fineprint">姓名会立即同步到当前登录会话</span><button class="button primary" type="submit">保存资料</button></div><div class="login-message" id="profile-info-message" role="status"></div></form></section><section class="panel profile-panel"><div class="panel-head"><div><div class="panel-title">登录与安全</div><div class="panel-sub">修改密码前需要验证当前密码。新密码至少 8 位。</div></div><span class="security-mark">安全设置</span></div><form class="profile-form" id="profile-security-form"><label class="field">当前密码<input type="password" name="currentPassword" autocomplete="current-password" required></label><div class="field-grid"><label class="field">新密码<input type="password" name="newPassword" minlength="8" autocomplete="new-password" required></label><label class="field">确认新密码<input type="password" name="confirmPassword" minlength="8" autocomplete="new-password" required></label></div><div class="profile-actions"><span class="fineprint">修改成功后当前会话继续有效</span><button class="button primary" type="submit">更新密码</button></div><div class="login-message" id="profile-security-message" role="status"></div></form></section><div id="self-withdrawal"></div></div><aside class="profile-side"><section class="panel profile-panel"><div class="panel-head"><div><div class="panel-title">我的工作台</div><div class="panel-sub">与你的账号相关</div></div></div><div class="profile-stats" id="profile-stats"></div><div class="profile-links" id="profile-links"></div></section><section class="panel profile-panel"><div class="panel-head"><div><div class="panel-title">最近动态</div><div class="panel-sub">最近 5 条个人操作记录</div></div></div><div class="profile-activity" id="profile-activity"></div></section><div class="profile-note"><span>◈</span><div><strong>账号安全提示</strong><p>请勿与他人共用账号。密码仅保存在加密摘要中，系统不会显示已设置的密码。</p></div></div></aside></div><div id="profile-users"></div>';
    try{
      var data=await api.get('/api/auth/profile'),u=data.user,stats=data.stats;
      document.getElementById('profile-avatar').textContent=String(u.displayName||u.username).trim().slice(0,1).toUpperCase();
      document.getElementById('profile-name').textContent=u.displayName;
      document.getElementById('profile-meta').innerHTML='<span>@'+ui.escape(u.username)+'</span><span>'+ui.role(u.roleCode)+'</span><span>加入于 '+ui.date(u.createdAt)+'</span>';
      document.getElementById('profile-status').textContent=u.status==='ACTIVE'?'账号正常':ui.status(u.status);
      document.getElementById('profile-username').value=u.username;
      document.getElementById('profile-display-name').value=u.displayName;
      document.getElementById('profile-stats').innerHTML='<div><strong>'+ui.escape(stats.taskCount)+'</strong><span>负责任务</span></div><div><strong>'+ui.escape(stats.imageCount)+'</strong><span>关联图像</span></div><div><strong>'+ui.escape(stats.activityCount)+'</strong><span>操作记录</span></div>';
      var links=[['tasks.html','巡检任务','查看任务进度','▤'],['query.html','历史记录','检索和导出复核结果','⌕']];
      links.unshift(['review-queue.html','复核队列',u.roleCode==='INSPECTOR'?'查看图片并补框':'继续处理待复核图像','◎']);
      if(u.roleCode==='ADMIN')links.push(['#profile-users','用户列表','管理账号与注销','♙'],['models.html','模型训练与版本','管理检测模型','◇']);
      document.getElementById('profile-links').innerHTML=links.map(function(x){return '<a class="profile-link" href="'+x[0]+'"><span class="profile-link-icon">'+x[3]+'</span><span><strong>'+x[1]+'</strong><small>'+x[2]+'</small></span><b>↗</b></a>';}).join('');
      document.getElementById('profile-activity').innerHTML=data.recentActivity.length?data.recentActivity.map(function(a){return '<article><span class="activity-dot"></span><div><strong>'+ui.escape(ui.auditEvent(a.eventType))+'</strong><small>'+ui.escape(ui.auditTarget(a.targetType))+' · '+ui.escape(a.targetId||'—')+'</small><time>'+ui.date(a.occurredAt)+'</time></div></article>';}).join(''):'<div class="profile-empty">还没有个人操作记录。<br>开始处理巡检任务后，动态会显示在这里。</div>';
      document.getElementById('profile-info-form').addEventListener('submit',async function(e){e.preventDefault();var note=document.getElementById('profile-info-message');var current=String(u.displayName||'');var next=String(document.getElementById('profile-display-name').value||'').trim();if(!next){note.textContent='姓名不能为空';return;}if(next===current){note.textContent='资料没有变化';return;}note.textContent='';try{var updated=await api.post('/api/auth/profile',{displayName:next,currentPassword:'',newPassword:''});document.getElementById('profile-name').textContent=updated.displayName;document.getElementById('profile-avatar').textContent=updated.displayName.slice(0,1).toUpperCase();document.getElementById('user-chip').innerHTML='<span class="avatar">'+ui.escape(updated.displayName.slice(0,1))+'</span>'+ui.escape(updated.displayName)+' · '+ui.role(updated.roleCode);u.displayName=updated.displayName;note.className='profile-success';note.textContent='个人资料已保存。';}catch(error){note.textContent=error.message;}});
      document.getElementById('profile-security-form').addEventListener('submit',async function(e){e.preventDefault();var form=e.currentTarget,values=new FormData(form),note=document.getElementById('profile-security-message');if(String(values.get('newPassword'))!==String(values.get('confirmPassword'))){note.textContent='两次输入的新密码不一致';return;}note.textContent='';try{await api.post('/api/auth/profile',{displayName:u.displayName,currentPassword:values.get('currentPassword'),newPassword:values.get('newPassword')});form.reset();note.className='profile-success';note.textContent='密码已更新。';}catch(error){note.className='login-message';note.textContent=error.message;}});
      document.getElementById('profile-logout').onclick=async function(){try{await api.post('/api/auth/logout',{});}finally{location.href='index.html';}};
      if(u.roleCode==='ADMIN'){
        await renderUsers(u,document.getElementById('profile-users'));
      }else{
        document.getElementById('self-withdrawal').innerHTML=
          '<section class="panel profile-panel profile-danger"><div class="panel-head"><div class="panel-title">注销账户</div></div>'+
          '<p>注销后无法恢复。你负责的巡检任务、图片、检测、复核及操作记录将被删除，账号基本资料仍会留档。</p>'+
          '<button class="button danger" id="profile-withdraw">注销我的账户</button></section>';
        document.getElementById('profile-withdraw').onclick=function(){
          modal('确定要注销此账户吗？','<div class="callout">注销后无法恢复。系统将删除你负责的任务、图片、检测、复核及操作记录。</div>'+
            '<label class="field">登录账号<input name="confirmUsername" autocomplete="username" required></label>'+
            '<label class="field">当前密码<input type="password" name="password" autocomplete="current-password" required></label>',async function(values){
              if(String(values.confirmUsername||'').trim()!==u.username)throw new Error('登录账号不匹配');
              await api.post('/api/auth/withdraw',{password:values.password});
              location.href='index.html';
            },{withdraw:true,trigger:this});
        };
      }
    }catch(error){content.innerHTML=heading()+'<div class="callout">'+ui.escape(error.message)+'</div>';}
  }
  async function initialize(){try{var user=await api.get('/api/auth/me');document.getElementById('user-chip').innerHTML='<span class="avatar">'+ui.escape(String(user.displayName).slice(0,1))+'</span>'+ui.escape(user.displayName)+' · '+ui.role(user.roleCode);if(user.roleCode!=='ADMIN')document.querySelectorAll('.nav-link[href="users.html"],.nav-link[href="models.html"],.nav-link[href="audit.html"]').forEach(function(link){link.classList.add('hide');});document.getElementById('logout').onclick=async function(){try{await api.post('/api/auth/logout',{});}finally{location.href='index.html';}};if(page==='workbench'&&user.roleCode==='INSPECTOR'){definition[0]='检测画布';definition[2]='查看检测结果，补框后保存给复核员。';document.querySelector('.crumb b').textContent=definition[0];}if(page==='home')renderHome();else if(page==='profile')renderProfile();else if(page==='lines')renderLines();else if(page==='users')renderUsers(user);else if(page==='tasks')renderTasks();else if(page==='task-detail')renderTaskDetail();else if(page==='review-queue')renderQueue(user);else if(page==='models')renderModels();else if(page==='audit')renderAudit();else if(page==='query'&&window.setupQuery)window.setupQuery(content,heading,panel,table);else if(page==='workbench'&&window.mountWorkbench)window.mountWorkbench(content,heading,panel);}catch(error){ui.toast(error.message,true);}}
  initialize();
})();


