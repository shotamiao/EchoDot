"""Consent-based local check-ins. No background model calls or calendar writes."""
import re
from datetime import datetime,timedelta
from core import branchable
from widgets_echo import I,Sheet,button,check,combo,confirm,field,label,row,column


STAMP = '%Y-%m-%d %H:%M'
DEFAULTS = dict(level=0,gap=120,quota=2,pace=0,rest=True,start='22:00',end='08:00',
                until='',daily='19:00',tray=False,items={},last='',count=0,seen='')


def clock(value):
    if not re.fullmatch(r'(?:[01]\d|2[0-3]):[0-5]\d',value):
        raise ValueError('请用 24 小时制填写时间，例如 08:30。')
    return value


def future(value):
    try:
        at = datetime.strptime(value,STAMP)
    except ValueError:
        raise ValueError('请填写本地日期和时间，例如 2030-05-20 16:00。')
    if at<=datetime.now():
        raise ValueError('请选一个未来的时间。')
    return at.strftime(STAMP)


def suggested_time(t):
    """Only infer an end from a clear time range. The user confirms the draft."""
    text = t['text']
    days = re.findall(r'今天|明天|后天',text)
    if len(days)!=1 or not t.get('at'):
        return ''
    text = text.translate(str.maketrans('一二三四五六七八九两','1234567892'))
    text = re.sub(r'([1-5]?)十(\d?)',lambda m:(m[1] or '1')+(m[2] or '0'),text)
    pattern = r'(上午|下午|晚上)?\s*(\d{1,2})(?:点(半|\d{1,2}分?)?|[:：](\d\d))'
    spans = list(re.finditer(pattern+r'\s*(?:到|至|[-~～])\s*'+pattern,text))
    if len(spans)!=1:
        return ''
    span = spans[0]
    base = datetime.fromtimestamp(t['at']/1000)+timedelta(days=['今天','明天','后天'].index(days[0]))
    def moment(i):
        hour = int(span[i+1])
        if (span[i] or span[1]) in ('下午','晚上') and hour<12:
            hour += 12
        value = span[i+2] or span[i+3] or '0'
        minute = 30 if value=='半' else int(value.rstrip('分'))
        return base.replace(hour=hour,minute=minute,second=0,microsecond=0)
    try:
        start,end = moment(1),moment(5)
    except ValueError:
        return ''
    return (end+timedelta(minutes=5)).strftime(STAMP) if end>start else ''


def muted(cfg,at):
    if cfg['until']>at.strftime(STAMP):
        return True
    if not cfg['rest']:
        return False
    a,b,t = cfg['start'],cfg['end'],at.strftime('%H:%M')
    return a<=t<b if a<b else t>=a or t<b


def eligible(cfg,due,now):
    if muted(cfg,due) or muted(cfg,now):
        return False
    if cfg['last']:
        previous = datetime.fromisoformat(cfg['last'])
        if now-previous<timedelta(minutes=cfg['gap']):
            return False
        if previous.date()==now.date() and cfg['count']>=cfg['quota']:
            return False
    return True


class Care:
    def __init__(self,page):
        self.page = page
        self.checked = datetime.now()
        self.message = label('',14,wrap=True)
        self.bar,box = column(6,True)
        box.setContentsMargins(14,8,10,8)
        box.addWidget(row((self.message,1),button('回应',self.answer,I.CHAT),
                          button('知道了',self.dismiss,kind='quiet')))
        self.bar.hide()
        self.active = None

    @property
    def config(self):
        return dict(DEFAULTS,**self.page.prefs.get('care',{}))

    def save(self,changes):
        # Only the cadence changes. Keep existing conversation permission epochs.
        p = self.page
        cfg = dict(self.config,**changes)
        updated = dict(p.prefs,care=cfg)
        p.roles.save(updated)
        p.prefs = updated

    def dismiss(self):
        self.active = None
        self.bar.hide()
        self.message.clear()

    def answer(self):
        p = self.page
        p.idle()
        if p.temp or not self.active:
            return
        source = self.active[2]
        if source and source!=p.group:
            if p.input.toPlainText().strip():
                raise ValueError('请先处理当前草稿，再回到原会话回应。')
            p.open(source)
        p.quote(self.message.text(),as_chat=True)
        self.dismiss()

    def event_info(self,key):
        rows = self.page.core.call('record',key)
        if not rows:
            return None
        r = rows[0]
        if r[1]!='6' or r[8]=='1' or not r[4] or not r[6]:
            return None
        end = datetime.strptime(r[4]+' '+r[6],STAMP)
        return end+timedelta(minutes=5),r[2][:36]

    def tick(self,now,blocked=False):
        p = self.page
        p.load_prefs()
        cfg = self.config
        previous,self.checked = self.checked,now
        if self.active and (muted(cfg,now) or now>=self.active[1]):
            self.dismiss()
        if not cfg['level']:
            return
        candidates = []
        remaining = {}
        changes = {}
        for key,item in cfg['items'].items():
            if item.get('event'):
                info = self.event_info(key)
                if not info:
                    continue
                due,topic = info
            else:
                due,topic = datetime.strptime(item['due'],STAMP),item['topic']
            if due>now:
                remaining[key] = item
            elif due>previous:
                candidates.append((due,key,topic))
        if remaining!=cfg['items']:
            changes['items'] = remaining
        day = now.date().isoformat()
        daily = datetime.strptime(day+' '+cfg['daily'],STAMP)
        if cfg['level']==2 and cfg['seen']!=day and daily<=now:
            changes['seen'] = day
            if daily>previous:
                candidates.append((daily,'daily',''))
        busy = (blocked or p.temp or p.quiet.timer.isActive() or p.job or
                p.input.toPlainText().strip() or self.active)
        selected = None
        if not busy:
            for due,key,topic in candidates:
                if (now-due).total_seconds()>=60 or not eligible(cfg,due,now):
                    continue
                item = cfg['items'].get(key,{})
                if item.get('group') and not any(k==key for batch in p.roles.vault_pages(item['group'])
                                                 for _,k,_ in batch):
                    continue
                selected = key,topic,item.get('group')
                changes.update(last=now.isoformat(sep=' '),
                               count=cfg['count']+1 if cfg['last'][:10]==day else 1)
                break
        # Consume before showing. Neither a restart nor leaving quiet mode replays a slot.
        if changes:
            self.save(changes)
        if selected:
            key,topic,source = selected
            self.active = key,now+timedelta(minutes=15),source
            greetings = ('今天有什么想分享的小事吗？','忙了一阵了，想歇一会儿吗？','想聊两句吗？我在听。')
            text = (greetings[now.toordinal()%len(greetings)] if key=='daily' else
                    f'「{topic}」后来怎么样了？想说的话，我在听。')
            self.message.setText(p.prefs['name']+' · '+text)
            self.bar.show()
            if cfg['tray'] and (not p.isVisible() or p.app.isMinimized() or not p.app.isActiveWindow()):
                p.app.notify('回响 EchoDot','有一条陪伴消息，打开 AI 陪伴查看。')

    def forget(self,group,key=None):
        items = self.config['items']
        removed = {k for k,v in items.items() if v.get('group')==group and (key is None or k==key)}
        if removed:
            self.save(dict(items={k:v for k,v in items.items() if k not in removed}))
        if self.active and self.active[2]==group and (key is None or self.active[0]==key):
            self.dismiss()

    def stop_request(self,text):
        if self.page.temp or not re.fullmatch(r'(?:请)?(?:别再问了|不要再问了|不用再问了|别再问我了|不想再聊这件事了)[。！!]*',text):
            return False
        if self.active:
            if self.active[0]=='daily':
                self.save(dict(level=1))
            self.dismiss()
        else:
            items = self.config['items']
            keys = [k for k,v in items.items() if v.get('group')==self.page.group or v.get('event')]
            if not keys:
                if self.config['level']!=2:
                    return False
                if confirm(self.page.app,'关闭每日问候？','已选的单次跟进会保留。','关闭问候'):
                    self.save(dict(level=1))
                    self.page.input.clear()
                return True
            if len(keys)>1:
                self.settings()
                if self.config['items']!=items:
                    self.page.input.clear()
                return True
            key = keys[0]
            if items[key].get('event'):
                info = self.event_info(key)
                if info and not confirm(self.page.app,'停止跟进这项日程？',
                                        '「'+info[1]+'」的日程和正式提醒会保留。','不再问'):
                    return True
                self.save(dict(items={k:v for k,v in items.items() if k!=key}))
            else:
                self.forget(self.page.group,key)
        self.page.input.clear()
        return True

    def schedule(self,key,item,title):
        p = self.page
        p.idle()
        if p.temp:
            raise ValueError('请先退出临时会话，再设置主动关心。')
        cfg = self.config
        d = Sheet(p.app,'稍后关心我','确认跟进',500)
        d.add(label(title,15,True,wrap=True))
        if not item.get('event'):
            topic = field('例如 面试',item.get('topic',''),36)
            due = field('YYYY-MM-DD HH:mm',item.get('due',''),16)
            topic.setObjectName('care_topic')
            due.setObjectName('care_due')
            d.pair('话题',topic)
            d.pair('本地时间',due)
            d.add(label('请核对预计结束时间，选择之后方便聊天的时刻。',13,muted=True,wrap=True))
        if not cfg['level']:
            d.add(label('确认后将开启「仅跟进我选的事」。',14,True))
        d.add(label('仅本机问一次，不改正式提醒。免打扰、安静陪伴或间隔不足时会跳过，不补发。',13,muted=True,wrap=True))
        def save():
            if item.get('event'):
                info = self.event_info(key)
                if not info or info[0]<=datetime.now():
                    raise ValueError('请选择尚未结束且有结束时间的日程。')
                new = dict(event=True)
            else:
                if not topic.text().strip():
                    raise ValueError('请填一个简短的话题。')
                new = dict(group=item['group'],topic=topic.text().strip(),due=future(due.text().strip()))
            items = self.config['items'].copy()
            items[key] = new
            if len(items)>40:
                raise ValueError('已有 40 项跟进，请先清理已处理的事项。')
            self.save(dict(items=items,level=cfg['level'] or 1))
        d.submit = save
        d.exec_()

    def event(self,key):
        self.page.load_prefs()
        info = self.event_info(key)
        if not info:
            raise ValueError('请先设置日程结束时间。')
        self.schedule(key,dict(event=True),f'「{info[1]}」结束 5 分钟后问我，随日程改期。\n{info[0]:%Y-%m-%d %H:%M}')

    def follow(self,t):
        self.page.roles.require(t)
        if self.page.temp or not branchable(t) or t.get('summary_override')=='':
            raise ValueError('只支持普通会话中的完整陪伴问答。')
        item = self.config['items'].get(t['id'],dict(group=self.page.group,due=suggested_time(t),
                                                     topic='面试' if '面试' in t['text'] else '上次聊的事'))
        self.schedule(t['id'],item,'这件事之后，再来问我一次')

    def settings(self):
        p = self.page
        p.idle()
        if p.temp:
            raise ValueError('请先退出临时会话。')
        cfg = self.config
        d = Sheet(p.app,'主动关心与消息间隔',width=550)
        def choice(key,names,values):
            w = combo(names,values.index(cfg[key]))
            w.setObjectName('care_'+key)
            return w
        def time_input(key):
            w = field('HH:mm',cfg[key],5)
            w.setObjectName('care_'+key)
            return w
        pace = (0,3,8,15)
        gap = (30,60,120,240,480)
        quota = (1,2,3,5)
        reply = choice('pace',['立即回复','至少 3 秒','至少 8 秒','至少 15 秒'],pace)
        d.pair('连续回复',reply)
        d.add(label('从上一条回复结束算起，间隔内可停止发送。生活助手不等待。',13,muted=True,wrap=True))
        level = choice('level',['只在我找你时回应','仅跟进我选的事','跟进并每日问候一次'],[0,1,2])
        daily = time_input('daily')
        d.pair('主动程度',level)
        d.pair('每日问候',daily)
        interval = choice('gap',['30 分钟','1 小时','2 小时','4 小时','8 小时'],gap)
        maximum = choice('quota',[f'每天最多 {n} 次' for n in quota],quota)
        d.pair('主动间隔',row((interval,1),(maximum,1)))
        rest = check('免打扰',cfg['rest'])
        start,end = time_input('start'),time_input('end')
        d.add(row(rest,(start,1),label('至'),(end,1)))
        until = field('留空恢复，格式 YYYY-MM-DD HH:mm',
                      cfg['until'] if cfg['until']>datetime.now().strftime(STAMP) else '',16)
        until.setObjectName('care_until')
        def pause(hours):
            until.setText((datetime.now()+timedelta(hours=hours)).strftime(STAMP) if hours else '')
        d.pair('暂停至',until)
        shortcuts = row(None,button('1 小时',lambda:pause(1)),button('24 小时',lambda:pause(24)),
                        button('恢复',lambda:pause(0),kind='quiet'))
        d.add(shortcuts)
        tray = check('离开聊天页时显示不含正文的系统通知',cfg['tray'])
        d.add(tray,label('按本机时间执行。错过、免打扰或安静陪伴时跳过，不补发。关闭主动关心会清空待跟进，不影响正式提醒。',13,muted=True,wrap=True))
        def controls():
            enabled = level.currentIndex()>0
            daily.setEnabled(level.currentIndex()==2)
            for w in (interval,maximum,rest,until,shortcuts,tray):
                w.setEnabled(enabled)
            for w in (start,end):
                w.setEnabled(enabled and rest.isChecked())
        level.currentIndexChanged.connect(controls)
        rest.toggled.connect(controls)
        controls()
        d.add(label('待跟进',15,True))
        removed = set()
        if not cfg['items']:
            d.add(label('从回复的「…」选择「稍后关心我」，或点日程旁的爱心。',13,muted=True,wrap=True))
        for key,item in cfg['items'].items():
            info = self.event_info(key) if item.get('event') else (datetime.strptime(item['due'],STAMP),item['topic'])
            summary = f'{info[0]:%m-%d %H:%M}  {info[1]}' if info else '原日程已取消'
            cancel = check('已聊过 / 不再问')
            def mark(on,k=key):
                (removed.add if on else removed.discard)(k)
            cancel.toggled.connect(mark)
            d.add(row((label(summary,wrap=True),1),cancel))
        def save():
            mode = level.currentIndex()
            changes = dict(level=mode,pace=pace[reply.currentIndex()],gap=gap[interval.currentIndex()],
                           quota=quota[maximum.currentIndex()],rest=rest.isChecked(),tray=tray.isChecked())
            if mode==2:
                changes['daily'] = clock(daily.text().strip())
            if mode and rest.isChecked():
                a,b = clock(start.text().strip()),clock(end.text().strip())
                if a==b:
                    raise ValueError('免打扰起止时间不能相同。需要全天暂停时请设置「暂停至」。')
                changes.update(start=a,end=b)
            changes['until'] = future(until.text().strip()) if mode and until.text().strip() else ''
            changes['items'] = {k:v for k,v in self.config['items'].items() if mode and k not in removed}
            self.save(changes)
            self.checked = datetime.now()
            self.dismiss()
        d.submit = save
        d.exec_()
