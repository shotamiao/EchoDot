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

// Vector-only surfaces. The glow and interference pattern are static; no
// screenshots, bitmap blur, animation loop, web runtime or font downloads.
final class Glass {
    final Context context;
    final boolean dark;
    final int ink,secondary,accent,soft,edge,rule,base,green,warning,quiet,button,buttonText;
    final float density;
    Glass(Context c,int choice) {
        context=c;
        dark=choice==2 || (choice==0 && (c.getResources().getConfiguration().uiMode &
            Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES);
        density=c.getResources().getDisplayMetrics().density;
        ink=pick(0xff12293f,0xfff0f8ff);
        secondary=pick(0xff4a6175,0xffb1c8df);
        accent=pick(0xff086295,0xff8ddaff);
        green=pick(0xff006954,0xff70ebc7);
        warning=pick(0xff973d22,0xffffbc97);
        soft=pick(0xc9ffffff,0xba33516f);
        edge=pick(0xf5ffffff,0x4faccfe9);
        rule=pick(0x2134577c,0x2fbbd8ff);
        quiet=pick(0x1248678a,0x203eb8e5);
        base=pick(0xffedf4fb,0xff0c1726);
        button=pick(0xff105e8c,0xff99dbff);
        buttonText=pick(Color.WHITE,0xff052436);
    }
    int pick(int a,int b){return dark?b:a;}
    int dp(float d){return Math.round(d*density);}
    static final int SKY=0,PANEL=1,HERO=2,DOCK=3;
    Drawable surface(int type){return new Surface(type);}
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
    private final class Surface extends Base {
        final int kind;
        final RectF area=new RectF();
        final Path boundary=new Path();
        Shader tint,corner,light;
        final Path[] waves;
        final Shader[] line;
        float radius;
        Surface(int type){
            kind=type;
            int lines=kind==HERO?40:0;
            waves=new Path[lines];line=new Shader[lines];
        }
        Shader glow(float x,float y,float size,int color){
            return new RadialGradient(x,y,Math.max(1,size),color,color&0x00ffffff,Shader.TileMode.CLAMP);
        }
        @Override protected void onBoundsChange(Rect b){
            float w=b.width(),h=b.height();
            if(w<=0 || h<=0)return;
            area.set(.6f,.6f,w-.6f,h-.6f);
            if(kind==SKY){
                tint=glow(.04f*w,.07f*h,.85f*w,pick(0x998ee7e4,0x775386ab));
                light=glow(.95f*w,.28f*h,.75f*w,pick(0xa7b5c9ff,0x7d394b94));
                corner=glow(.08f*w,.86f*h,.83f*w,pick(0x89ddd3ff,0x69473274));
                return;
            }
            radius=dp(kind==HERO?27:kind==DOCK?32:23);
            boundary.reset();
            boundary.addRoundRect(area,radius,radius,Path.Direction.CW);
            int start=pick(0xdfffffff,0xeb20384e),end=pick(0xa7ffffff,0xd218293d);
            if(kind==DOCK){start=pick(0xf7ffffff,0xfd23364a);end=pick(0xecf4faff,0xf6152538);}
            if(kind==HERO){start=pick(0xf6f7fffe,0xef123749);end=pick(0xc5e6efff,0xee1e3157);}
            tint=new LinearGradient(0,0,w,h,start,end,Shader.TileMode.CLAMP);
            if(kind!=HERO)return;
            light=glow(.78f*w,.42f*h,.46f*w,pick(0xb288dfff,0x832282ae));
            corner=glow(.99f*w,.61f*h,.33f*w,pick(0xacafb4ff,0x895d4abb));
            for(int i=0;i<waves.length;i++){
                float q=i/(float)(waves.length-1),y=Math.min(h-dp(52),dp(136));
                Path path=waves[i]=new Path();
                path.moveTo(.26f*w,y*(.91f-.13f*q));
                path.cubicTo(.48f*w,y*(.83f+.14f*q),.51f*w,y*(.41f-.53f*q),.715f*w,y*(.5f+.34f*q));
                path.cubicTo(.885f*w,y*(.63f+.47f*q),.92f*w,y*(.19f+.48f*q),1.12f*w,y*(.47f-.09f*q));
                int tone=i%11==0?pick(0xaaffffff,0xaae2fdff):
                    i<20?pick(0x7025b6c6,0x755bedec):pick(0x686470dd,0x7a9e93ff);
                line[i]=new LinearGradient(w*.47f,0,w*.86f,0,tone&0x00ffffff,tone,Shader.TileMode.CLAMP);
            }
        }
        @Override public void draw(Canvas c){
            if(tint==null)return;
            int save=c.save();
            c.translate(getBounds().left,getBounds().top);
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            if(kind==SKY){
                p.setColor(base);c.drawRect(area,p);
                p.setShader(tint);c.drawRect(area,p);
                p.setShader(light);c.drawRect(area,p);
                p.setShader(corner);c.drawRect(area,p);
            } else {
                p.setColor(Color.WHITE);
                p.setShader(tint);c.drawRoundRect(area,radius,radius,p);
                if(kind==HERO){
                    c.save();c.clipPath(boundary);
                    p.setShader(light);c.drawRect(area,p);
                    p.setShader(corner);c.drawRect(area,p);
                    p.setStyle(Paint.Style.STROKE);
                    for(int i=0;i<waves.length;i++){
                        p.setStrokeWidth(density*(i%11==0?1.35f:.68f));
                        p.setShader(line[i]);c.drawPath(waves[i],p);
                    }
                    c.restore();
                }
                p.setShader(null);p.setColor(edge);
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1,density*.9f));
                c.drawRoundRect(area,radius,radius,p);
            }
            c.restoreToCount(save);
        }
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
            float maximum=6;
            for(int i=0;i<range;i++)maximum=Math.max(maximum,6*(float)Math.ceil(values[i]/21600f));
            pen.setTextAlign(Paint.Align.LEFT);pen.setStyle(Paint.Style.FILL);
            for(int i=0;i<=2;i++){
                float y=top+(bottom-top)*i/2;
                pen.setColor(rule);pen.setStrokeWidth(1);c.drawLine(left,y,width,y,pen);
                pen.setColor(secondary);
                c.drawText((int)(maximum*(2-i)/2)+"h",0,y+dp(4),pen);
            }
            pen.setTextAlign(Paint.Align.CENTER);
            for(int i=0;i<range;i++){
                int age=range-1-i,v=values[age];
                float x=left+step*(i+.5f),w=Math.min(step*.54f,dp(23))/2;
                float y=bottom-Math.max(dp(3),Math.max(0,v)*(bottom-top)/(maximum*3600));
                pen.setColor(quiet);c.drawRoundRect(x-w,top,x+w,bottom,w,w,pen);
                int tone=age==selected?accent:pick(0xff4196bc,0xff62bfca);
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
