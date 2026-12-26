import re
from datetime import datetime
from PyQt5.QtCore import QDate, Qt
from PyQt5.QtGui import QColor
from PyQt5.QtWidgets import QBoxLayout, QWidget
from chat_roles import role_picture
from widgets_echo import (I, Page, Panorama, Sheet, area, avatar, button, check, clear,
                          column, combo, confirm, f, field, icon, label, layout, row, tool)
from core import NAMES, uid, today, validate


def device_info(device):
    level, _, state = device[1].partition(';')
    net = {'1':'在线', '0':'离线'}.get(device[0], '网络未知')
    battery = '交流供电' if level == 'ac' else level+'%' if level else '无电量读数'
    status = dict(battery='电池供电', charging='充电中', plugged='已接电源', full='已充满').get(state,'')
    return net, battery, status


def editor(owner, kind='3', day=None, entry=None, draft=None):
    core = owner.core
    old = core.call('record', entry)[0] if entry else None
    rec = old or draft or [uid(),kind,'','',day if day is not None else today(),'','','','0','']
    key,k,name,text,date,start,end,parent,done,alarm = rec
    d = Sheet(owner, ('编辑' if old or draft else '新建')+NAMES[int(k)], '更新草稿' if draft else '保存')
    title = field('标题', name)
    body = area('补充内容', text, 120)
    datebox = field('YYYY-MM-DD', date, 10)
    calendar = f.CalendarPicker()
    calendar.setDateFormat('MM月dd日')
    calendar.setDate(QDate.fromString(date or today(),Qt.ISODate))
    calendar.dateChanged.connect(lambda v: datebox.setText(v.toString(Qt.ISODate)))
    begin, finish = field('开始  HH:mm',start,5),field('结束  HH:mm',end,5)
    remind = field('可选，例如 2026-12-23 09:00',alarm,16)
    d.add(title,body)
    d.pair('日期',row((datebox,1),calendar))
    d.pair('时间',row((begin,1),label('至'),(finish,1)))
    d.pair('本机提醒',remind)
    if k in '35' and not draft:
        parents = [['','无']] + core.call('parents', '5' if k=='3' else '4')
        if parent and not any(x[0]==parent for x in parents):
            parents.append([parent,'原有关联'])
        pick = combo([x[1][:21] for x in parents], [x[0] for x in parents].index(parent))
        pick.setEnabled(not old)
        d.pair('里程碑' if k=='3' else '所属目标',pick)
    if old:
        def remove():
            if confirm(owner,'删除'+NAMES[int(k)]+'？',name,'删除'):
                core.call('removeItem',*old)
                d.accept()
        d.add(row(button('删除',remove,I.DELETE,'quiet'),None))
    def save():
        link = parents[pick.currentIndex()][0] if k in '35' and not draft else parent
        new = validate([key,k,title.text().strip(),body.toPlainText(),datebox.text().strip(),
                        begin.text().strip(),finish.text().strip(),link,done,remind.text().strip()])
        if draft:
            if len(new[3])>1500:
                raise ValueError('草稿正文最多 1500 字。')
            draft[:] = new
        elif old:
            core.call('editItem', *old, *new)
        else:
            core.call('newItem',*new)
    d.submit = save
    title.setFocus()
    if d.exec_():
        if not draft:
            owner.changed()
        return True


def new_menu(app, kinds, day=None, title='新建'):
    w = f.PrimaryDropDownPushButton(I.ADD,title)
    menu = f.RoundMenu(parent=w)
    for k in kinds:
        glyph = [I.QUICK_NOTE,I.LIBRARY,I.PIN,I.CHECKBOX,I.FLAG,I.COMPLETED,I.CALENDAR][int(k)]
        menu.addAction(f.Action(glyph,NAMES[int(k)],triggered=lambda checked=False,k=k:editor(app,k,day() if day else None)))
    w.setMenu(menu)
    return w


def entry_row(app, item, compact=False):
    key,k,title,day,start,end,done,alarm,brief = item
    def edit():
        editor(app,entry=key)
    def toggle():
        old = app.core.call('record',key)[0]
        if old[8]!=done:
            app.refresh()
            return
        new = old.copy()
        new[8] = '0' if done=='1' else '1'
        app.core.call('editItem',*old,*new)
        app.changed()
    if k=='3':
        lead = check('',done=='1')
        lead.setAccessibleName('完成 '+title)
        lead.setFixedWidth(24)
        lead.clicked.connect(toggle)
    elif k=='6':
        lead = label(start,15,True)
        lead.setTextColor(QColor('#126c66'),QColor('#81dccb'))
        lead.setFixedWidth(50)
    else:
        lead = icon([I.QUICK_NOTE,I.LIBRARY,I.PIN,None,I.FLAG,I.COMPLETED][int(k)],16)
    info, b = column(2)
    name = label(title,15,False,done=='1',True)
    if done=='1':
        font = name.font()
        font.setStrikeOut(True)
        name.setFont(font)
    b.addWidget(name)
    meta = []
    if not compact:
        if k in '01245':
            meta.append(NAMES[int(k)])
        if k!='6':
            meta.append(day or '无日期')
        if brief and k in '012':
            meta.append(brief.splitlines()[0][:36])
    if k=='6':
        meta.append('至 '+end)
    if meta:
        b.addWidget(label('   ·   '.join(meta),13,muted=True,wrap=True))
    parts = [lead,(info,1)]
    if k=='6' and end:
        parts.append(tool(I.HEART,'结束后让伙伴关心我',lambda:app.pages['chat'].care.event(key)))
    if alarm:
        bell = icon(I.RINGER,14)
        bell.setToolTip(alarm)
        parts.append(bell)
    if start and k!='6':
        parts.append(label(start,13,muted=True))
    parts.append(tool(I.CHEVRON_RIGHT,'编辑'+NAMES[int(k)],edit))
    w = row(*parts)
    w.setMinimumHeight(40 if compact else 50)
    w.setCursor(Qt.PointingHandCursor)
    w.mouseReleaseEvent = lambda e: edit() if e.button()==Qt.LeftButton else None
    return w


def entries(app, box, items, empty, compact=False):
    if not items:
        box.addWidget(label(empty,14,muted=True,wrap=True))
    for i,item in enumerate(items):
        if i:
            box.addWidget(f.HorizontalSeparator())
        box.addWidget(entry_row(app,item,compact))


# Port of Mindwtr splitQuickAddBulkLines (AGPL-3.0-only), see THIRD_PARTY.md.
def split_capture(text):
    text = text.replace('\r\n','\n').replace('\r','\n')
    lines = [s.strip() for s in text.split('\n') if s.strip()]
    return [' '.join(lines)] if lines and re.search(r'\n[ \t]*\n',text) else lines


def next_event(items,clock):
    return min((e for e in items if e[5]>clock),key=lambda e:e[4:6],default=None)


class Capture(f.PlainTextEdit):
    def keyPressEvent(self,event):
        if event.key() in (Qt.Key_Return,Qt.Key_Enter) and not event.modifiers() & Qt.ShiftModifier:
            self.save()
            return
        super().keyPressEvent(event)


class Today(Page):
    def __init__(self,app):
        super().__init__('today',app)
        self.outer.setContentsMargins(27,18,22,10)
        self.outer.setSpacing(12)
        self.header.addWidget(row(label('今天',26,True),None,new_menu(app,'36012')))
        self.history = None
        self.capture = Capture()
        self.capture.setPlaceholderText('写下待办或随记，回车保存')
        self.capture.setAccessibleName('快速记录，Shift 加回车换行')
        self.capture.setToolTip('回车保存，Shift + 回车换行。多行会先预览。')
        self.capture.setFixedHeight(41)
        self.capture.save = self.submit_capture
        self.capture.textChanged.connect(self.capture_changed)
        self.kind = combo(['待办','随记','日记'])
        self.kind.setAccessibleName('快速记录类型')
        self.undo = button('撤销',self.undo_capture,kind='quiet')
        self.undo.hide()
        self.resume_chat = button('打开陪伴',lambda:app.go('chat'),I.CHAT,'primary')
        self.scene = layout()
        self.body.setSpacing(16)
        self.body.addLayout(self.scene)
        # The editor lives across refreshes so an unrelated task toggle preserves the draft.
        self.body.addWidget(row(self.kind,(self.capture,1),self.undo,tool(I.ADD,'保存快速记录',self.submit_capture)))
        self.split = layout(None,True,24)
        self.body.addLayout(self.split)
        left,self.left = column(14)
        right,self.right = column(14)
        self.split.addWidget(left,7,Qt.AlignTop)
        self.split.addWidget(right,5,Qt.AlignTop)
        self.reflow()

    def capture_changed(self):
        self.capture.setFixedHeight(41 if self.capture.blockCount()==1 else 86)

    def submit_capture(self):
        values = split_capture(self.capture.toPlainText())
        if not values:
            self.capture.setFocus()
            return
        kind = ('3','0','1')[self.kind.currentIndex()]
        day = today()
        rows = [[uid(),kind,s,'',day,'','','','0',''] for s in values]
        if len(rows)>1:
            d = Sheet(self.app,'选择要保存的'+NAMES[int(kind)],'保存',500)
            d.add(label('一次最多保存 8 条，未选内容保留在输入框。',13,muted=True,wrap=True))
            if len(rows)>80:
                raise ValueError('请将内容分成每次不超过 80 行。')
            marks = []
            for i,r in enumerate(rows):
                mark = check('保存',i<8)
                marks.append(mark)
                d.add(row(mark,(label(r[2],wrap=True),1)))
            def save():
                picked = [r for r,mark in zip(rows,marks) if mark.isChecked()]
                if not 1<=len(picked)<=8:
                    raise ValueError('请选择 1 到 8 条。')
                self.commit_capture(picked)
            d.submit = save
            if not d.exec_():
                return
            self.capture.setPlainText('\n'.join(r[2] for r,m in zip(rows,marks) if not m.isChecked()))
        else:
            self.commit_capture(rows)
            self.capture.clear()
        self.app.changed()
        self.capture.setFocus()

    def commit_capture(self,rows):
        ticket = dict(id=uid())
        self.core.commit('',ticket,rows)
        self.history = ticket,rows
        self.undo.setText(f'撤销 {len(rows)} 条')
        self.undo.show()

    def undo_capture(self):
        if self.history:
            ticket,rows = self.history
            self.core.commit('',ticket,rows,True)
            self.history = None
            self.undo.hide()
            self.app.changed()

    def resizeEvent(self,event):
        super().resizeEvent(event)
        if hasattr(self,'split'):
            self.reflow()

    def reflow(self):
        self.split.setDirection(QBoxLayout.TopToBottom if self.width()<615 else QBoxLayout.LeftToRight)
        self.split.setSpacing(15 if self.width()<760 else 24)

    def refresh(self):
        # Keep the active role's name and portrait on Today, never its private conversation.
        chat = self.app.pages['chat']
        chat.load_prefs()
        name = chat.prefs['name']
        now = datetime.now()
        day,clock = today(),now.strftime('%H:%M')
        tasks = self.core.cards('3',day)
        notes = self.core.cards('012',day)
        agenda = self.core.cards('6',day)
        while len(agenda) and len(agenda)%41==0 and not next_event(agenda,clock):
            batch = self.core.cards('6',day,offset=len(agenda))
            if not batch:
                break
            agenda.extend(batch)
        event = next_event(agenda,clock)
        total,done,late,undated = map(int,self.core.call('totals',day)[0])
        greeting = '早上好' if now.hour<11 else '中午好' if now.hour<14 else '下午好' if now.hour<18 else '晚上好'
        when = f'{now.month} 月 {now.day} 日    星期'+'一二三四五六日'[now.weekday()]
        sub = f'还有 {total-done} 件待办' if total>done else '待办已完成' if total else '今天没有待办'
        sub += ('   ·   日程进行中' if event[4]<=clock else '   ·   下一项 '+event[4]) if event else '   ·   暂无后续日程'
        clear(self.scene)
        self.scene.addWidget(Panorama(greeting,sub,when))
        self.resume_chat.setParent(self)
        a,b = self.left,self.right
        clear(a)
        clear(b)
        def heading(box,name,route,summary=''):
            box.addWidget(row(label(name,17,True),label(summary,13,muted=True),None,
                              tool(I.CHEVRON_RIGHT,'打开'+name,lambda:self.app.go(route))))
        heading(a,'今日待办','tasks',f'已完成 {done} / {total}')
        entries(self.app,a,tasks[:5],'暂时没有待办，在上方添加一件事。',True)
        if late or undated:
            a.addWidget(button(f'逾期 {late} 件    ·    未定日期 {undated} 件',lambda:self.app.go('tasks'),kind='quiet'))
        heading(a,'今天的记录','journal')
        entries(self.app,a,notes[:2],'今天还没有记录。',True)
        a.addWidget(row(button('写随记',lambda:editor(self.app,'0'),I.PENCIL_INK,'quiet'),None))
        portrait = avatar(48,role_picture(chat.roles.current,name))
        self.resume_chat.setText('继续聊天' if chat.turns or chat.input.toPlainText() or
                                 (chat.group is None and chat.roles.latest(chat.roles.current)) else '聊一聊')
        companion,c = column(4,True)
        title,t = column(2)
        t.addWidget(label(name,16,True,wrap=True))
        t.addWidget(label('AI 陪伴',12,muted=True))
        c.addWidget(row(portrait,(title,1),self.resume_chat,gap=8))
        b.addWidget(companion)
        heading(b,'今日日程','calendar')
        upcoming = [r for r in agenda if r[5]>clock]
        entries(self.app,b,(upcoming or agenda[-2:])[:3],'今天还没有安排。',True)
        b.addWidget(row(button('添加日程',lambda:editor(self.app,'6'),I.ADD,'quiet'),None))
        heading(b,'我的设备','devices')
        net,battery,_ = device_info(self.core.call('device')[0])
        b.addWidget(row(icon(I.IOT,19),label('这台电脑'),None,label(net,13,muted=True),label(battery,14,True)))
        fleet = self.core.call('fleet')[0]
        if fleet[0]=='1':
            for line in fleet[4].splitlines()[1:4]:
                number,kind,own,state,level,*rest = line.split()
                if own=='0':
                    b.addWidget(row(icon(I.PHONE),label(device_name(kind,number)),None,
                                    label(fleet_state(state,level,int(fleet[5])),13,muted=True)))

def device_name(kind,number):
    return dict(phone='手机',tablet='平板',desktop='台式机',laptop='笔记本',windows='电脑').get(kind,'设备')+' '+number


def fleet_state(state,level,age):
    if age>180:
        return '状态已过期'
    return '离线' if state!='online' else '在线' + ('    '+level+'%' if level!='-' else '')


class Collection(Page):
    def __init__(self,app,key,title,kinds,filters):
        super().__init__(key,app)
        self.kinds = kinds
        self.filters = filters
        self.index = 0
        self.offset = 0
        self.day = today() if key=='calendar' else '*'
        if key=='calendar':
            self.date = f.CalendarPicker()
            self.date.setDateFormat('yyyy年M月d日')
            self.date.setDate(QDate.currentDate())
            self.date.dateChanged.connect(self.set_day)
            self.title(title,tool(I.LEFT_ARROW,'前一天',lambda:self.step(-1)),self.date,
                       tool(I.RIGHT_ARROW,'后一天',lambda:self.step(1)),
                       button('今天',lambda:self.set_day(QDate.currentDate())),
                       button('新建日程',lambda:editor(app,'6',self.day),I.ADD,'primary'))
        else:
            self.title(title,new_menu(app,kinds))
        self.search = field('搜索标题或正文')
        self.search.setMaximumWidth(208)
        self.search.setClearButtonEnabled(True)
        self.search.textChanged.connect(self.reset)
        if filters:
            self.tabs = f.SegmentedWidget()
            for i,(name,_,_) in enumerate(filters):
                self.tabs.addItem(str(i),name,onClick=lambda i=i:self.choose(i))
            self.tabs.setCurrentItem('0')
            self.header.addWidget(row((self.tabs,1),self.search))
        else:
            self.header.addWidget(row(label('按开始时间排列',14,muted=True),None,self.search))

    def set_day(self,day):
        self.day = day.toString(Qt.ISODate)
        self.date.blockSignals(True)
        self.date.setDate(day)
        self.date.blockSignals(False)
        self.reset()

    def step(self,n):
        self.set_day(QDate.fromString(self.day,Qt.ISODate).addDays(n))

    def choose(self,i):
        self.index = i
        self.reset()

    def reset(self):
        self.offset = 0
        self.refresh()

    def page(self,n):
        self.offset += n*40
        self.refresh()
        self.scroll.verticalScrollBar().setValue(0)

    def refresh(self):
        clear(self.body)
        _,kinds,done = self.filters[self.index] if self.filters else ('',self.kinds,'*')
        if kinds=='habits':
            return self.habits()
        rows = self.core.cards(kinds,self.day,self.search.text(),done,self.offset)
        if not rows and self.offset:
            return self.page(-1)
        if rows:
            entries(self.app,self.panel(),rows[:40],'')
        else:
            w,b = column(12,True)
            b.setContentsMargins(26,28,26,28)
            b.addWidget(label('未找到匹配内容' if self.search.text() else '这里还没有'+NAMES[int(kinds[0])],17,True))
            if not self.search.text():
                b.addWidget(row(button('添加'+NAMES[int(kinds[0])],lambda:editor(self.app,kinds[0],today() if self.day=='*' else self.day),I.ADD),None))
            self.body.addWidget(w)
        if self.offset or len(rows)>40:
            prev = button('上一页',lambda:self.page(-1))
            nxt = button('下一页',lambda:self.page(1))
            prev.setEnabled(bool(self.offset))
            nxt.setEnabled(len(rows)>40)
            self.body.addWidget(row(prev,None,label(str(self.offset//40+1)),None,nxt))

    def habits(self):
        def add():
            d = Sheet(self.app,'新习惯')
            name = field('例如，睡前阅读')
            d.add(name)
            d.submit = lambda:self.core.call('habit',uid(),name.text().strip())
            if d.exec_():
                self.refresh()
        def act(*args):
            self.core.call(*args)
            self.refresh()
        self.section('今日打卡',button('新习惯',add,I.ADD))
        checked = {x[0] for x in self.core.call('ticks',today(),today())}
        b = self.panel()
        for key,name,day,archived in self.core.call('habits'):
            if self.search.text() not in name:
                continue
            w = check(name,key in checked)
            w.setEnabled(archived=='0' and day<=today())
            w.clicked.connect(lambda state,key=key:act('check',uid(),key,today()) if state else act('uncheck',key,today()))
            b.addWidget(row(w,None,button('恢复' if archived=='1' else '归档',
                lambda key=key,archived=archived:act('restore' if archived=='1' else 'archive',key),kind='quiet')))
        if not b.count():
            b.addWidget(label('暂无习惯。',muted=True))
