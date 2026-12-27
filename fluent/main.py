import sys
import os
import traceback
import ctypes
from datetime import datetime
from PyQt5.QtCore import QLocale, QSettings, Qt
from PyQt5.QtWidgets import QApplication, QSystemTrayIcon, QMenu, QMessageBox
from PyQt5.QtGui import QIcon, QKeySequence, QColor
from PyQt5.QtWidgets import QShortcut
from core import Core, BIN
from life import Today, Collection, editor
from widgets_echo import f, I, Sheet
from PyQt5.QtCore import QTimer

TEST = '--smoke' in sys.argv
if TEST:
    ctypes.windll.kernel32.SetErrorMode(0x8003)
    from PyQt5.QtCore import qInstallMessageHandler, QtFatalMsg
    sys.stderr = open('EchoDot-smoke.log','w',encoding='utf8',buffering=1)
    def capture(level,context,message):
        print(message,file=sys.stderr)
        if level==QtFatalMsg:
            os._exit(20)
    qInstallMessageHandler(capture)


class Window(f.FluentWindow):
    def __init__(self):
        super().__init__()
        if TEST:
            self.setAttribute(Qt.WA_DontShowOnScreen, True)
        self.setMicaEffectEnabled(False)
        self.setCustomBackgroundColor(QColor('#eef3f2'),QColor('#182326'))
        self.setWindowTitle('回响   EchoDot')
        self.setWindowIcon(QIcon(str(BIN/'logo.ico')))
        self.setMinimumSize(744,580)
        available = QApplication.primaryScreen().availableGeometry()
        self.resize(min(1120,available.width()-24),min(780,available.height()-24))
        self.settings = None if TEST else QSettings('EchoDot','Fluent')
        self.tray = QSystemTrayIcon(self.windowIcon(),self)
        if not TEST and self.tray.isSystemTrayAvailable():
            menu = QMenu(self)
            menu.addAction('打开回响',self.reveal)
            menu.addAction('退出',QApplication.quit)
            self.tray.setContextMenu(menu)
            self.tray.setToolTip('回响 EchoDot')
            self.tray.activated.connect(lambda r:self.reveal() if r==QSystemTrayIcon.Trigger else None)
            self.tray.messageClicked.connect(self.reveal)
            self.tray.show()
        self.core = Core(TEST,self.notify)
        self.theme_index = 0 if TEST else int(self.settings.value('color',int(self.core.call('device')[0][2])))
        self.apply_theme(self.theme_index)
        self.pages = {}
        nav = self.navigationInterface
        # FluentWindow gallery navigation pattern. Upstream revision in THIRD_PARTY.md.
        nav.setExpandWidth(180)
        nav.setMinimumExpandWidth(955)
        nav.setReturnButtonVisible(True)
        from chat import Chat
        from settings import Devices, Settings
        self.add(Today(self),I.HOME,'今天')
        self.add(Chat(self),I.CHAT,'AI 陪伴')
        nav.addItem(routeKey='capture',icon=I.ADD,text='快速记录',
                    onClick=self.quick_capture,selectable=False,tooltip='快速记录  Ctrl+K')
        nav.addSeparator()
        nav.addItemHeader('生活')
        self.add(Collection(self,'tasks','待办与计划','345',[
            ('全部','3','*'),('未完成','3','0'),('已完成','3','1'),('计划','45','*'),('习惯','habits','*')]),I.CHECKBOX,'待办与计划')
        self.add(Collection(self,'calendar','日程','6',[]),I.CALENDAR,'日程')
        self.add(Collection(self,'journal','记录','012',[
            ('全部','012','*'),('随记','0','*'),('日记','1','*'),('备忘','2','*')]),I.LIBRARY,'记录')
        self.add(Devices(self),I.IOT,'设备',True)
        self.add(Settings(self),I.SETTING,'设置',True)
        if self.width()>=955:
            nav.expand(False)
        self.previous = self.pages['today']
        self.positions = {}
        self.stackedWidget.currentChanged.connect(self.enter_page)
        self.refresh()
        self.timer = QTimer(self)
        self.timer.timeout.connect(self.tick)
        self.timer.start(30000)
        QShortcut(QKeySequence('Ctrl+N'),self,activated=lambda:editor(self))
        QShortcut(QKeySequence('Ctrl+1'),self,activated=lambda:self.go('today'))
        QShortcut(QKeySequence('Ctrl+2'),self,activated=lambda:self.go('chat'))
        QShortcut(QKeySequence('Ctrl+K'),self,activated=self.quick_capture)
        QShortcut(QKeySequence('Alt+Left'),self,activated=self.back)
        QShortcut(QKeySequence('F5'),self,activated=self.refresh)

    def back(self):
        self.navigationInterface.panel.returnButton.click()

    def quick_capture(self):
        self.go('today')
        self.pages['today'].capture.setFocus()

    def enter_page(self):
        previous = self.previous
        self.positions[previous] = previous.scroll.verticalScrollBar().value()
        page = self.previous = self.stackedWidget.currentWidget()
        # The chat already owns its viewport, including a search hit or a live reply.
        if page is self.pages['chat'] and page.group is not None:
            page.update_connection()
        else:
            page.refresh()
            if page in self.positions:
                QTimer.singleShot(0,lambda:page.scroll.verticalScrollBar().setValue(self.positions[page]))
        if page is self.pages['chat']:
            page.input.setFocus()

    def apply_theme(self,i):
        self.theme_index = i
        f.setTheme([f.Theme.AUTO,f.Theme.LIGHT,f.Theme.DARK][i], save=False)
        if self.settings:
            self.settings.setValue('color',i)

    def reveal(self):
        self.showNormal()
        self.raise_()
        self.activateWindow()

    def notify(self,title,body):
        if self.tray.isVisible() and self.tray.supportsMessages():
            self.tray.showMessage(title,body)
            return 1
        return 0

    def closeEvent(self,event):
        if self.tray.isVisible():
            self.hide()
            event.ignore()
        else:
            event.accept()
            QApplication.quit()

    def add(self,page,glyph,text,bottom=False):
        self.pages[page.objectName()] = page
        self.addSubInterface(page,glyph,text,f.NavigationItemPosition.BOTTOM if bottom else f.NavigationItemPosition.TOP)

    def go(self,key):
        self.switchTo(self.pages[key])
        if key=='chat':
            self.pages[key].input.setFocus()

    def tick(self):
        page = self.stackedWidget.currentWidget()
        self.pages['chat'].care.tick(datetime.now(),blocked=bool(QApplication.activeModalWidget()))
        if self.isVisible() and page.objectName() in ('today','devices') and not any(d.isVisible() for d in self.findChildren(Sheet)):
            focus = QApplication.focusWidget()
            if not focus or not isinstance(focus,(f.LineEdit,f.PlainTextEdit)):
                if not any(x.text() for x in page.findChildren(f.LineEdit)):
                    self.refresh()

    def changed(self):
        self.refresh()
        if not TEST and self.core.call('local')[0][1]=='1':
            self.core.call('syncNow')

    def refresh(self):
        self.stackedWidget.currentWidget().refresh()

    def message(self,text,error=False):
        fn = f.InfoBar.error if error else f.InfoBar.success
        fn('',text,parent=self,position=f.InfoBarPosition.TOP,duration=3600)


def run():
    if not TEST:
        kernel = ctypes.WinDLL('kernel32', use_last_error=True)
        kernel.CreateMutexW.restype = ctypes.c_void_p
        mutex = kernel.CreateMutexW(None,False,'Local\\EchoDotPersonalPresence_preview')
        if mutex and ctypes.get_last_error()==183:
            user = ctypes.windll.user32
            user.FindWindowW.restype = ctypes.c_void_p
            h = user.FindWindowW(None,'回响   EchoDot')
            if h:
                user.ShowWindow(ctypes.c_void_p(h),9)
                user.SetForegroundWindow(ctypes.c_void_p(h))
                return
            if '/background' in sys.argv:
                return
            app = QApplication(sys.argv)
            QMessageBox.information(None,'回响','请先从系统托盘退出正在运行的 EchoDot，再打开新版。')
            return
    QApplication.setAttribute(Qt.AA_EnableHighDpiScaling)
    QApplication.setAttribute(Qt.AA_UseHighDpiPixmaps)
    app = QApplication(sys.argv)
    QLocale.setDefault(QLocale(QLocale.Chinese,QLocale.China))
    translator = f.FluentTranslator(QLocale())
    app.installTranslator(translator)
    f.setFontFamilies(['Microsoft YaHei UI','Segoe UI'])
    f.setThemeColor('#13766e',save=False)
    try:
        w = Window()
    except Exception as e:
        if TEST:
            raise
        QMessageBox.critical(None,'无法启动回响',str(e))
        return
    from PyQt5 import sip
    def shutdown():
        w.timer.stop()
        try:
            w.pages['chat'].flush_draft()
        except (ValueError,RuntimeError):
            if TEST:
                raise
            warning = QMessageBox(QMessageBox.Warning,'草稿未保存','本机保存失败。退出前可以复制草稿。',parent=w)
            copy = warning.addButton('复制后退出',QMessageBox.AcceptRole)
            warning.addButton('直接退出',QMessageBox.RejectRole)
            warning.exec_()
            if warning.clickedButton()==copy:
                QApplication.clipboard().setText(w.pages['chat'].input.toPlainText())
        w.tray.hide()
        w.core.lib.endEcho()
        sip.delete(w)
    def report(t,value,tb):
        if TEST:
            traceback.print_exception(t,value,tb)
            os._exit(2)
        w.message(str(value) if t==ValueError else '操作未完成，请刷新页面后重试。',True)
    sys.excepthook = report
    if TEST:
        from smoke import verify
        try:
            verify(w)
        finally:
            shutdown()
        print('PASS',file=sys.stderr)
        return
    if '/background' not in sys.argv or not w.tray.isVisible():
        w.show()
    app.exec_()
    shutdown()


if __name__=='__main__':
    if TEST:
        try:
            run()
        except Exception:
            traceback.print_exc()
            sys.exit(1)
    else:
        run()
