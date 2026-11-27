#pragma once

// Single-finger compatibility for phone widgets that register touch handlers.
// Driven only by trusted, primary mouse input. Synthesized DOM events retain
// their real isTrusted=false status; browser activation/security is unchanged.
inline const char* MacapkMouseTouchScript() {
    return R"JS((function(){
      if(window.__macapkMouseTouchCancel)return;
      var add=EventTarget.prototype.addEventListener,remove=EventTarget.prototype.removeEventListener;
      var records=new WeakMap(),gesture=null,blockedClick=null,nextId=1;
      function touchType(t){return /^touch(start|move|end|cancel)$/.test(t);}
      function capture(o){return o===true||!!(o&&o.capture);}
      EventTarget.prototype.addEventListener=function(type,listener,options){
        var result=add.apply(this,arguments);
        if(listener&&touchType(type)){
          var r=records.get(this);if(!r){r=[];records.set(this,r);}
          var c=capture(options);
          if(!r.some(function(x){return x.t===type&&x.l===listener&&x.c===c;}))r.push({t:type,l:listener,c:c});
        }return result;
      };
      EventTarget.prototype.removeEventListener=function(type,listener,options){
        var result=remove.apply(this,arguments),r=records.get(this);
        if(r&&touchType(type)){var c=capture(options);records.set(this,r.filter(function(x){return !(x.t===type&&x.l===listener&&x.c===c);}));}
        return result;
      };
      function interested(target){
        for(var n=target;n;n=n.parentNode||n.host){
          var r=records.get(n);
          if((r&&r.length)||typeof n.ontouchstart==='function'||typeof n.ontouchmove==='function')return true;
        }
        var r=records.get(window);return !!(r&&r.length);
      }
      function list(t){var a=t?[t]:[];Object.defineProperty(a,'item',{value:function(i){return this[i]||null;}});return a;}
      function dispatch(type,e,ended){
        var g=gesture,props={identifier:g.id,target:g.target,clientX:e.clientX,clientY:e.clientY,
          pageX:e.pageX,pageY:e.pageY,screenX:e.screenX,screenY:e.screenY,radiusX:1,radiusY:1,rotationAngle:0,force:ended?0:0.5};
        var t=props,event,active;
        try{t=new Touch(props);}catch(_){}
        active=list(ended?null:t);
        try{event=new TouchEvent(type,{bubbles:true,cancelable:true,composed:true,touches:active,targetTouches:active,changedTouches:list(t)});}
        catch(_){event=new Event(type,{bubbles:true,cancelable:true,composed:true});Object.defineProperties(event,{
          touches:{value:active},targetTouches:{value:active},changedTouches:{value:list(t)}});}
        var accepted=g.target.dispatchEvent(event);
        if(!accepted){g.consumed=true;if(e.cancelable)e.preventDefault();}
        g.last=e;
      }
      function finish(type,e){
        var g=gesture;if(!g||g.ending)return;g.ending=true;
        dispatch(type,e||g.last,true);
        if(g.consumed||g.moved)blockedClick={target:g.target,time:Date.now()};
        gesture=null;
        try{if(g.captured&&g.target.hasPointerCapture(g.pointerId))g.target.releasePointerCapture(g.pointerId);}catch(_){}
      }
      function cancel(){finish('touchcancel',null);}
      Object.defineProperty(window,'__macapkMouseTouchCancel',{value:cancel});
      function down(e){
        cancel();blockedClick=null;
        var target=e.composedPath?e.composedPath()[0]:e.target;
        if(!interested(target))return;
        gesture={target:target,id:nextId++,pointerId:e.pointerId,last:e,x:e.clientX,y:e.clientY,consumed:false,moved:false};
        dispatch('touchstart',e,false);
        try{if(!target.hasPointerCapture(e.pointerId)){target.setPointerCapture(e.pointerId);gesture.captured=true;}}catch(_){}
      }
      function move(e){
        var g=gesture;if(!g||e.pointerId!==g.pointerId)return;
        if(!(e.buttons&1)){cancel();return;}
        if(Math.hypot(e.clientX-g.x,e.clientY-g.y)>5)g.moved=true;
        dispatch('touchmove',e,false);
      }
      function up(e){if(gesture&&e.pointerId===gesture.pointerId&&e.button===0)finish('touchend',e);}
      function click(e){
        var b=blockedClick;if(!b||e.button!==0||e.detail===0)return true;
        blockedClick=null;
        if(Date.now()-b.time<750&&(e.target===b.target||b.target.contains(e.target)||e.target.contains(b.target))){e.preventDefault();e.stopImmediatePropagation();return false;}
        return true;
      }
      add.call(window,'pointerdown',function(e){
        if(e.isTrusted&&e.pointerType==='mouse'&&e.button===0&&e.isPrimary
            &&!e.ctrlKey&&!e.metaKey&&!e.altKey&&!e.shiftKey)down(e);
      },true);
      add.call(window,'pointermove',function(e){if(e.isTrusted)move(e);},{capture:true,passive:false});
      add.call(window,'pointerup',function(e){if(e.isTrusted)up(e);
      },{capture:true,passive:false});
      add.call(window,'pointercancel',function(e){if(gesture&&e.pointerId===gesture.pointerId)cancel();},true);
      add.call(window,'lostpointercapture',function(e){if(gesture&&gesture.captured&&e.pointerId===gesture.pointerId)cancel();},true);
      add.call(window,'blur',cancel,true);add.call(window,'pagehide',cancel,true);
      add.call(window,'click',function(e){
        if(e.isTrusted)click(e);
      },true);
      // The installer ignores the return value. Isolated regression fixtures
      // can retain it to exercise this state machine without global OS input.
      return {down:down,move:move,up:up,cancel:cancel,click:click};
    })();)JS";
}
