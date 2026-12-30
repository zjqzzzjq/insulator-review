(function(){
  function toScreen(x,y,view){return {x:x*view.scale+view.tx,y:y*view.scale+view.ty};}
  function toImage(clientX,clientY,rect,view){return {x:Math.round((clientX-rect.left-view.tx)/view.scale),y:Math.round((clientY-rect.top-view.ty)/view.scale)};}
  function clampBox(box,width,height){var x1=Math.max(0,Math.min(width,Math.min(box.x1,box.x2)));var y1=Math.max(0,Math.min(height,Math.min(box.y1,box.y2)));var x2=Math.max(0,Math.min(width,Math.max(box.x1,box.x2)));var y2=Math.max(0,Math.min(height,Math.max(box.y1,box.y2)));return {x1:x1,y1:y1,x2:x2,y2:y2};}
  function buildItems(boxes,added){return boxes.map(function(box){var item={boxId:box.boxId,decision:box.decision,x1:null,y1:null,x2:null,y2:null,reasonCode:box.reasonCode||null};if(box.decision==='ADJUST'){item.x1=box.x1;item.y1=box.y1;item.x2=box.x2;item.y2=box.y2;}return item;}).concat(added.map(function(box){return {boxId:null,decision:'ADD',x1:box.x1,y1:box.y1,x2:box.x2,y2:box.y2,reasonCode:'MISS'};}));}
  function validVerdict(verdict,boxes,added,note){if(verdict==='UNREADABLE')return String(note||'').trim().length>0;if(boxes.some(function(box){return box.decision!=='KEEP'&&box.decision!=='REJECT'&&box.decision!=='ADJUST';}))return false;var positives=boxes.filter(function(box){return box.decision==='KEEP'||box.decision==='ADJUST';}).length+added.length;if(verdict==='PRESENT')return positives>0;if(verdict==='ABSENT')return positives===0;return false;}
  function fitView(width,height,cssWidth,cssHeight){var scale=Math.min(cssWidth/width,cssHeight/height);return {scale:scale,tx:(cssWidth-width*scale)/2,ty:(cssHeight-height*scale)/2};}
  function hitBox(point,box,selected){
    var inside=point.x>=box.x1&&point.x<=box.x2&&point.y>=box.y1&&point.y<=box.y2;
    if(!selected)return inside?'select':null;
    // Use screen pixels so the handles stay easy to grab at every zoom level.
    var tolerance=8;
    if(point.x<box.x1-tolerance||point.x>box.x2+tolerance||
       point.y<box.y1-tolerance||point.y>box.y2+tolerance)return null;
    var left=Math.abs(point.x-box.x1),right=Math.abs(point.x-box.x2);
    var top=Math.abs(point.y-box.y1),bottom=Math.abs(point.y-box.y2);
    var horizontal=Math.min(left,right)<=tolerance?(left<=right?'w':'e'):'';
    var vertical=Math.min(top,bottom)<=tolerance?(top<=bottom?'n':'s'):'';
    return vertical+horizontal||(inside?'move':null);
  }
  function cursorForMode(mode){
    return {n:'ns-resize',s:'ns-resize',e:'ew-resize',w:'ew-resize',
      nw:'nwse-resize',se:'nwse-resize',ne:'nesw-resize',sw:'nesw-resize',
      move:'move',select:'move',pan:'move',draw:'crosshair'}[mode]||'default';
  }
  var api={toScreen:toScreen,toImage:toImage,clampBox:clampBox,buildItems:buildItems,validVerdict:validVerdict,fitView:fitView,hitBox:hitBox,cursorForMode:cursorForMode};
  if(typeof module!=='undefined'&&module.exports)module.exports=api;
  if(typeof window!=='undefined')window.reviewCanvas=api;
})();
