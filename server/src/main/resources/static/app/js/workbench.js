(function(){
window.mountWorkbench=async function(content,heading,panel){
 var runId=new URLSearchParams(location.search).get('runId');
 content.innerHTML=heading('<div class="wb-toolbar"><button class="button small" id="zoom-out">−</button><span class="wb-dim" id="zoom-value">100%</span><button class="button small" id="zoom-in">＋</button><button class="button small" id="fit">适合窗口</button><button class="button small" id="draw-mode" disabled>＋ 补框</button><a class="button small" href="review-queue.html">返回队列</a></div>')+'<section class="wb-layout"><div class="canvas-panel"><div class="canvas-stage" id="canvas-stage"><canvas class="review-canvas" id="review-canvas" aria-label="绝缘子检测复核画布，选中标注框后拖动边缘或四角调整大小"></canvas><span class="canvas-hint">滚轮缩放 · 拖动平移 · 空格＋拖动查看局部</span></div></div><aside class="canvas-side"><section class="wb-card"><div class="wb-card-head"><strong id="image-title">读取检测轮次</strong><span class="wb-dim" id="image-meta"></span></div><div class="wb-card-body" id="review-context"></div></section><section class="wb-card"><div class="wb-card-head"><strong id="box-title">检测框</strong><button class="button small" id="remove-added" disabled>删除补框</button></div><div class="wb-card-body"><div class="box-list" id="box-list"></div><div id="review-actions" class="box-actions hide"><button class="button small" id="keep">确认</button><button class="button small" id="reject">驳回</button></div></div></section><section class="wb-card hide" id="annotation-panel"><div class="wb-card-body"><p class="fineprint" id="annotation-status" role="status"></p><button class="button primary full" id="save-annotations">保存补框</button></div></section><section class="wb-card hide" id="review-panel"><div class="wb-card-head"><strong>图像结论</strong><span class="wb-dim" id="handled-count"></span></div><div class="wb-card-body"><div class="verdict-grid"><button class="verdict-button" data-verdict="PRESENT">发现整串</button><button class="verdict-button" data-verdict="ABSENT">没有整串</button><button class="verdict-button" data-verdict="UNREADABLE">无法判读</button></div><label class="field">备注<textarea id="review-note" class="wb-note" placeholder="记录本次复核依据"></textarea></label><button class="button primary wb-submit" id="submit-review">提交复核</button><div id="review-warning" class="fineprint"></div></div></section></aside></section>';
 var canvas=document.getElementById('review-canvas');var ctx=canvas.getContext('2d');var stage=document.getElementById('canvas-stage');var state={runId:Number(runId),context:null,image:null,boxes:[],added:[],selected:null,verdict:null,view:{scale:1,tx:0,ty:0},tool:'select',drag:null,space:false,readOnly:true,canReview:false,canAnnotate:false,suggestions:[],saved:'[]',saving:false};
 var saveButton=document.getElementById('save-annotations');
 function coordinates(b){return {x1:b.x1,y1:b.y1,x2:b.x2,y2:b.y2};}
 function annotationStatus(){
   if(!state.canAnnotate)return;
   updateCursor();
   var dirty=JSON.stringify(state.added.map(coordinates))!==state.saved;
   saveButton.disabled=!dirty||state.saving||!!state.drag;
   document.getElementById('annotation-status').textContent=state.saving?'正在保存…':
     dirty?'补框有改动，请保存后再离开。':state.added.length?'已保存 '+state.added.length+' 个补框，等待复核员处理。':'点击「＋ 补框」后在图上拖动。保存后由复核员决定是否采纳。';
 }
 saveButton.onclick=async function(){
   if(!state.canAnnotate||saveButton.disabled||state.drag||state.saving)return;
   var boxes=state.added.map(coordinates);
   state.saving=true;
   annotationStatus();
   try{
     await api.post('/api/review/'+state.runId+'/annotations',{boxes:boxes});
     state.saved=JSON.stringify(boxes);
     ui.toast(boxes.length?'补框已保存，等待复核':'已清空我的补框');
   }catch(error){ui.toast(error.message,true);}
   finally{state.saving=false;annotationStatus();}
 };
 function draw(){updateCursor();var rect=stage.getBoundingClientRect();var dpr=window.devicePixelRatio||1;if(rect.width<2||rect.height<2)return;canvas.width=Math.round(rect.width*dpr);canvas.height=Math.round(rect.height*dpr);canvas.style.width=rect.width+'px';canvas.style.height=rect.height+'px';ctx.setTransform(dpr,0,0,dpr,0,0);ctx.fillStyle='#17252b';ctx.fillRect(0,0,rect.width,rect.height);if(state.image&&state.image.complete){var p=reviewCanvas.toScreen(0,0,state.view);ctx.drawImage(state.image,p.x,p.y,state.context.imageWidth*state.view.scale,state.context.imageHeight*state.view.scale);}state.boxes.forEach(function(box,index){drawBox(box,index,false);});state.suggestions.forEach(function(box,index){
     if(box.accepted)return;
   var b=screenBox(box);
   ctx.save();ctx.strokeStyle='#ffcb69';ctx.fillStyle='#ffcb69';ctx.setLineDash([6,4]);ctx.lineWidth=2;
   ctx.strokeRect(b.x1,b.y1,b.x2-b.x1,b.y2-b.y1);
   ctx.font='bold 12px "Microsoft YaHei",sans-serif';ctx.fillText('巡检补框 '+(index+1),b.x1,b.y1-5);
   ctx.restore();
 });state.added.forEach(function(box,index){drawBox(box,index,true);});}
 function drawBox(box,index,isAdded){if(!box||!state.context)return;var p1=reviewCanvas.toScreen(box.x1,box.y1,state.view),p2=reviewCanvas.toScreen(box.x2,box.y2,state.view);var color=isAdded?'#b9e265':box.decision==='REJECT'?'#f27370':box.decision==='ADJUST'?'#f1a951':box.decision==='KEEP'?'#47c6b2':'#68b8dd';ctx.save();ctx.strokeStyle=color;ctx.lineWidth=state.selected&&state.selected.added===isAdded&&state.selected.index===index?2.5:1.7;ctx.setLineDash(box.decision==='REJECT'?[6,4]:[]);ctx.strokeRect(p1.x,p1.y,p2.x-p1.x,p2.y-p1.y);ctx.setLineDash([]);ctx.fillStyle=color;var label=isAdded?(state.canAnnotate?'我的补框':'补录'):('#'+box.boxId+' '+Number(box.score||0).toFixed(2));ctx.font='11px "Microsoft YaHei",sans-serif';var tw=ctx.measureText(label).width;ctx.fillRect(p1.x,Math.max(0,p1.y-19),tw+10,18);ctx.fillStyle='#10232c';ctx.fillText(label,p1.x+5,Math.max(13,p1.y-6));if(state.selected&&state.selected.added===isAdded&&state.selected.index===index&&!state.readOnly&&(state.canReview||isAdded)){[[p1.x,p1.y],[ (p1.x+p2.x)/2,p1.y],[p2.x,p1.y],[p2.x,(p1.y+p2.y)/2],[p2.x,p2.y],[(p1.x+p2.x)/2,p2.y],[p1.x,p2.y],[p1.x,(p1.y+p2.y)/2]].forEach(function(point){ctx.fillStyle='#fff';ctx.fillRect(point[0]-4,point[1]-4,8,8);ctx.strokeStyle=color;ctx.lineWidth=1;ctx.strokeRect(point[0]-4,point[1]-4,8,8);});}ctx.restore();}
 function viewFit(){if(!state.context)return;var r=stage.getBoundingClientRect();state.view=reviewCanvas.fitView(state.context.imageWidth,state.context.imageHeight,r.width,r.height);draw();updateScale();}
 function updateScale(){document.getElementById('zoom-value').textContent=Math.round(state.view.scale*100)+'%';}
 function handleBoxes(){
   var list=document.getElementById('box-list');
   var rows=[];
   function row(box,index,added){
     var selected=state.selected&&state.selected.index===index&&state.selected.added===added;
     var area=(box.x2-box.x1)*(box.y2-box.y1);
     var label=added?'+'+(index+1):'#'+ui.escape(box.boxId);
     var status=added?(state.canAnnotate?'我的补框':'补录框'):ui.escape(box.decision||(state.canReview?'待处理':'检测框'));
     rows.push('<button class="box-row '+(selected?'selected':'')+'" data-'+(added?'added':'original')+'="'+index+'">'+
       '<span class="box-id">'+label+'</span><span class="box-meta">'+status+' · '+area+' px²</span>'+
       '<span class="wb-dim">'+(added?'+':Number(box.score||0).toFixed(2))+'</span></button>');
   }
   state.suggestions.forEach(function(box,index){
     if(box.accepted)return;
     rows.push('<button class="box-row suggested-box" data-suggestion="'+index+'" '+(state.canReview?'':'disabled')+'>'+
       '<span class="box-id">框 '+(index+1)+'</span><span class="box-meta">巡检补框 · 黄色虚线</span>'+
       '<span class="wb-dim">'+(state.canReview?'采纳':'仅供参考')+'</span></button>');
   });
   state.added.forEach(function(b,i){row(b,i,true);});
   state.boxes.forEach(function(b,i){row(b,i,false);});
   list.innerHTML=rows.length?rows.join(''):ui.empty(state.readOnly?'本轮没有候选框。':'暂无候选框，可点击「＋ 补框」手动添加。');
   document.getElementById('handled-count').textContent=state.boxes.filter(function(b){return !!b.decision;}).length+' / '+state.boxes.length+' 已处理'+(state.added.length?' · '+state.added.length+' 个补录':'');
   var canDecide=state.canReview&&state.selected&&!state.selected.added;
   document.getElementById('keep').disabled=!canDecide;
   document.getElementById('reject').disabled=!canDecide;
   document.getElementById('remove-added').disabled=state.readOnly||!state.selected||!state.selected.added||state.saving;
   document.getElementById('submit-review').disabled=!state.canReview;
   annotationStatus();
   draw();
 }
 function selectBox(added,index){state.selected={added:added,index:index};handleBoxes();}
 function screenPoint(event){var r=canvas.getBoundingClientRect();return {x:event.clientX-r.left,y:event.clientY-r.top};}
 function imagePoint(event){var r=canvas.getBoundingClientRect();return reviewCanvas.toImage(event.clientX,event.clientY,r,state.view);}
 function screenBox(box){var p1=reviewCanvas.toScreen(box.x1,box.y1,state.view),p2=reviewCanvas.toScreen(box.x2,box.y2,state.view);return {x1:p1.x,y1:p1.y,x2:p2.x,y2:p2.y};}
 function pointHit(point,box,added,index){
   return reviewCanvas.hitBox(point,screenBox(box),!!state.selected&&state.selected.added===added&&state.selected.index===index);
 }
 function hitTest(point){
   if(state.selected){
     var selected=state.selected;
     var box=selected.added?state.added[selected.index]:state.boxes[selected.index];
     if(box&&(selected.added||state.canReview)){
       var handle=pointHit(point,box,selected.added,selected.index);
       if(handle&&handle!=='move')return {added:selected.added,index:selected.index,mode:handle};
     }
   }
   for(var a=state.added.length-1;a>=0;a--){
     var ah=pointHit(point,state.added[a],true,a);
     if(ah)return {added:true,index:a,mode:ah};
   }
   if(state.canReview)for(var i=state.boxes.length-1;i>=0;i--){
     var h=pointHit(point,state.boxes[i],false,i);
     if(h)return {added:false,index:i,mode:h};
   }
   return null;
 }
 function updateCursor(){
   if(state.saving){canvas.style.cursor='wait';return;}
   var mode=null;
   if(state.image){
     if(state.drag)mode=state.drag.mode;
     else if(state.space)mode='pan';
     else if(!state.readOnly&&state.tool==='draw')mode='draw';
     else if(!state.readOnly&&state.pointer){
       var hit=hitTest(state.pointer);
       if(hit)mode=hit.mode;
     }
   }
   canvas.style.cursor=reviewCanvas.cursorForMode(mode);
 }
 function editBox(box,mode,dx,dy,origin){var next={x1:origin.x1,y1:origin.y1,x2:origin.x2,y2:origin.y2};if(mode==='move'){next.x1+=dx;next.x2+=dx;next.y1+=dy;next.y2+=dy;}else{if(mode.indexOf('w')>=0)next.x1+=dx;if(mode.indexOf('e')>=0)next.x2+=dx;if(mode.indexOf('n')>=0)next.y1+=dy;if(mode.indexOf('s')>=0)next.y2+=dy;}next=reviewCanvas.clampBox(next,state.context.imageWidth,state.context.imageHeight);if(next.x2-next.x1<4||next.y2-next.y1<4)return;Object.assign(box,next);if(!state.drag.added&&box.decision!=='REJECT')box.decision='ADJUST';box.reasonCode='SHIFT';}
 function bindCanvas(){
   // JavaFX WebView also runs on builds without pointer capture.
   canvas.addEventListener('mousedown',function(event){
     if(!state.image||state.saving||state.drag||(event.button!==0&&event.button!==1))return;
     event.preventDefault();
     var p=screenPoint(event);
     var pan=state.readOnly||state.space||event.button===1;
     var hit=pan?null:hitTest(p);
     if(!pan&&state.tool==='draw'){
       var start=imagePoint(event);
       state.drag={mode:'draw',start:start};
       state.added.push({x1:start.x,y1:start.y,x2:start.x,y2:start.y,decision:'ADD'});
       selectBox(true,state.added.length-1);
     }else if(hit&&(hit.added||state.canReview)){
       selectBox(hit.added,hit.index);
       var box=hit.added?state.added[hit.index]:state.boxes[hit.index];
       state.drag={mode:hit.mode==='select'?'move':hit.mode,added:hit.added,index:hit.index,start:imagePoint(event),origin:coordinates(box)};
     }else{
       state.drag={mode:'pan',start:p,tx:state.view.tx,ty:state.view.ty};
     }
     updateCursor();
     annotationStatus();
   });
   document.addEventListener('mousemove',function(event){
     state.pointer=event.target===canvas?screenPoint(event):null;
     var drag=state.drag;
     if(!drag){updateCursor();return;}
     if(drag.mode==='pan'){
       var p=screenPoint(event);
       state.view.tx=drag.tx+p.x-drag.start.x;
       state.view.ty=drag.ty+p.y-drag.start.y;
     }else{
       var here=imagePoint(event);
       if(drag.mode==='draw'){
         Object.assign(state.added[state.added.length-1],reviewCanvas.clampBox(
           {x1:drag.start.x,y1:drag.start.y,x2:here.x,y2:here.y},state.context.imageWidth,state.context.imageHeight));
       }else{
         var box=drag.added?state.added[drag.index]:state.boxes[drag.index];
         editBox(box,drag.mode,here.x-drag.start.x,here.y-drag.start.y,drag.origin);
       }
     }
     draw();
     updateCursor();
   });
   function finish(cancel){
     if(!state.drag)return;
     var mode=state.drag.mode;
     state.drag=null;
     updateCursor();
     if(mode==='pan'){annotationStatus();return;}
     if(mode==='draw'){
       var box=state.added[state.added.length-1];
       if(cancel||box.x2-box.x1<4||box.y2-box.y1<4){
         state.added.pop();state.selected=null;
         if(!cancel)ui.toast('新增框至少 4 × 4 像素',true);
       }else setDraw(false);
     }
     handleBoxes();
   }
   document.addEventListener('mouseup',function(){finish(false);});
   canvas.addEventListener('mouseleave',function(){state.pointer=null;updateCursor();});
   window.addEventListener('blur',function(){state.space=false;finish(true);});
   canvas.addEventListener('wheel',function(event){event.preventDefault();if(!state.image||state.drag)return;var rect=canvas.getBoundingClientRect(),mx=event.clientX-rect.left,my=event.clientY-rect.top;var next=Math.max(Math.min(state.view.scale*(event.deltaY<0?1.12:0.89),8),Math.min(rect.width/state.context.imageWidth,rect.height/state.context.imageHeight)*.45);state.view.tx=mx-(mx-state.view.tx)*next/state.view.scale;state.view.ty=my-(my-state.view.ty)*next/state.view.scale;state.view.scale=next;updateScale();draw();},{passive:false});}
 document.addEventListener('keydown',function(event){
   if(document.activeElement&&['TEXTAREA','INPUT','SELECT'].includes(document.activeElement.tagName))return;
   if(event.code==='Space'){state.space=true;event.preventDefault();updateCursor();}
   if(event.key==='Escape'&&!state.drag)setDraw(false);
   if(!state.canReview||state.drag)return;
   if(event.key.toLowerCase()==='k')document.getElementById('keep').click();
   if(event.key.toLowerCase()==='r')document.getElementById('reject').click();
 });
 document.addEventListener('keyup',function(event){if(event.code==='Space'){state.space=false;updateCursor();}});
 document.getElementById('box-list').addEventListener('click',function(event){var suggestion=event.target.closest('[data-suggestion]');
   if(suggestion&&state.canReview){
     var box=state.suggestions[Number(suggestion.dataset.suggestion)];
     box.accepted=true;
     state.added.push(Object.assign(coordinates(box),{decision:'ADD',source:box}));
     selectBox(true,state.added.length-1);
     return;
   }
   var b=event.target.closest('[data-original],[data-added]');if(!b)return;if(b.hasAttribute('data-added'))selectBox(true,Number(b.dataset.added));else selectBox(false,Number(b.dataset.original));});document.getElementById('keep').onclick=function(){if(!state.canReview||!state.selected||state.selected.added)return;var b=state.boxes[state.selected.index];b.decision='KEEP';b.reasonCode=null;handleBoxes();};document.getElementById('reject').onclick=function(){if(!state.canReview||!state.selected||state.selected.added)return;var b=state.boxes[state.selected.index];b.decision='REJECT';b.reasonCode='FP';handleBoxes();};document.getElementById('remove-added').onclick=function(){if(!state.readOnly&&!state.saving&&state.selected&&state.selected.added){var removed=state.added.splice(state.selected.index,1)[0];if(removed.source)removed.source.accepted=false;state.selected=null;handleBoxes();}};document.querySelectorAll('[data-verdict]').forEach(function(button){button.addEventListener('click',function(){if(!state.canReview)return;state.verdict=button.dataset.verdict;document.querySelectorAll('[data-verdict]').forEach(function(other){other.classList.toggle('selected',other===button);});});});
 document.getElementById('zoom-in').onclick=function(){state.view.scale=Math.min(8,state.view.scale*1.2);draw();updateScale();};document.getElementById('zoom-out').onclick=function(){state.view.scale=Math.max(.05,state.view.scale/1.2);draw();updateScale();};document.getElementById('fit').onclick=viewFit;
 function setDraw(enabled){
   state.tool=enabled?'draw':'select';
   document.getElementById('draw-mode').classList.toggle('primary',enabled);
   stage.classList.toggle('is-draw',enabled);
   stage.classList.toggle('is-pan',!enabled);
   updateCursor();
 }
 document.getElementById('draw-mode').onclick=function(){if(!state.readOnly)setDraw(state.tool!=='draw');};
 document.getElementById('submit-review').onclick=async function(){if(!state.canReview)return;var warning=document.getElementById('review-warning');if(!state.verdict){warning.textContent='先选择图像结论。';return;}var note=document.getElementById('review-note').value;var pending=state.boxes.filter(function(b){return !b.decision;}).length;if(state.verdict!=='UNREADABLE'&&pending){warning.textContent='还有 '+pending+' 个检测候选框未确认或驳回。';ui.toast(warning.textContent,true);return;}if(!reviewCanvas.validVerdict(state.verdict,state.boxes,state.added,note)){warning.textContent=state.verdict==='UNREADABLE'?'无法判读时请填写备注并清空框。':'图像结论与已处理框不一致。';ui.toast(warning.textContent,true);return;}var items=state.verdict==='UNREADABLE'?[]:reviewCanvas.buildItems(state.boxes,state.added);try{await api.post('/api/review/submit',{runId:state.runId,verdict:state.verdict,note:note,items:items});ui.toast('复核记录已提交');location.href='review-queue.html';}catch(e){ui.toast(e.message,true);}};
 bindCanvas();
 if(!runId){document.getElementById('review-context').innerHTML='<div class="callout">检测轮次编号缺失。返回复核队列选择一张图片。</div>';document.getElementById('submit-review').disabled=true;return;}
 try{var data=await api.get('/api/review/'+encodeURIComponent(runId));state.context=data;
 state.canReview=!!data.canReview&&!data.reviewed;
 state.canAnnotate=!!data.canAnnotate&&!data.reviewed;
 state.readOnly=!state.canReview&&!state.canAnnotate;
 if(state.canAnnotate){
   state.added=(data.suggestions||[]).map(coordinates);
   state.saved=JSON.stringify(state.added);
 }else state.suggestions=data.suggestions||[];
 document.getElementById('review-actions').classList.toggle('hide',!state.canReview);
 document.getElementById('review-panel').classList.toggle('hide',!state.canReview);
 document.getElementById('annotation-panel').classList.toggle('hide',!state.canAnnotate);
 document.getElementById('box-title').textContent=state.canReview?'候选框逐条处理':state.canAnnotate?'检测框与我的补框':'图像标注';
 document.getElementById('draw-mode').disabled=state.readOnly;
 document.getElementById('remove-added').classList.toggle('hide',state.readOnly);
 if(!state.readOnly)stage.querySelector('.canvas-hint').textContent='选中框后拖动边角调整大小 · 拖动框内移动 · 空白处拖动平移 · 滚轮缩放';
 setDraw(false);
 state.boxes=(data.boxes||[]).map(function(b){return {boxId:b.boxId,score:b.score,x1:b.x1,y1:b.y1,x2:b.x2,y2:b.y2,decision:null,reasonCode:null};});document.getElementById('image-title').textContent=data.lineName+' · 图片 #'+data.imageId;document.getElementById('image-meta').textContent=data.imageWidth+' × '+data.imageHeight;document.getElementById('review-context').innerHTML=(state.readOnly?'<div class="history-banner">当前画布为只读状态。</div>':'')+'<div class="fineprint">'+ui.date(data.capturedAt)+' · '+ui.escape(data.weatherCode)+' · '+ui.escape(data.qualityFlag)+'</div>'+(data.reviewed?'<div class="history-list"><div class="history-chip">结论　'+ui.escape(data.review.verdict)+'</div><div class="history-chip">复核时间　'+ui.date(data.review.submittedAt)+'</div><div class="history-chip">备注　'+ui.escape(data.review.note||'无')+'</div></div>':'');if(data.reviewed){(data.review.items||[]).forEach(function(item){if(item.boxId!==null){var box=state.boxes.find(function(b){return Number(b.boxId)===Number(item.boxId);});if(box){box.decision=item.decision;if(item.decision==='ADJUST'){box.x1=item.x1;box.y1=item.y1;box.x2=item.x2;box.y2=item.y2;}}}else if(item.decision==='ADD'){state.added.push({x1:item.x1,y1:item.y1,x2:item.x2,y2:item.y2,decision:'ADD'});}});state.verdict=data.review.verdict;document.querySelectorAll('[data-verdict]').forEach(function(b){b.classList.toggle('selected',b.dataset.verdict===state.verdict);b.disabled=true;});document.getElementById('review-note').value=data.review.note||'';document.getElementById('review-note').readOnly=true;document.getElementById('draw-mode').disabled=true;}
 var image=new Image();image.onload=function(){state.image=image;viewFit();};image.onerror=function(){document.getElementById('review-context').innerHTML+='<div class="callout">原图加载失败。检查本地文件目录。</div>';};image.src=data.originUrl;handleBoxes();window.addEventListener('resize',viewFit);
 }catch(error){document.getElementById('review-context').innerHTML='<div class="callout">无法读取本轮复核上下文。'+ui.escape(error.message)+'</div>';document.getElementById('submit-review').disabled=true;}
};
})();

