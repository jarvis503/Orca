(function(){
"use strict";
try{
if(window.top!==window||window.__orcaCosmetic)return;
window.__orcaCosmetic=true;
var bridge=window.OrcaCosmetic;
if(!bridge||typeof bridge.getPageCosmetics!=="function")return;
var url=String(location.href||"");
if(!url)return;
var raw=bridge.getPageCosmetics(url)||"";
if(!raw)return;
var nl=raw.indexOf("\n");
var generic=(nl===-1?raw:raw.slice(0,nl))==="1";
var pageCss=nl===-1?"":raw.slice(nl+1);
var styleEl=null,pending="";
function ensureStyle(){
  if(styleEl&&styleEl.isConnected)return styleEl;
  styleEl=document.getElementById("orca-cosmetic");
  if(!styleEl){
    var root=document.documentElement||document.head||document.body;
    if(!root)return null;
    styleEl=document.createElement("style");
    styleEl.id="orca-cosmetic";
    root.appendChild(styleEl);
  }
  if(pending){styleEl.appendChild(document.createTextNode(pending));pending="";}
  return styleEl;
}
function addCss(css){
  if(!css)return;
  var el=ensureStyle();
  if(el)el.appendChild(document.createTextNode(css+"\n"));
  else pending+=css+"\n";
}
ensureStyle();
if(pageCss)addCss(pageCss);
if(!generic||typeof bridge.getGenericCss!=="function")return;
var seenC=new Set(),seenI=new Set();
function grab(el,cs,is){
  if(!el||el.nodeType!==1)return;
  var id=el.id;
  if(id&&!seenI.has(id)){seenI.add(id);is.push(id);}
  var cl=el.classList;
  if(cl&&cl.length){
    for(var i=0;i<cl.length;i++){
      var c=cl[i];
      if(c&&!seenC.has(c)){seenC.add(c);cs.push(c);}
    }
  }
}
function send(cs,is){
  var ci=0,ii=0;
  while(ci<cs.length||ii<is.length){
    var cb=[],ib=[],n=0;
    while(ci<cs.length&&n<1000){cb.push(cs[ci++]);n++;}
    while(ii<is.length&&n<1000){ib.push(is[ii++]);n++;}
    var css=bridge.getGenericCss(url,cb.join("\n"),ib.join("\n"))||"";
    if(css)addCss(css);
  }
}
function scanInit(){
  try{
    ensureStyle();
    var ns=document.querySelectorAll("[class],[id]");
    var lim=ns.length<5000?ns.length:5000,cs=[],is=[];
    for(var i=0;i<lim;i++)grab(ns[i],cs,is);
    if(cs.length||is.length)send(cs,is);
  }catch(_){}
}
var obs=null,q=[],tFlush=null,tStop=null;
function stopObs(){
  if(obs){obs.disconnect();obs=null;}
  if(tFlush){clearTimeout(tFlush);tFlush=null;}
  if(tStop){clearTimeout(tStop);tStop=null;}
  q.length=0;
}
function flush(){
  tFlush=null;
  try{
    if(!q.length)return;
    var ns=q;q=[];var cs=[],is=[];
    for(var i=0;i<ns.length;i++){
      var r=ns[i];
      if(!r||r.nodeType!==1)continue;
      grab(r,cs,is);
      if(r.querySelectorAll){
        var ds=r.querySelectorAll("[class],[id]");
        var lim=ds.length<200?ds.length:200;
        for(var j=0;j<lim;j++)grab(ds[j],cs,is);
      }
    }
    if(cs.length||is.length)send(cs,is);
  }catch(_){}
}
function startObs(){
  if(document.hidden||typeof MutationObserver!=="function")return;
  var tgt=document.documentElement||document.body;
  if(!tgt)return;
  obs=new MutationObserver(function(ms){
    for(var i=0;i<ms.length;i++){
      var ad=ms[i].addedNodes;
      for(var j=0;j<ad.length;j++){if(ad[j].nodeType===1)q.push(ad[j]);}
    }
    if(q.length&&!tFlush)tFlush=setTimeout(flush,800);
  });
  obs.observe(tgt,{childList:true,subtree:true});
  tStop=setTimeout(stopObs,60000);
  document.addEventListener("visibilitychange",function(){if(document.hidden)stopObs();});
}
function run(){scanInit();startObs();}
if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",run,{once:true});
else run();
}catch(_){}
})();
