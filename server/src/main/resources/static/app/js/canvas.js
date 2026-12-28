(function(){
  function toScreen(x,y,view){return {x:x*view.scale+view.tx,y:y*view.scale+view.ty};}
  function toImage(clientX,clientY,rect,view){return {x:Math.round((clientX-rect.left-view.tx)/view.scale),y:Math.round((clientY-rect.top-view.ty)/view.scale)};}
  function clampBox(box,width,height){var x1=Math.max(0,Math.min(width,Math.min(box.x1,box.x2)));var y1=Math.max(0,Math.min(height,Math.min(box.y1,box.y2)));var x2=Math.max(0,Math.min(width,Math.max(box.x1,box.x2)));var y2=Math.max(0,Math.min(height,Math.max(box.y1,box.y2)));return {x1:x1,y1:y1,x2:x2,y2:y2};}
  function buildItems(boxes,added){return boxes.map(function(box){var item={boxId:box.boxId,decision:box.decision,x1:null,y1:null,x2:null,y2:null,reasonCode:box.reasonCode||null};if(box.decision==='ADJUST'){item.x1=box.x1;item.y1=box.y1;item.x2=box.x2;item.y2=box.y2;}return item;}).concat(added.map(function(box){return {boxId:null,decision:'ADD',x1:box.x1,y1:box.y1,x2:box.x2,y2:box.y2,reasonCode:'MISS'};}));}
  function validVerdict(verdict,boxes,added,note){if(verdict==='UNREADABLE')return String(note||'').trim().length>0;if(boxes.some(function(box){return box.decision!=='KEEP'&&box.decision!=='REJECT'&&box.decision!=='ADJUST';}))return false;var positives=boxes.filter(function(box){return box.decision==='KEEP'||box.decision==='ADJUST';}).length+added.length;if(verdict==='PRESENT')return positives>0;if(verdict==='ABSENT')return positives===0;return false;}
  function fitView(width,height,cssWidth,cssHeight){var scale=Math.min(cssWidth/width,cssHeight/height);return {scale:scale,tx:(cssWidth-width*scale)/2,ty:(cssHeight-height*scale)/2};}
  var api={toScreen:toScreen,toImage:toImage,clampBox:clampBox,buildItems:buildItems,validVerdict:validVerdict,fitView:fitView};
  if(typeof module!=='undefined'&&module.exports)module.exports=api;
  if(typeof window!=='undefined')window.reviewCanvas=api;
})();
