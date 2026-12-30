package me.echodot.presence;

import android.content.Context;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.Locale;
import java.time.LocalDate;

// Shared native palette, symbols and interactive usage graph.
final class Glass {
    final Context context;
    final boolean dark;
    final int ink,secondary,accent,soft,edge,rule,base,green,warning,quiet,button,buttonText;
    final float density;
    Glass(Context c,int choice) {
        context=c;
        density=c.getResources().getDisplayMetrics().density;
        dark=choice==2 || (choice==0 && (c.getResources().getConfiguration().uiMode &
            Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES);
        ink=pick(0xff17171b,0xfff7f7fa);
        secondary=pick(0xff61616b,0xffb3b3bd);
        accent=pick(0xff0062cb,0xff72b7ff);
        green=pick(0xff08734b,0xff67db9a);
        warning=pick(0xffbb3026,0xffff8982);
        soft=pick(0xffffffff,0xff1c1c1e);
        edge=pick(0xffd8d8dd,0xff404046);
        rule=pick(0xffe4e4e9,0xff39393e);
        quiet=pick(0xffe6f0ff,0xff153253);
        base=pick(0xfff2f2f7,0xff09090b);
        button=accent;
        buttonText=pick(Color.WHITE,0xff052436);
    }
    int pick(int a,int b){return dark?b:a;}
    int dp(float d){return Math.round(d*density);}
    static final int SKY=0,PANEL=1,HERO=2,DOCK=3;
    Drawable surface(int type){return fill(type==SKY?base:soft,type==SKY?0:type==DOCK?26:20,0);}
    GradientDrawable fill(int color,float radius,int border){
        GradientDrawable g=new GradientDrawable();
        g.setCornerRadius(dp(radius));g.setColor(color);
        if(border!=0)g.setStroke(Math.max(1,dp(.8f)),border);
        return g;
    }
    Drawable touch(int color,int radius){
        StateListDrawable body=new StateListDrawable();
        body.addState(new int[]{android.R.attr.state_focused},fill(color,radius,accent));
        body.addState(new int[]{},fill(color,radius,0));
        return new RippleDrawable(ColorStateList.valueOf(pick(0x204076af,0x34bcecff)),
            body,fill(Color.WHITE,radius,0));
    }
    private abstract class Base extends Drawable {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override public void setAlpha(int a){p.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    Drawable icon(String name,int size,int color){return new Symbol(name,size,color);}
    private final class Symbol extends Base {
        private final String name;
        private final int size,color;
        Symbol(String name,int size,int color){
            this.name=name;this.size=dp(size);this.color=color;
            p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        }
        @Override public int getIntrinsicWidth(){return size;}
        @Override public int getIntrinsicHeight(){return size;}
        void dot(Canvas c,float x,float y,float r){
            p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,r,p);p.setStyle(Paint.Style.STROKE);
        }
        @Override public void draw(Canvas c){
            int save=c.save();Rect b=getBounds();
            c.translate(b.left,b.top);c.scale(b.width()/24f,b.height()/24f);
            p.setStrokeWidth(1.8f);p.setColor(color);p.setStyle(Paint.Style.STROKE);
            switch(name){
                case "brand":
                    p.setColor(pick(0xff087c89,0xff7deddf));dot(c,12,12,11.6f);p.setColor(pick(0xffffffff,0xff103449));
                    c.drawArc(5.3f,5.3f,18.7f,18.7f,0,270,false,p);dot(c,12,12,2.35f);dot(c,17.3f,6.7f,1.95f);break;
                case "exchange":
                    c.drawLine(3,8,20,8,p);c.drawLine(16,4,20,8,p);c.drawLine(16,12,20,8,p);
                    c.drawLine(4,16,21,16,p);c.drawLine(4,16,8,12,p);c.drawLine(4,16,8,20,p);break;
                case "attach":{
                    Path path=new Path();path.moveTo(19,11);path.lineTo(11,19);
                    path.cubicTo(4,26,-2,16,4,11);path.lineTo(12,3);
                    path.cubicTo(17,-1,23,5,18,10);path.lineTo(10,18);
                    path.cubicTo(7,20,5,17,7,15);path.lineTo(15,7);c.drawPath(path,p);break;
                }
                case "image":
                    c.drawRoundRect(3,4,21,20,3,3,p);dot(c,8,9,1.6f);
                    c.drawLine(4,18,10,12,p);c.drawLine(10,12,14,16,p);c.drawLine(13,15,17,11,p);c.drawLine(17,11,21,15,p);break;
                case "file":{
                    Path path=new Path();path.moveTo(6,2);path.lineTo(14,2);path.lineTo(20,8);
                    path.lineTo(20,21);path.lineTo(5,21);path.lineTo(5,2);path.close();c.drawPath(path,p);
                    c.drawLine(14,2,14,8,p);c.drawLine(14,8,20,8,p);
                    c.drawLine(9,12,16,12,p);c.drawLine(9,16,14,16,p);break;
                }
                case "phone":
                    c.drawRoundRect(5.5f,2,18.5f,22,3,3,p);c.drawLine(10.5f,18.5f,13.5f,18.5f,p);break;
                case "shield":
                    Path s=new Path();s.moveTo(12,2);s.lineTo(20,5);s.lineTo(20,11);
                    s.quadTo(20,18,12,22);s.quadTo(4,18,4,11);s.lineTo(4,5);s.close();c.drawPath(s,p);
                    c.drawLine(8.5f,11.5f,11,14,p);c.drawLine(11,14,15.7f,9.4f,p);break;
                case "settings":
                    c.drawLine(3,7,7,7,p);c.drawCircle(10,7,3,p);c.drawLine(13,7,21,7,p);
                    c.drawLine(3,17,12,17,p);c.drawCircle(15,17,3,p);c.drawLine(18,17,21,17,p);break;
                case "clock":
                    c.drawCircle(12,12,9,p);c.drawLine(12,7,12,12,p);c.drawLine(12,12,15.6f,14,p);break;
                case "screen":
                    c.drawRoundRect(3,4,21,17,2,2,p);c.drawLine(12,17,12,20,p);c.drawLine(8,20,16,20,p);break;
                case "lock":
                    c.drawRoundRect(4.5f,10,19.5f,21,2,2,p);c.drawArc(7.5f,2,16.5f,13,180,180,false,p);
                    c.drawLine(7.5f,7.5f,7.5f,10,p);c.drawLine(16.5f,7.5f,16.5f,10,p);c.drawLine(12,14,12,16.5f,p);break;
                case "battery":
                    c.drawRoundRect(1.8f,6,19,18,2.3f,2.3f,p);c.drawLine(22,10,22,14,p);
                    p.setStyle(Paint.Style.FILL);c.drawRoundRect(4.5f,8.7f,12,15.3f,1,1,p);break;
                case "audio":
                    c.drawArc(3,3,21,21,180,180,false,p);c.drawRoundRect(3,12,8,20,2,2,p);
                    c.drawRoundRect(16,12,21,20,2,2,p);break;
                case "cloud":
                    Path a=new Path();a.moveTo(7,19);a.cubicTo(0,19,0,10,5.5f,9.5f);
                    a.cubicTo(7,2,17,2,18.5f,10);a.cubicTo(24,11,23,19,17,19);a.close();c.drawPath(a,p);break;
                case "next":case "back":
                    if(name.equals("back"))c.rotate(180,12,12);
                    c.drawLine(9,6,15,12,p);c.drawLine(15,12,9,18,p);break;
                case "refresh":
                    c.drawArc(4,4,20,20,-42,288,false,p);
                    c.drawLine(18,3,18,8,p);c.drawLine(18,8,13,8,p);break;
                case "sun":
                    c.drawCircle(12,12,4,p);
                    for(int i=0;i<8;i++){c.drawLine(12,2,12,4,p);c.rotate(45,12,12);}break;
                case "moon":
                    Path m=new Path();m.moveTo(10,3);m.cubicTo(7,11,13,17,21,14);m.cubicTo(18,26,1,22,3,10);
                    m.quadTo(4,5,10,3);c.drawPath(m,p);break;
                case "auto":
                    c.drawCircle(12,12,9,p);p.setStyle(Paint.Style.FILL);c.drawArc(3,3,21,21,90,180,true,p);break;
                case "online":dot(c,12,12,5.3f);break;
                case "check":
                    c.drawLine(4,12,10,18,p);c.drawLine(10,18,20,6,p);break;
                case "overview":
                    c.drawLine(4,19,4,11,p);c.drawLine(12,19,12,4,p);c.drawLine(20,19,20,8,p);break;
            }
            c.restoreToCount(save);
        }
    }

    static String length(int seconds){
        if(seconds<0)return "暂无记录";
        if(seconds==0)return "0 分钟";
        if(seconds<60)return seconds+" 秒";
        int mins=seconds/60;
        return (mins>=60?mins/60+" 小时 ":"")+mins%60+" 分";
    }
    static String date(int n){
        LocalDate d=LocalDate.ofEpochDay(n);
        return d.getMonthValue()+"/"+d.getDayOfMonth();
    }
    static String week(int day){return "周"+"一二三四五六日".charAt(LocalDate.ofEpochDay(day).getDayOfWeek().getValue()-1);}

    final class Plot extends View {
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        int range=7,selected=0;
        int[] values=new int[30];
        int date;
        Runnable selection;
        float left,step;
        Plot(){
            super(context);
            setFocusable(true);setClickable(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setOnClickListener(v->choose(selected));
            pen.setTextSize(dp(11.5f));
        }
        void choose(int age){
            selected=Math.max(0,Math.min(range-1,age));
            invalidate();if(selection!=null)selection.run();
        }
        @Override protected void onDraw(Canvas c){
            float width=getWidth(),bottom=getHeight()-dp(26),top=dp(9);
            left=dp(29);step=(width-left-dp(3))/range;
            float maximum=1;
            for(int i=0;i<range;i++)maximum=Math.max(maximum,(float)Math.ceil(values[i]/3600f));
            pen.setTextAlign(Paint.Align.LEFT);pen.setStyle(Paint.Style.FILL);
            for(int i=0;i<=2;i++){
                float y=top+(bottom-top)*i/2;
                pen.setColor(rule);pen.setStrokeWidth(1);c.drawLine(left,y,width,y,pen);
                pen.setColor(secondary);
                float hours=maximum*(2-i)/2;
                c.drawText(hours<1&&hours>0?"30m":hours==(int)hours?(int)hours+"h":hours+"h",0,y+dp(4),pen);
            }
            pen.setTextAlign(Paint.Align.CENTER);
            for(int i=0;i<range;i++){
                int age=range-1-i,v=values[age];
                float x=left+step*(i+.5f),w=Math.min(step*.54f,dp(23))/2;
                float y=bottom-Math.max(dp(3),Math.max(0,v)*(bottom-top)/(maximum*3600));
                pen.setColor(quiet);c.drawRoundRect(x-w,top,x+w,bottom,w,w,pen);
                int tone=age==selected?accent:pick(0xff86b8fb,0xff3c81c8);
                pen.setColor(v<0?rule:v==0?secondary:tone);
                c.drawRoundRect(x-w,y,x+w,bottom,w,w,pen);
                if(age==selected){
                    pen.setColor(tone);c.drawCircle(x,y-dp(4),dp(2.3f),pen);
                }
                if(range==7 || i==0 || i==7 || i==14 || i==21 || i==29){
                    pen.setColor(age==selected?accent:secondary);
                    float dx=Math.max(left+dp(4),Math.min(x,width-dp(16)));
                    c.drawText(range==7?(age==0?"今天":week(date-age)):date(date-age),dx,bottom+dp(19),pen);
                }
            }
            if(isFocused()){
                pen.setColor(accent);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp(1));
                c.drawRoundRect(1,1,width-1,getHeight()-1,dp(8),dp(8),pen);
            }
        }
        @Override public boolean onTouchEvent(MotionEvent event){
            if(step<=0)return false;
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_MOVE){
                choose(range-1-(int)((event.getX()-left)/step));return true;
            }
            if(action==MotionEvent.ACTION_UP){performClick();return true;}
            return action==MotionEvent.ACTION_CANCEL;
        }
        @Override public boolean onKeyDown(int code,KeyEvent e){
            if(code==KeyEvent.KEYCODE_DPAD_LEFT || code==KeyEvent.KEYCODE_DPAD_RIGHT){
                choose(selected+(code==KeyEvent.KEYCODE_DPAD_LEFT?1:-1));return true;
            }
            return super.onKeyDown(code,e);
        }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(SeekBar.class.getName());info.setScrollable(true);
            info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,0,range-1,range-1-selected));
            if(selected>0)info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            if(selected<range-1)info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        }
        @Override public boolean performAccessibilityAction(int action,Bundle args){
            if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD || action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD){
                choose(selected+(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD?-1:1));
                announceForAccessibility(getContentDescription());return true;
            }
            return super.performAccessibilityAction(action,args);
        }
    }
}
