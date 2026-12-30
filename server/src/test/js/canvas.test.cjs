const assert = require('node:assert/strict');
const test = require('node:test');
const canvas = require('../../main/resources/static/app/js/canvas.js');
test('screen and image coordinates round-trip with pan and zoom',()=>{for(let i=0;i<200;i++){let v={scale:0.3+Math.random()*2.7,tx:Math.random()*1000-500,ty:Math.random()*1000-500};let x=Math.random()*4000|0,y=Math.random()*3000|0;let p=canvas.toScreen(x,y,v);let q=canvas.toImage(p.x+220,p.y+140,{left:220,top:140},v);assert.ok(Math.abs(q.x-x)<=1);assert.ok(Math.abs(q.y-y)<=1);}});
test('added boxes keep two NULL original identities and exact coordinates',()=>{let items=canvas.buildItems([], [{x1:20,y1:30,x2:120,y2:230},{x1:200,y1:10,x2:400,y2:90}]);assert.equal(items.length,2);assert.ok(items.every(v=>v.boxId===null&&v.decision==='ADD'&&v.reasonCode==='MISS'));assert.deepEqual(items.map(v=>[v.x1,v.y1,v.x2,v.y2]),[[20,30,120,230],[200,10,400,90]]);});
test('KEEP and REJECT carry null coordinates while adjusted boxes carry pixels',()=>{let rows=canvas.buildItems([{boxId:1,decision:'KEEP',x1:4,y1:5,x2:40,y2:50},{boxId:2,decision:'REJECT',x1:5,y1:6,x2:40,y2:50},{boxId:3,decision:'ADJUST',x1:6,y1:7,x2:35,y2:49}],[]);assert.equal(rows[0].x1,null);assert.equal(rows[1].x2,null);assert.equal(rows[2].x1,6);});
test('present and absent conclusions reflect accepted and added boxes',()=>{assert.equal(canvas.validVerdict('PRESENT',[{decision:'KEEP'}],[],''),true);assert.equal(canvas.validVerdict('PRESENT',[{decision:'REJECT'}],[],''),false);assert.equal(canvas.validVerdict('ABSENT',[{decision:'REJECT'}],[],''),true);assert.equal(canvas.validVerdict('ABSENT',[{decision:'KEEP'}],[],''),false);assert.equal(canvas.validVerdict('PRESENT',[{decision:'REJECT'}],[{decision:'ADD'}],''),true);});
test('unreadable results require an explanatory note',()=>{assert.equal(canvas.validVerdict('UNREADABLE',[{decision:null}],[],''),false);assert.equal(canvas.validVerdict('UNREADABLE',[{decision:null}],[],'遮挡严重'),true);});

test('selected box edges and corners include the outside half of the control handles', () => {
  assert.equal(typeof canvas.hitBox, 'function');
  const box = { x1: 100, y1: 100, x2: 300, y2: 250 };
  for (const [x, y, mode] of [
    [96, 96, 'nw'], [200, 96, 'n'], [304, 96, 'ne'], [304, 175, 'e'],
    [304, 254, 'se'], [200, 254, 's'], [96, 254, 'sw'], [96, 175, 'w'],
    [200, 175, 'move'], [80, 80, null]
  ]) assert.equal(canvas.hitBox({ x, y }, box, true), mode);
  assert.equal(canvas.hitBox({ x: 96, y: 96 }, box, false), null);
  assert.equal(canvas.hitBox({ x: 200, y: 175 }, box, false), 'select');
});

test('box manipulation uses resize arrows and never hand cursors', () => {
  assert.equal(typeof canvas.cursorForMode, 'function');
  for (const [mode, cursor] of [
    ['nw', 'nwse-resize'], ['se', 'nwse-resize'], ['ne', 'nesw-resize'], ['sw', 'nesw-resize'],
    ['n', 'ns-resize'], ['s', 'ns-resize'], ['e', 'ew-resize'], ['w', 'ew-resize'],
    ['move', 'move'], ['pan', 'move'], ['select', 'move'], ['draw', 'crosshair'], [null, 'default']
  ]) assert.equal(canvas.cursorForMode(mode), cursor);
});
