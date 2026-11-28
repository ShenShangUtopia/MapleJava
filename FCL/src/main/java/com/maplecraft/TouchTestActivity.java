package com.maplecraft;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Local input diagnostic; deliberately sends no events to Minecraft or other applications. */
public final class TouchTestActivity extends Activity {
    static final int[] CODES={17,31,30,32,57,42,29,63,1000,1002,18,20,1,16,28,14};
    static final String[] NAMES={"前进 W","后退 S","左移 A","右移 D","跳跃 空格","潜行 Shift","疾跑 Ctrl","视角 F5","攻击 左键","使用 右键","背包 E","聊天 T","菜单 Esc","丢弃 Q","确认 Enter","退格"};
    private Pad pad;
    @Override public void onCreate(Bundle saved){super.onCreate(saved);LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(16,16,16,16);box.setBackground(MapleVisuals.backdrop(this));
        TextView info=new TextView(this);info.setTextColor(MapleVisuals.TEXT);info.setText("按键检测 · 可同时按多个区域\n观察按下/松开；切后台再回来应全部松开。这里只检测触摸和启动器键码，不会向游戏发送输入。实际世界中的自定义键位仍需在游戏设置里核对。");box.addView(info);
        pad=new Pad();box.addView(pad,new LinearLayout.LayoutParams(-1,0,1));Button clear=new Button(this);clear.setText("重置检测 / 释放全部");MapleVisuals.styleButton(clear, false);clear.setOnClickListener(v->pad.reset());box.addView(clear);Button back=new Button(this);back.setText("返回操控设置");MapleVisuals.styleButton(back, false);MapleVisuals.icon(back, "back", false);back.setOnClickListener(v->finish());box.addView(back);setContentView(box);}
    @Override protected void onPause(){if(pad!=null)pad.reset();super.onPause();}
    final class Pad extends View {
        private final Paint paint=new Paint(3);private final Map<Integer,Integer> fingers=new LinkedHashMap<>();
        private final Map<Integer,ButtonKeyState> states=new HashMap<>();private final Set<Integer> held=new LinkedHashSet<>();private final ArrayDeque<String> log=new ArrayDeque<>();
        Pad(){super(TouchTestActivity.this);setContentDescription("多指按键检测区域");setFocusable(true);}
        private void output(int key,boolean down){if(down)held.add(key);else held.remove(key);if(log.size()>=5)log.removeFirst();log.addLast((down?"按下 ":"松开 ")+key);invalidate();}
        void reset(){for(ButtonKeyState state:states.values())state.releaseAll(this::output);states.clear();fingers.clear();held.clear();invalidate();}
        int activeCount(){return held.size();}
        private int cell(float x,float y){float h=getHeight()*.70f;if(x<0||x>=getWidth()||y<0||y>=h)return -1;return Math.min(3,(int)(y/(h/4)))*4+Math.min(3,(int)(x/(getWidth()/4f)));}
        @Override public boolean onTouchEvent(MotionEvent event){int a=event.getActionMasked(),i=event.getActionIndex(),id=event.getPointerId(i);
            if(a==MotionEvent.ACTION_CANCEL){reset();return true;}
            if(a==MotionEvent.ACTION_DOWN||a==MotionEvent.ACTION_POINTER_DOWN){int cell=cell(event.getX(i),event.getY(i));if(cell>=0){fingers.put(id,cell);if(!states.containsKey(cell)){ButtonKeyState state=new ButtonKeyState();states.put(cell,state);state.send(Collections.singleton(CODES[cell]),true,this::output);}}}
            if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_POINTER_UP){Integer cell=fingers.remove(id);if(cell!=null&&!fingers.containsValue(cell)){ButtonKeyState state=states.remove(cell);if(state!=null)state.releaseAll(this::output);}if(a==MotionEvent.ACTION_UP)performClick();}
            invalidate();return true;
        }
        @Override public boolean performClick(){return super.performClick();}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);float w=getWidth()/4f,h=getHeight()*.70f/4f;paint.setTypeface(Typeface.DEFAULT);paint.setTextSize(Math.min(w/7,18*getResources().getDisplayMetrics().scaledDensity));
            for(int i=0;i<CODES.length;i++){float x=(i%4)*w,y=(i/4)*h;paint.setColor(states.containsKey(i)?0xffadb2ff:0xff161a33);canvas.drawRoundRect(x+4,y+4,x+w-4,y+h-4,12,12,paint);paint.setColor(states.containsKey(i)?Color.BLACK:Color.WHITE);canvas.drawText(NAMES[i],x+12,y+h*.46f,paint);canvas.drawText("键码 "+CODES[i],x+12,y+h*.76f,paint);}
            paint.setColor(Color.WHITE);float y=getHeight()*.73f;canvas.drawText("当前按住："+held.size()+"  触点："+fingers.size(),8,y,paint);for(String s:log){y+=paint.getTextSize()*1.15f;if(y<getHeight())canvas.drawText(s,8,y,paint);}
        }
    }
}
