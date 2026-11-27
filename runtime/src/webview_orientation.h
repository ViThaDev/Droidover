#pragma once
#include <string>

// Match Android Display.getRotation(), which uses the committed guest canvas,
// not the Mac monitor. This runtime tracks primary portrait/landscape only.
// Keep the native ScreenOrientation EventTarget and its permission behavior.
inline std::string MacapkGuestOrientationScript(int width, int height) {
    static const char source[] = R"JS((function(width,height){
      if(width<=1||height<=1)return;
      if(window.__macapkGuestOrientation){window.__macapkGuestOrientation(width,height);return;}
      var orientation=screen.orientation;
      if(!orientation)return;
      var angle=width>height?90:0;
      var type=angle?'landscape-primary':'portrait-primary';
      try{
        Object.defineProperties(orientation,{
          angle:{configurable:true,get:function(){return angle;}},
          type:{configurable:true,get:function(){return type;}}
        });
        Object.defineProperty(window,'orientation',{configurable:true,get:function(){return angle;}});
      }catch(e){return;}
      Object.defineProperty(window,'__macapkGuestOrientation',{value:function(w,h){
        if(w<=1||h<=1)return;
        var next=w>h?90:0;
        if(next===angle)return;
        angle=next;type=angle?'landscape-primary':'portrait-primary';
        orientation.dispatchEvent(new Event('change'));
        window.dispatchEvent(new Event('orientationchange'));
      }});
    }))JS";
    return std::string(source) + "(" + std::to_string(width) + "," + std::to_string(height) + ");";
}
