"""A local companion activity. Its only timer updates the two clocks."""
import re
import time
from PyQt5.QtCore import Qt, QTimer, QRectF, QPointF
from PyQt5.QtGui import QPainter, QPainterPath, QPen, QPixmap, QColor
from PyQt5.QtWidgets import QWidget
from core import AVATAR
from widgets_echo import f, button, combo, label, layout, row, colors


def quiet_command(text,name=''):
    """Only a standalone request can start or end an activity without a preview."""
    text = text.strip()
    if name:
        text = re.sub('^'+re.escape(name)+r'[，,、\s]+','',text,count=1)
    text = re.sub(r'[。！？!?~～]+$','',text).strip()
    if re.fullmatch(r'(?:请你?|能不能|可以)?(?:开启|进入|开始|切换到)?'
                    r'(?:安静陪伴(?:模式)?|(?:安静|静静)地?陪[着伴]?我|陪我安静)'
                    r'(?:一会儿?|一下)?(?:吧|吗|好吗)?',text):
        return 'start'
    if re.fullmatch(r'请?(?:退出|结束|关闭|停止)安静陪伴(?:模式)?吧?',text):
        return 'end'
    if text in ('可以继续聊天了','我们继续聊天吧','继续聊天吧'):
        return 'resume'


class QuietPortrait(QWidget):
    """Draw the existing companion with an open book or silent headphones."""
    def __init__(self,size):
        super().__init__()
        self.setFixedSize(size,size)
        self.pic = QPixmap(str(AVATAR))
        self.music = False

    def paintEvent(self,event):
        p = QPainter(self)
        p.setRenderHints(QPainter.Antialiasing | QPainter.SmoothPixmapTransform)
        p.scale(self.width()/100,self.height()/100)
        p.save()
        clip = QPainterPath()
        clip.addRoundedRect(QRectF(9,7,82,82),16,16)
        p.setClipPath(clip)
        p.drawPixmap(9,7,82,82,self.pic)
        p.restore()
        if self.music:
            p.setPen(QPen(QColor('#453374'),5,Qt.SolidLine,Qt.RoundCap))
            p.drawArc(QRectF(8,6,84,100),0,180*16)
            p.setBrush(QColor('#b4a8fa'))
            for x in (4,84):
                p.drawRoundedRect(QRectF(x,49,12,23),6,6)
        else:
            p.setPen(QPen(QColor('#397a78'),2.5,Qt.SolidLine,Qt.RoundCap))
            p.setBrush(QColor('#fff9e8'))
            for side in (-1,1):
                p.save()
                p.translate(50,95)
                p.scale(side,1)
                page = QPainterPath(QPointF(0,0))
                page.quadTo(15,-7,36,-5)
                page.lineTo(36,-29)
                page.quadTo(15,-31,0,-23)
                page.closeSubpath()
                p.drawPath(page)
                for y in (-17,-11):
                    p.drawLine(8,y,27,y-3)
                p.restore()


class QuietPanel(f.SimpleCardWidget):
    minutes = (0,25,45,60)

    def __init__(self,owner,end):
        super().__init__()
        self.end = end
        self.timer = QTimer(self)
        self.timer.timeout.connect(self.tick)
        self.portrait = QuietPortrait(54)
        self.clock = label('',16,True)
        self.activity = combo(['读书','听歌'])
        self.activity.setAccessibleName('角色活动（静音）')
        self.duration = combo(['不限时','25 分钟','45 分钟','60 分钟'])
        self.duration.setAccessibleName('从开始时算起的陪伴时长')
        self.duration.setToolTip('从本次开始时算起，到时自动结束，不提醒')
        self.float_btn = button('桌面小窗',self.toggle_window)
        self.end_btn = button('结束',end,kind='quiet')
        box = layout(self,gap=6)
        box.setContentsMargins(14,8,14,8)
        box.addWidget(row(self.portrait,self.clock,None,self.activity,self.duration,
                          self.float_btn,self.end_btn,gap=8))
        self.mini = QWidget(None,Qt.Tool | Qt.WindowStaysOnTopHint | Qt.WindowCloseButtonHint)
        owner.destroyed.connect(self.mini.deleteLater)
        self.mini.setAttribute(Qt.WA_ShowWithoutActivating)
        self.mini.setFixedSize(190,172)
        mini = layout(self.mini,gap=8,margin=12)
        self.mini_portrait = QuietPortrait(108)
        self.mini_clock = label('',17,True)
        mini.addWidget(self.mini_portrait,0,Qt.AlignCenter)
        mini.addWidget(self.mini_clock,0,Qt.AlignCenter)
        self.activity.currentIndexChanged.connect(self.update_activity)
        self.duration.currentIndexChanged.connect(self.tick)
        f.qconfig.themeChangedFinished.connect(self.update_theme)
        self.update_theme()
        self.hide()

    def update_activity(self):
        self.mini.setWindowTitle(self.name+' · '+self.activity.currentText()+'（静音）')
        for pic in (self.portrait,self.mini_portrait):
            pic.music = self.activity.currentIndex()==1
            pic.update()

    def start(self,name):
        self.name = name
        self.started = time.monotonic()
        self.duration.setCurrentIndex(0)
        self.activity.setCurrentIndex(0)
        self.update_activity()
        self.show()
        self.timer.start(1000)
        self.tick()

    def stop(self):
        self.timer.stop()
        self.mini.hide()
        self.hide()

    def update_theme(self):
        bg = colors('#eef6f5','#1b3033')
        self.mini.setStyleSheet('background:'+bg.name()+';')

    def toggle_window(self):
        self.mini.setVisible(not self.mini.isVisible())

    def tick(self):
        if not self.timer.isActive():
            return
        elapsed = int(time.monotonic()-self.started)
        limit = self.minutes[self.duration.currentIndex()]*60
        if limit and elapsed>=limit:
            self.end()
            return
        minutes,seconds = divmod(limit-elapsed if limit else elapsed,60)
        value = ('剩余 ' if limit else '已陪伴 ')+f'{minutes:02}:{seconds:02}'
        for clock in (self.clock,self.mini_clock):
            clock.setText(value)
            clock.setAccessibleName(value)
