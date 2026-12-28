(function(){
  function status(){return {text:'current status'};}
  var contracts={
    download:JSON.stringify({taskId:3,boxes:[{boxId:12,decision:'KEEP',x1:null,y1:null,x2:null,y2:null,reasonCode:null},{boxId:13,decision:'REJECT',x1:null,y1:null,x2:null,y2:null,reasonCode:'FP'}]}),
    duplicate:[['a.jpg',false,'重复图片：该任务已上传过相同文件']],
    archive:{success:'UPDATE ... WHERE task_id=? AND status=?',requiredState:'REVIEWING'},
    review:{table:'IMAGE_REVIEW',duplicates:'-20004',classCode:'STRING'},
    paths:{images:['images/train','images/val','images/test'],labels:['labels/train','labels/val','labels/test']}
  };
  if(typeof module!=='undefined'&&module.exports)module.exports=contracts;
  if(typeof window!=='undefined')window.insulatorContracts=contracts;
})();
