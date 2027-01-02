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
        ink=pick(0xff192322,0xfff1f6f5);
        secondary=pick(0xff566563,0xffafbfbc);
        accent=c.getColor(dark?R.color.shell_accent_dark:R.color.shell_accent);
        green=pick(0xff08734b,0xff67db9a);
        warning=pick(0xffbb3026,0xffff8982);
        soft=pick(0xffffffff,0xff1c2525);
        edge=pick(0xffd5dedc,0xff404c4a);
        rule=pick(0xffe2e8e7,0xff34403f);
        quiet=pick(0xffd9f2ee,0xff183e3b);
        base=c.getColor(dark?R.color.shell_base_dark:R.color.shell_base);
        button=accent;
        buttonText=pick(Color.WHITE,0xff082724);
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
        return new RippleDrawable(ColorStateList.valueOf(pick(0x22006d65,0x3472dcd0)),
            body,fill(Color.WHITE,radius,0));
    }
    private abstract class Base extends Drawable {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override public void setAlpha(int a){p.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    Drawable icon(String name,int size,int color){
        final int asset;
        switch(name){
            case "day":asset=R.drawable.ic_calendar_days;break;
            case "chat":asset=R.drawable.ic_message_circle;break;
            case "life":asset=R.drawable.ic_layout_grid;break;
            case "me":asset=R.drawable.ic_user_round;break;
            case "plus":asset=R.drawable.ic_plus;break;
            case "bell":asset=R.drawable.ic_bell;break;
            case "search":asset=R.drawable.ic_search;break;
            case "back":asset=R.drawable.ic_chevron_left;break;
            case "next":asset=R.drawable.ic_chevron_right;break;
            case "more":asset=R.drawable.ic_ellipsis;break;
            case "task":asset=R.drawable.ic_list_checks;break;
            case "book":asset=R.drawable.ic_book_open;break;
            case "inbox":asset=R.drawable.ic_inbox;break;
            case "note":asset=R.drawable.ic_notebook_pen;break;
            case "done":asset=R.drawable.ic_circle_check;break;
            case "plan":asset=R.drawable.ic_target;break;
            case "clock":asset=R.drawable.ic_clock;break;
            case "todo":asset=R.drawable.ic_circle;break;
            case "ring":asset=R.drawable.ic_bell_dot;break;
            case "edit":asset=R.drawable.ic_square_pen;break;
            case "overview":asset=R.drawable.ic_chart_no_axes_column;break;
            case "shield":asset=R.drawable.ic_shield;break;
            case "attach":asset=R.drawable.ic_paperclip;break;
            case "screen":asset=R.drawable.ic_monitor_smartphone;break;
            case "settings":asset=R.drawable.ic_settings;break;
            case "lock":asset=R.drawable.ic_lock;break;
            case "cloud":asset=R.drawable.ic_cloud;break;
            case "exchange":asset=R.drawable.ic_arrow_left_right;break;
            case "storage":asset=R.drawable.ic_hard_drive;break;
            default:return new Symbol(name,size,color);
        }
        Drawable vector=context.getDrawable(asset).mutate();
        vector.setTint(color);
        final int px=dp(size);
        return new InsetDrawable(vector,0){
            @Override public int getIntrinsicWidth(){return px;}
            @Override public int getIntrinsicHeight(){return px;}
        };
    }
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
                case "battery":
                    c.drawRoundRect(1.8f,6,19,18,2.3f,2.3f,p);c.drawLine(22,10,22,14,p);
                    p.setStyle(Paint.Style.FILL);c.drawRoundRect(4.5f,8.7f,12,15.3f,1,1,p);break;
                case "audio":
                    c.drawArc(3,3,21,21,180,180,false,p);c.drawRoundRect(3,12,8,20,2,2,p);
                    c.drawRoundRect(16,12,21,20,2,2,p);break;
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
