package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.webkit.WebView;
import android.widget.*;
import java.io.*;
import java.time.LocalDate;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="zh-rCN-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
public class AndroidShellTest {
    private MainActivity app;
    private ActivityController<MainActivity> controller;
    private HomeShell shell;
    private Application context;

    @Before public void setup(){
        // Robolectric replaces the Application between cases, but app singletons can outlive it.
        org.robolectric.util.ReflectionHelpers.setStaticField(LocalMonitor.class,"singleton",null);
        context=RuntimeEnvironment.getApplication();
        context.getSharedPreferences("updates6",0).edit().putBoolean("daily",false).commit();
        RuntimeEnvironment.setFontScale(1f);
    }
    private void launch(Intent intent){
        controller=Robolectric.buildActivity(MainActivity.class,intent).create().start().resume().visible();
        app=controller.get();
        assertFalse("Unexpected close on launch",app.isFinishing());
        assertTrue((app.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
        shell=(HomeShell)((ViewGroup)app.findViewById(android.R.id.content)).getChildAt(0);
        assertNotNull(shell);layout();
    }
    @After public void close(){if(controller!=null)controller.pause().stop().destroy();}
    private int width=390,height=844;
    private void layout(){
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        float density=app.getResources().getDisplayMetrics().density;
        int w=Math.round(width*density),h=Math.round(height*density);
        shell.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        shell.layout(0,0,w,h);
    }
    private void shot(String name)throws IOException{
        layout();
        Bitmap image=Bitmap.createBitmap(shell.getWidth(),shell.getHeight(),Bitmap.Config.ARGB_8888);
        shell.draw(new Canvas(image));
        try(FileOutputStream out=new FileOutputStream(new File(System.getProperty("shell.artifacts"),name+".png"))){
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out));
        }finally{image.recycle();}
    }
    private void tap(String tag){
        View item=shell.findViewWithTag(tag);assertNotNull(tag,item);
        assertTrue(tag,item.isShown());assertTrue(tag,item.performClick());layout();
    }
    private TextView named(View node,String label){
        if(node instanceof TextView&&label.contentEquals(((TextView)node).getText()))return (TextView)node;
        if(node instanceof ViewGroup){
            ViewGroup group=(ViewGroup)node;
            for(int i=0;i<group.getChildCount();i++){
                TextView found=named(group.getChildAt(i),label);if(found!=null)return found;
            }
        }
        return null;
    }
    private void press(String label){
        TextView button=named(shell.page(shell.current()),label);
        assertNotNull(label,button);assertTrue(label,button.isShown());
        assertTrue(label,button.performClick());layout();
    }

    @Test public void oneShellKeepsTheOriginalWebDocumentAndScrollContainers()throws Exception{
        launch(new Intent(Intent.ACTION_MAIN));
        assertEquals(0,shell.current());
        assertEquals(0,shell.page(1).getChildCount());
        LinearLayout nav=shell.findViewWithTag("primary-navigation");
        assertEquals(4,nav.getChildCount());
        for(int i=0;i<4;i++)assertEquals(new String[]{"今天","陪伴","生活","我的"}[i],((TextView)nav.getChildAt(i)).getText().toString());
        HomeShell.Page home=(HomeShell.Page)shell.page(0).getChildAt(0);
        ScrollView scroll=home.scroll;
        tap("day2");assertSame(scroll,home.scroll);
        tap("nav-1");assertEquals(1,shell.current());
        WebView chat=(WebView)shell.page(1).getChildAt(0);
        ShadowWebView browser=Shadows.shadowOf(chat);
        Object document=browser.getLastLoadDataWithBaseURL();
        assertNotNull(document);assertTrue(chat.getSettings().getBlockNetworkLoads());
        assertFalse(chat.getSettings().getAllowFileAccess());
        assertFalse(chat.getSettings().getAllowContentAccess());
        tap("nav-2");assertFalse(chat.isShown());
        press("记录");press("工具");press("计划");
        tap("nav-3");press("本机状态");assertTrue(app.inDeviceDetail());
        app.onBackPressed();layout();
        assertEquals(3,shell.current());assertFalse(app.inDeviceDetail());
        tap("nav-0");assertSame(scroll,home.scroll);
        tap("nav-1");assertSame(chat,shell.page(1).getChildAt(0));
        assertSame(document,browser.getLastLoadDataWithBaseURL());
        assertTrue(chat.isShown());assertFalse(browser.wasDestroyCalled());
        assertSame(nav,shell.findViewWithTag("primary-navigation"));
        assertNull(Shadows.shadowOf(app).getNextStartedActivity());
        controller.pause().stop().restart().start().resume().visible();layout();
        assertSame(document,browser.getLastLoadDataWithBaseURL());
        close();controller=null;assertTrue(browser.wasDestroyCalled());
    }

    @Test public void nativePagesWithLocalFixtures()throws Exception{
        launch(new Intent(Intent.ACTION_MAIN));
        try(LifeStore store=app.openStore()){
            String date=LocalDate.now().toString();
            for(String title:new String[]{"去公园散步","整理旅行照片","回复小林的消息"}){
                String[] row=LifeStore.fresh(3,date,"");
                row[2]=title;store.save(row);
            }
            String[] row=LifeStore.fresh(1,date,"");row[2]="傍晚的天空";row[3]="看见了很漂亮的晚霞。";store.save(row);
        }
        app.refresh();shot("today");
        tap("nav-2");shot("life");press("工具");shot("tools");
        tap("nav-3");shot("me");
        press("设置与外观");tap("appearance2");app.onBackPressed();layout();
        assertEquals("monitor preference",2,LocalMonitor.get(app).prefs.getInt("theme",-1));
        assertEquals("application preference",2,app.getSharedPreferences("local_monitor",0).getInt("theme",-1));
        assertTrue("Shell still uses the light palette",app.shellGlass().dark);
        shot("me-dark");tap("nav-0");shot("today-dark");
    }
    @Test public void decodeEveryVectorInTheInstalledTrial()throws Exception{
        for(java.lang.reflect.Field icon:R.drawable.class.getDeclaredFields()){
            if(icon.getName().startsWith("ic_"))assertNotNull(icon.getName(),context.getDrawable(icon.getInt(null)));
        }
    }
    @Test public void installedTrialCanReadItsBundledStorageAndChat()throws Exception{
        assertEquals("me.echodot.presence.trial",context.getPackageName());
        assertEquals("life",context.getResources().getResourceEntryName(R.raw.life));
        assertEquals("studio",context.getResources().getResourceEntryName(R.raw.studio));
        try(LifeStore local=new LifeStore(context)){
            assertEquals("0",local.record("mobileBadge")[0]);
        }
    }
    @Test public void nativeInsetsAndNotificationUpdatesKeepTheirControls(){
        launch(new Intent(Intent.ACTION_MAIN));
        View nav=shell.findViewWithTag("primary-navigation");
        WindowInsets ime=new WindowInsets.Builder().setInsets(WindowInsets.Type.ime(),Insets.of(0,0,0,600))
            .setVisible(WindowInsets.Type.ime(),true).build();
        shell.dispatchApplyWindowInsets(ime);
        assertEquals(View.GONE,nav.getVisibility());
        shell.dispatchApplyWindowInsets(new WindowInsets.Builder().setVisible(WindowInsets.Type.ime(),false).build());
        assertEquals(View.VISIBLE,nav.getVisibility());
        HomeShell.Page home=(HomeShell.Page)shell.page(0).getChildAt(0);
        assertTrue(home.header.getChildAt(2).performClick());layout();
        NoticeCenter inbox=(NoticeCenter)ShadowDialog.getLatestDialog();
        assertTrue(inbox.isShowing());
        View title=named(inbox.getWindow().getDecorView(),"通知中心");
        assertNotNull(title);
        inbox.render();layout();
        assertSame("The notification toolbar should survive updates",title,named(inbox.getWindow().getDecorView(),"通知中心"));
        inbox.dismiss();
    }
    @Test public void sharedTextIsOnlyADraftAndUndoRemainsReachable(){
        launch(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"分享的离线文字"));
        Dialog quick=ShadowDialog.getLatestDialog();
        assertTrue(quick.isShowing());
        View form=quick.getWindow().getDecorView();
        assertNotNull(named(form,"分享的离线文字"));
        assertNull(named(shell,"分享的离线文字"));
        assertTrue(named(form,"保存快记").performClick());layout();
        assertNotNull(named(shell,"分享的离线文字"));
        TextView undo=named(shell,"撤销");
        assertNotNull(undo);
        Rect floating=new Rect(),receipt=new Rect();
        assertTrue(shell.findViewWithTag("create").getGlobalVisibleRect(floating));
        assertTrue(((View)undo.getParent()).getGlobalVisibleRect(receipt));
        assertFalse("FAB overlaps receipt",Rect.intersects(floating,receipt));
        assertTrue(undo.performClick());layout();
        assertNull(named(shell,"分享的离线文字"));
    }
    @Test public void guardLockedEntriesBeforeRevealingAnyNativeOrWebContent(){
        context.getSharedPreferences("private_gate",0).edit().putInt("modules",PrivateActivity.NOTES|PrivateActivity.FINANCE).commit();
        launch(new Intent(Intent.ACTION_MAIN));
        tap("nav-2");press("记录");
        assertNull(named(shell.page(2),"收件箱"));
        press("工具");press("账本");
        assertNull(Shadows.shadowOf(app).getNextStartedActivity());
    }
    @Test public void oneRendererFailureCannotStackASecondWebView(){
        launch(new Intent(Intent.ACTION_MAIN));
        tap("nav-1");
        FrameLayout chat=shell.page(1);
        WebView old=(WebView)chat.getChildAt(0);
        assertTrue(old.getWebViewClient().onRenderProcessGone(old,null));layout();
        assertTrue(Shadows.shadowOf(old).wasDestroyCalled());
        assertEquals(1,chat.getChildCount());
        tap("nav-0");tap("nav-1");
        if(!(chat.getChildAt(0) instanceof WebView))chat.getChildAt(0).performClick();
        layout();assertEquals(1,chat.getChildCount());
        assertTrue(chat.getChildAt(0) instanceof WebView);
    }
    @Test public void reenteringRetainedChatStillRequiresPermission(){
        launch(new Intent(Intent.ACTION_MAIN));tap("nav-1");
        View original=shell.page(1).getChildAt(0);
        tap("nav-3");
        context.getSharedPreferences("private_gate",0).edit().putInt("modules",PrivateActivity.CHAT).commit();
        app.lockNow();layout();tap("nav-1");
        assertFalse(original.isShown());assertEquals(3,shell.current());
        assertFalse(Shadows.shadowOf((WebView)original).wasDestroyCalled());
    }
    @Test public void checkInNotificationUsesTheExistingDocument(){
        launch(new Intent(Intent.ACTION_MAIN));tap("nav-1");
        WebView web=(WebView)shell.page(1).getChildAt(0);
        web.getWebViewClient().onPageFinished(web,"https://journal.invalid/");
        Object document=Shadows.shadowOf(web).getLastLoadDataWithBaseURL();
        tap("nav-2");app.openCheckIn("checkin:1234567890abcdef1234567890abcdef");layout();
        assertTrue(web.isShown());
        assertSame(document,Shadows.shadowOf(web).getLastLoadDataWithBaseURL());
        assertTrue(Shadows.shadowOf(web).getLastEvaluatedJavascript().contains("checkin:1234567890abcdef1234567890abcdef"));
        app.leaveCompanion("");layout();assertEquals(2,shell.current());
        assertNull(Shadows.shadowOf(app).getNextStartedActivity());
    }
    @Test public void lockedLastRecordsPageNeverBlocksPlansAndTools(){
        launch(new Intent(Intent.ACTION_MAIN));
        tap("nav-2");press("记录");tap("nav-0");
        context.getSharedPreferences("private_gate",0).edit().putInt("modules",PrivateActivity.NOTES).commit();
        app.lockNow();layout();tap("nav-2");
        assertEquals(2,shell.current());
        assertNotNull(named(shell.page(2),"待办"));
        assertNull(named(shell.page(2),"收件箱"));
        press("工具");assertNotNull(named(shell.page(2),"课程表"));
        press("记录");assertNull(named(shell.page(2),"收件箱"));
    }
    @Test public void splitScreenResizeAfterInsetsDoesNotKeepTabletMargins(){
        launch(new Intent(Intent.ACTION_MAIN));
        width=800;layout();
        shell.dispatchApplyWindowInsets(new WindowInsets.Builder().setInsets(
            WindowInsets.Type.systemBars(),Insets.of(12,18,12,25)).build());
        layout();width=320;layout();
        assertEquals(12,shell.getPaddingLeft());assertEquals(12,shell.getPaddingRight());
        assertEquals(18,shell.getPaddingTop());assertEquals(25,shell.getPaddingBottom());
        for(int i=0;i<4;i++)assertTrue(shell.findViewWithTag("nav-"+i).getWidth()>=app.shellGlass().dp(48));
    }
    @Test public void rotatedAndNarrowLayoutsKeepAllFourTouchTargets()throws IOException{
        launch(new Intent(Intent.ACTION_MAIN));
        for(int dp:new int[]{320,800}){
            width=dp;height=dp==320?640:1024;layout();
            shell.dispatchApplyWindowInsets(new WindowInsets.Builder().build());layout();
            for(int i=0;i<4;i++){
                View item=shell.findViewWithTag("nav-"+i);
                assertTrue(item.isShown()&&item.getWidth()>=app.shellGlass().dp(48));
                assertTrue(item.getHeight()>=app.shellGlass().dp(48));
            }
            assertTrue(shell.page(0).getWidth()<=app.shellGlass().dp(640));
            shot(dp==320?"narrow":"tablet");
        }
    }
    @Test public void longAgendaKeepsReadingPositionAndSelectionAfterTabChanges(){
        launch(new Intent(Intent.ACTION_MAIN));
        try(LifeStore store=app.openStore()){
            for(int i=0;i<20;i++){
                String[] row=LifeStore.fresh(3,LocalDate.now().toString(),"");
                row[2]="待办 "+i;store.save(row);
            }
        }
        app.refresh();layout();
        HomeShell.Page home=(HomeShell.Page)shell.page(0).getChildAt(0);
        home.scroll.scrollTo(0,780);layout();
        assertEquals(780,home.scroll.getScrollY());
        tap("nav-1");tap("nav-2");press("记录");tap("nav-0");
        assertEquals(780,home.scroll.getScrollY());
        tap("nav-2");assertNotNull(named(shell.page(2),"收件箱"));
        tap("nav-0");assertEquals(780,home.scroll.getScrollY());
    }
    @Test public void notificationAndAppLockCannotRevealTheWorkspaceBeforeVerification(){
        context.getSharedPreferences("private_gate",0).edit().putBoolean("enabled",true).commit();
        controller=Robolectric.buildActivity(MainActivity.class,new Intent(LifeReminder.OPEN)).create().start().resume().visible();
        app=controller.get();
        assertTrue((app.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
        assertNull(app.getWindow().getDecorView().findViewWithTag("primary-navigation"));
        assertFalse(app.accessible());
    }
    @Test public void exportedEntryCannotSupplyPrivateFileExtras(){
        launch(new Intent(Intent.ACTION_MAIN).putExtra("sharedFiles","untrusted").putExtra("quickText","untrusted"));
        assertFalse(app.getIntent().hasExtra("sharedFiles"));
        assertEquals(0,shell.current());
        assertNull(ShadowDialog.getLatestDialog());
    }
    @Test public void blockedChatDoesNotCreateOrRevealTheWebView(){
        context.getSharedPreferences("private_gate",0).edit().putInt("modules",PrivateActivity.CHAT).commit();
        launch(new Intent(Intent.ACTION_MAIN));
        tap("nav-1");
        assertEquals(0,shell.page(1).getChildCount());
        assertFalse(shell.page(1).isShown());
    }
}
