from PyQt5.QtCore import Qt, QRectF, QPointF
from PyQt5.QtGui import QColor, QFont, QPainter, QPainterPath, QPen, QLinearGradient
from PyQt5.QtWidgets import QWidget, QVBoxLayout, QHBoxLayout, QFrame, QDialog
import qfluentwidgets as f
from qfluentwidgets import FluentIcon as I


def colors(light, dark):
    return QColor(dark if f.isDarkTheme() else light)


def layout(w=None, horizontal=False, gap=10, margin=0):
    box = (QHBoxLayout if horizontal else QVBoxLayout)(w)
    box.setSpacing(gap)
    box.setContentsMargins(margin, margin, margin, margin)
    return box


def row(*items, gap=10):
    w = QWidget()
    box = layout(w, True, gap)
    for x in items:
        if x is None:
            box.addStretch()
        elif isinstance(x, tuple):
            box.addWidget(*x)
        else:
            box.addWidget(x)
    return w


def column(gap=10, panel=False):
    w = f.SimpleCardWidget() if panel else QWidget()
    b = layout(w, gap=gap)
    if panel:
        b.setContentsMargins(20, 16, 20, 16)
        w.setBorderRadius(12)
    return w, b


def label(text, size=14, bold=False, muted=False, wrap=False):
    w = f.BodyLabel()
    w.setTextFormat(Qt.PlainText)
    w.setText(str(text))
    f.setFont(w, size, QFont.DemiBold if bold else QFont.Normal)
    if muted:
        w.setTextColor(QColor('#556570'), QColor('#b4c4cb'))
    if wrap:
        w.setWordWrap(True)
        w.setMinimumWidth(1)
    return w


def icon(i, size=18):
    w = f.IconWidget(i)
    w.setFixedSize(size, size)
    return w


def avatar(size,picture):
    # Render the original pixmap at device scale; let Fluent round its corners.
    w = f.ImageLabel()
    w.setImage(picture)
    w.setFixedSize(size,size)
    w.setBorderRadius(*([size//3]*4))
    return w


def button(text, fn, glyph=None, kind='normal'):
    cls = {'primary':f.PrimaryPushButton, 'quiet':f.TransparentPushButton, 'normal':f.PushButton}[kind]
    w = cls(glyph, text) if glyph else cls(text)
    w.clicked.connect(lambda checked=False: fn())
    w.setCursor(Qt.PointingHandCursor)
    return w


def tool(glyph, hint, fn):
    w = f.TransparentToolButton(glyph)
    w.setToolTip(hint)
    w.setAccessibleName(hint)
    w.clicked.connect(lambda checked=False: fn())
    return w


def field(hint, value='', limit=96, password=False):
    w = f.PasswordLineEdit() if password else f.LineEdit()
    w.setMaxLength(limit)
    w.setPlaceholderText(hint)
    w.setAccessibleName(hint)
    w.setText(value)
    return w


def area(hint, text='', height=84):
    w = f.PlainTextEdit()
    w.setPlaceholderText(hint)
    w.setAccessibleName(hint)
    w.setPlainText(text)
    w.setFixedHeight(height)
    return w


def combo(names, selected=0):
    w = f.ComboBox()
    w.addItems(list(names))
    w.setCurrentIndex(selected)
    return w


def check(text, state=False):
    w = f.CheckBox(text)
    w.setChecked(state)
    return w


def scroll():
    w = f.SingleDirectionScrollArea(orient=Qt.Vertical)
    w.setFrameShape(QFrame.NoFrame)
    w.setWidgetResizable(True)
    w.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
    w.setStyleSheet('QScrollArea {background:transparent;border:none;}')
    body, b = column(16)
    w.setWidget(body)
    body.setStyleSheet('QWidget#paper {background:transparent;}')
    body.setObjectName('paper')
    b.setAlignment(Qt.AlignTop)
    return w, b


def clear(box):
    while box.count():
        item = box.takeAt(0)
        if item.widget():
            item.widget().hide()
            item.widget().deleteLater()


class Sheet(f.MessageBoxBase):
    reserved_height = 250

    def __init__(self, owner, title, action='保存', width=468):
        super().__init__(owner)
        self.widget.setFixedWidth(min(width, owner.width()-36))
        self.yesButton.setText(action)
        self.cancelButton.setText('取消')
        self.heading = label(title, 20, True)
        self.viewLayout.addWidget(self.heading)
        self.submit = lambda: None
        self.scroller, self.body = scroll()
        self.body.setSpacing(10)
        self.body.setContentsMargins(0, 0, 10, 0)
        self.viewLayout.addWidget(self.scroller)
        self.error = label('', 13, wrap=True)
        self.error.setTextColor(QColor('#b43020'), QColor('#ffb4a7'))
        self.viewLayout.addWidget(self.error)
        self.error.hide()

    def add(self, *items):
        for widget in items:
            self.body.addWidget(widget)

    def pair(self, name, w):
        key = label(name, 13, muted=True)
        key.setFixedWidth(75)
        self.add(row(key, (w, 1)))

    def validate(self):
        try:
            return self.submit() is not False
        except (ValueError, RuntimeError) as e:
            self.error.setText(str(e))
            self.error.show()
            return False

    def exec_(self):
        height = self.body.heightForWidth(self.widget.width()-52)
        if height<0:
            height = self.body.sizeHint().height()
        if self.scroller.minimumHeight()!=self.scroller.maximumHeight():
            self.scroller.setFixedHeight(min(max(64, height+12), self.parent().height()-self.reserved_height))
        result = super().exec_()
        self.deleteLater()
        return result


class CompanionSheet(Sheet):
    """Persistent toolbar above the scrolling content, shared by companion views."""
    def __init__(self,page,title,editing=False):
        super().__init__(page.app,title,width=708)
        self.viewLayout.removeWidget(self.heading)
        self.actions = row(self.heading,None,avatar(30,page.picture),label(page.prefs['name'],14,True))
        if not editing:
            self.buttonGroup.hide()
            self.actions.layout().addWidget(tool(I.CLOSE,'关闭',self.reject))
        self.viewLayout.insertWidget(0,self.actions)
        self.body.setContentsMargins(0,2,10,4)
        self.scroller.setFixedHeight(min(420,max(170,page.app.height()-(295 if editing else 248))))

    def search_bar(self,hint,limit,*filters):
        # PyQt-Fluent-Widgets SearchLineEdit, see THIRD_PARTY.md.
        self.query = f.SearchLineEdit()
        self.query.setAccessibleName(hint)
        self.query.setPlaceholderText(hint)
        self.query.setMaxLength(limit)
        self.viewLayout.insertWidget(1,row((self.query,1),*filters))
        self.query.setFocus()

    def done(self,code):
        # A fast jump must not race the Fluent fade-in animation.
        if self.graphicsEffect() is not None:
            QDialog.done(self,code)
        else:
            super().done(code)


def confirm(owner, title, msg, action='确认'):
    d = Sheet(owner, title, action)
    d.add(label(msg, wrap=True))
    return d.exec_()


class Panorama(QWidget):
    """The date sits above a lake. The light and water follow the system theme."""
    def __init__(self,heading,sub,when):
        super().__init__()
        self.setFixedHeight(148)
        b = layout(self,gap=5)
        b.setContentsMargins(25,0,10,0)
        b.addStretch()
        b.addWidget(label(heading,27,True))
        b.addWidget(label(when,14,muted=True))
        b.addSpacing(5)
        b.addWidget(label(sub,14))
        b.addStretch()

    def paintEvent(self,event):
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing)
        w = self.width()
        frame = QPainterPath()
        frame.addRoundedRect(QRectF(self.rect()),16,16)
        p.setClipPath(frame)
        sky = QLinearGradient(0,0,0,112)
        sky.setColorAt(0,colors('#a9d6e2','#243957'))
        sky.setColorAt(1,colors('#ffe9c2','#856b76'))
        p.fillRect(self.rect(),sky)
        p.setPen(Qt.NoPen)
        p.save()
        p.scale(w/900,1)
        p.setBrush(colors('#fffae3','#fff1cf'))
        p.drawEllipse(QPointF(638,57),25*900/w,25)
        for day,night,points in [
            ('#a5bec1','#47526b',[(258,97),(320,65),(366,83),(424,62),(480,89),(560,58),(630,92),(685,76),(743,50),(780,62),(862,30),(918,60)]),
            ('#679f9e','#304459',[(230,80),(303,59),(406,97),(469,78),(552,100),(710,98),(764,73),(824,56),(922,75)]),
            ('#337877','#203647',[(276,109),(343,73),(409,83),(516,106),(681,106),(840,65),(906,49)])]:
            path = QPainterPath(QPointF(*points[0]))
            for x,y in points[1:]:
                path.lineTo(x,y)
            path.lineTo(920,115)
            path.lineTo(220,115)
            p.fillPath(path,colors(day,night))
        water = QLinearGradient(0,103,0,149)
        water.setColorAt(0,colors('#d7e7dd','#677583'))
        water.setColorAt(1,colors('#78b9be','#284659'))
        p.fillRect(QRectF(0,103,900,45),water)
        for i in range(22):
            x,y = 638+(i*71%32)-16,104+i*2
            p.fillRect(QRectF(x-12,y,9+i%5*5,1.3),colors('#fff3cb','#cebda7'))
        p.setPen(QPen(colors('#426c71','#e2ebfa'),1.5,Qt.SolidLine,Qt.RoundCap))
        for x,y,s in [(489,36,6),(515,26,8),(539,41,5)]:
            bird = QPainterPath(QPointF(x-s,y-3))
            bird.quadTo(x-1,y-3,x,y+1)
            bird.quadTo(x+1,y-3,x+s,y-3)
            p.drawPath(bird)
        p.setPen(Qt.NoPen)
        pine = colors('#185958','#122835')
        bank = QPainterPath(QPointF(677,148))
        bank.cubicTo(742,128,793,145,901,86)
        bank.lineTo(901,150)
        p.fillPath(bank,pine)
        for x,h in [(763,24),(783,16),(815,45),(836,30),(849,63),(869,52),(895,84)]:
            bottom = 142-(x-752)*.29
            for i in range(4):
                y = bottom-h+h*.16*i
                r = h*(.09+.035*i)
                path = QPainterPath(QPointF(x,y))
                path.lineTo(x-r,y+h*.39)
                path.lineTo(x+r,y+h*.39)
                p.fillPath(path,pine)
            p.fillRect(QRectF(x-1,bottom-h*.3,2,h*.4),pine)
        p.restore()
        mist = QLinearGradient(0,0,max(375,w*.60),0)
        paper = colors('#e1f1ed','#1e353b')
        mist.setColorAt(0,paper)
        mist.setColorAt(.49,paper)
        paper.setAlpha(0)
        mist.setColorAt(1,paper)
        p.fillRect(self.rect(),mist)

class Page(QWidget):
    def __init__(self, name, app):
        super().__init__()
        self.setObjectName(name)
        self.app = app
        self.core = app.core
        self.outer = layout(self, gap=18)
        self.outer.setContentsMargins(32, 25, 30, 20)
        self.head, self.header = column()
        self.outer.addWidget(self.head)
        self.scroll, self.body = scroll()
        self.body.setContentsMargins(0, 0, 8, 10)
        self.outer.addWidget(self.scroll, 1)

    def title(self, text, *controls):
        self.header.addWidget(row(label(text, 27, True), None, *controls))

    def section(self, title, *controls):
        self.body.addWidget(row(label(title, 18, True), None, *controls))

    def panel(self):
        w, b = column(10, True)
        self.body.addWidget(w)
        return b

    def refresh(self):
        pass
