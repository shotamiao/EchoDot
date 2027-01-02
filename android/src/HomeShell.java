package me.echodot.presence;

import android.app.Activity;
import android.graphics.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;

// The only top-level navigator. Each tab owns a stable view and scroll position.
final class HomeShell extends LinearLayout {
    static final int TODAY=0,COMPANION=1,LIFE=2,ME=3;
    private static final String[] LABEL={"今天","陪伴","生活","我的"};
    private static final String[] ICON={"day","chat","life","me"};
    private final FrameLayout[] pages=new FrameLayout[LABEL.length];
    private final TextView[] links=new TextView[LABEL.length];
    private final LinearLayout bar;
    private final Window window;
    private Glass g;
    private int current=TODAY;
    private boolean ime;
    private int safeLeft,safeRight,safeTop,safeBottom;

    HomeShell(Activity host,Glass glass,IntConsumer select){
        super(host);
        g=glass;window=host.getWindow();
        setOrientation(VERTICAL);
        FrameLayout body=new FrameLayout(host);
        addView(body,new LayoutParams(-1,0,1));
        bar=new LinearLayout(host);bar.setTag("primary-navigation");
        addView(bar,new LayoutParams(-1,-2));
        for(int i=0;i<LABEL.length;i++){
            final int index=i;
            FrameLayout page=pages[i]=new FrameLayout(host);
            page.setVisibility(i==TODAY?VISIBLE:GONE);
            if(Build.VERSION.SDK_INT>=28)page.setAccessibilityPaneTitle(LABEL[i]);
            body.addView(page,new FrameLayout.LayoutParams(-1,-1));
            TextView link=links[i]=new TextView(host);
            link.setText(LABEL[i]);link.setTag("nav-"+i);link.setTextSize(12);
            link.setGravity(Gravity.CENTER);link.setMinHeight(g.dp(58));
            link.setCompoundDrawablePadding(g.dp(3));link.setPadding(0,g.dp(7),0,g.dp(6));
            link.setOnClickListener(v->select.accept(index));
            link.setFocusable(true);
            bar.addView(link,new LayoutParams(0,-2,1));
        }
        if(Build.VERSION.SDK_INT>=30){
            window.setDecorFitsSystemWindows(false);
            setOnApplyWindowInsetsListener((v,insets)->{
                Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                Insets input=insets.getInsets(WindowInsets.Type.ime());
                keyboard(insets.isVisible(WindowInsets.Type.ime()));
                int bottom=Math.max(safe.bottom,input.bottom);
                if(safeLeft!=safe.left||safeRight!=safe.right||safeTop!=safe.top||safeBottom!=bottom){
                    safeLeft=safe.left;safeRight=safe.right;safeTop=safe.top;safeBottom=bottom;
                    requestLayout();
                }
                // The shell has already reserved both system and IME space for the WebView.
                return WindowInsets.CONSUMED;
            });
        }else{
            // With adjustResize the legacy decor is already shortened by the keyboard.
            Rect visible=new Rect();
            getViewTreeObserver().addOnGlobalLayoutListener(()->{
                getWindowVisibleDisplayFrame(visible);
                keyboard(getRootView().getHeight()-visible.bottom>g.dp(100));
            });
        }
        style(glass);
    }

    // Android can dispatch insets before the split-screen window is measured at its new width.
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int width=MeasureSpec.getSize(widthSpec);
        int margin=Math.max(0,(width-safeLeft-safeRight-g.dp(640))/2);
        int left=safeLeft+margin,right=safeRight+margin;
        if(left!=getPaddingLeft()||right!=getPaddingRight()||
                safeTop!=getPaddingTop()||safeBottom!=getPaddingBottom()){
            setPadding(left,safeTop,right,safeBottom);
        }
        super.onMeasure(widthSpec,heightSpec);
    }

    FrameLayout page(int index){return pages[index];}
    int current(){return current;}
    void show(int target){
        if(current==target)return;
        pages[current].setVisibility(GONE);
        current=target;
        pages[current].setVisibility(VISIBLE);
        colorLinks();
    }
    private void keyboard(boolean up){
        if(ime==up)return;
        ime=up;bar.setVisibility(up?GONE:VISIBLE);
    }
    void style(Glass glass){
        g=glass;
        setBackgroundColor(g.base);bar.setBackgroundColor(g.soft);
        bar.setPadding(g.dp(6),g.dp(3),g.dp(6),g.dp(3));
        window.setStatusBarColor(Build.VERSION.SDK_INT>=30?0:g.base);
        window.setNavigationBarColor(Build.VERSION.SDK_INT>=30?0:g.soft);
        if(Build.VERSION.SDK_INT>=29)window.setNavigationBarContrastEnforced(false);
        if(Build.VERSION.SDK_INT>=30){
            int flags=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            WindowInsetsController ctrl=window.getDecorView().getWindowInsetsController();
            if(ctrl!=null)ctrl.setSystemBarsAppearance(g.dark?0:flags,flags);
        }else{
            int flags=SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            window.getDecorView().setSystemUiVisibility(g.dark?0:flags);
        }
        colorLinks();
    }
    private void colorLinks(){
        for(int i=0;i<links.length;i++){
            TextView item=links[i];
            boolean active=i==current;
            int tint=active?g.accent:g.secondary;
            item.setSelected(active);item.setTextColor(tint);
            item.setTypeface(active?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
            item.setCompoundDrawablesWithIntrinsicBounds(null,g.icon(ICON[i],23,tint),null,null);
            item.setBackground(g.touch(active?g.quiet:0,16));
        }
    }

    // The toolbar, scroll container and receipt outlive all changes to the list.
    static final class Page extends FrameLayout {
        final LinearLayout header,rows,receipt;
        final FrameLayout body;
        final ScrollView scroll;
        Page(Activity host,FrameLayout container){
            super(host);
            LinearLayout column=new LinearLayout(host);
            column.setOrientation(LinearLayout.VERTICAL);
            addView(column,new LayoutParams(-1,-1));
            header=new LinearLayout(host);header.setGravity(Gravity.CENTER_VERTICAL);
            column.addView(header,new LinearLayout.LayoutParams(-1,-2));
            scroll=new PlannerCalendar.EdgeScroll(host);
            scroll.setVerticalScrollBarEnabled(false);
            body=new FrameLayout(host);
            column.addView(body,new LinearLayout.LayoutParams(-1,0,1));
            body.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
            rows=new LinearLayout(host);rows.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(rows,new ScrollView.LayoutParams(-1,-2));
            receipt=new LinearLayout(host);receipt.setOrientation(LinearLayout.VERTICAL);
            column.addView(receipt,new LinearLayout.LayoutParams(-1,-2));
            container.addView(this,new LayoutParams(-1,-1));
        }
    }
}
