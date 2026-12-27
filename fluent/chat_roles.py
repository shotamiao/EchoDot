"""Role-scoped access to the existing encrypted companion vault."""
import re
import time
from PyQt5.QtCore import Qt
from PyQt5.QtGui import QColor,QPainter,QPixmap
from core import AVATAR,PREFS_KEY,uid
from widgets_echo import I,Sheet,CompanionSheet,area,avatar,button,check,clear,column,combo,field,label,row,tool


def defaults():
    return dict(name='小铃',persona='温和、自然，先听对方说。闲聊时不用给计划或建议。',
                enabled=True,stream=True,epoch='',allow_life=True,model_id='')


def owner(item):
    # Older rows belong exclusively to the original companion.
    return item.get('role_id',PREFS_KEY)


def role_picture(key,name):
    if key==PREFS_KEY:
        return QPixmap(str(AVATAR))
    pic = QPixmap(192,192)
    pic.fill(Qt.transparent)
    painter = QPainter(pic)
    painter.setRenderHint(QPainter.Antialiasing)
    palette = ('#28796f','#7156a0','#9d5060','#426d9c','#996029','#536c40')
    painter.setPen(Qt.NoPen)
    painter.setBrush(QColor(palette[int(key[:4],16)%len(palette)]))
    painter.drawEllipse(1,1,190,190)
    letters = name[:2]
    font = painter.font()
    font.setPixelSize(64 if len(letters)>1 else 88)
    font.setBold(True)
    painter.setFont(font)
    painter.setPen(Qt.white)
    painter.drawText(pic.rect(),Qt.AlignCenter,letters)
    painter.end()
    return pic


class Roles:
    def __init__(self,core):
        self.core = core
        self.current = PREFS_KEY
        self.records = {PREFS_KEY:defaults()}
        self._drafts = {}

    def load(self):
        records = {}
        drafts = {}
        for _,key,data in self.core.vault('prefs'):
            # Separate encrypted rows keep drafts out of role settings and chat history.
            if data.get('kind')=='composer-draft':
                drafts.setdefault(data['role_id'],{})[data['group']] = (key,data)
                continue
            settings = dict(defaults(),allow_life=key==PREFS_KEY)
            settings.update(data)
            records[key] = settings
        base = records.setdefault(PREFS_KEY,defaults())
        selected = base.pop('selected_role',PREFS_KEY)
        self.records = records
        self._drafts = drafts
        self.current = selected if selected in records and not records[selected].get('archived') else PREFS_KEY
        return records[self.current].copy()

    def validate_name(self,name,key=None):
        if not 1<=len(name.strip())<=16:
            raise ValueError('请填写 1 到 16 字的角色名。')
        if any(k!=key and v['name'].casefold()==name.strip().casefold() for k,v in self.records.items()):
            raise ValueError('已有同名角色，请换一个名字。')

    def create(self,name,persona,model_id='',allow_life=False):
        self.validate_name(name)
        if len(persona)>800:
            raise ValueError('角色设定最多 800 字。')
        key = uid()
        record = dict(defaults(),name=name.strip(),persona=persona.strip(),epoch=uid(),
                      allow_life=allow_life,model_id=model_id)
        self.core.save('prefs',key,record)
        self.records[key] = record
        return key

    def save(self,settings):
        self.validate_name(settings['name'],self.current)
        self.core.save('prefs',self.current,settings)
        self.records[self.current] = settings.copy()

    def archive(self,key,archived):
        if key in (self.current,PREFS_KEY) or key not in self.records:
            raise ValueError('请先切换到其他角色。原始角色不能归档。')
        updated = dict(self.records[key],archived=archived)
        self.core.save('prefs',key,updated)
        self.records[key] = updated

    def activate(self,key):
        if key not in self.records or self.records[key].get('archived'):
            raise ValueError('该角色不可用。')
        # Check the destination before changing the persisted selection or clearing a draft.
        group = self.latest(key)
        turns = self.core.vault(group,24) if group else []
        if any(owner(t)!=key for _,_,t in turns):
            raise ValueError('会话所属角色不一致。')
        self.core.save('prefs',PREFS_KEY,dict(self.records[PREFS_KEY],selected_role=key))
        self.current = key
        return self.records[key].copy(),group,[t for _,_,t in reversed(turns)]

    def latest(self,key):
        head = next((row for rows in self.core.vault_pages('history') for row in rows
                     if owner(row[2])==key),None)
        latest = max(self._drafts.get(key,{}).values(),key=lambda r:r[1]['at'],default=None)
        if latest and (not head or latest[1]['at']>head[2].get('at',0)):
            return latest[1]['group']
        return head[0] if head else ''

    def draft(self,group):
        row = self._drafts.get(self.current,{}).get(group)
        return row[1] if row else None

    def drafts(self):
        return {group:data for group,(_,data) in self._drafts.get(self.current,{}).items()}

    def save_draft(self,group,text,position):
        rows = self._drafts.setdefault(self.current,{})
        if not text.strip():
            self.consume_draft(group)
            return
        if group in rows:
            key,old = rows[group]
            if (old['text'],old['position'])==(text,position):
                return
        else:
            key = uid()
        data = dict(kind='composer-draft',role_id=self.current,group=group,
                    text=text,position=position,at=time.time_ns()//1_000_000)
        self.core.save('prefs',key,data)
        rows[group] = (key,data)

    def consume_draft(self,group,action=None):
        """Only forget a saved draft if the associated send/delete also commits."""
        rows = self._drafts.get(self.current,{})
        if group not in rows:
            if action:
                action()
            return
        self.core.call('chatBegin',group)
        try:
            self.core.call('vaultDrop','prefs',rows[group][0])
            if action:
                action()
            self.core.call('chatCommit')
        except Exception:
            self.core.call('chatAbort')
            raise
        del rows[group]

    def require(self,item):
        if owner(item)!=self.current:
            raise ValueError('这条内容属于其他角色。')

    def vault(self,group,limit=None):
        if not re.fullmatch('[0-9a-f]{32}',group):
            raise ValueError('无效的会话。')
        rows = self.core.vault(group,limit)
        for _,_,t in rows:
            self.require(t)
        return rows

    def vault_pages(self,group):
        if group!='history' and not re.fullmatch('[0-9a-f]{32}',group):
            raise ValueError('无效的会话。')
        for rows in self.core.vault_pages(group):
            if group=='history':
                rows = [r for r in rows if owner(r[2])==self.current]
            else:
                for _,_,t in rows:
                    self.require(t)
            if rows:
                yield rows

    def drop_group(self,group):
        if self.vault(group,1):
            self.core.call('vaultDrop',group)

    def branch_candidates(self,group,point):
        self.vault(group,1)
        rows = self.core.branch_candidates(group,point)
        for t in rows:
            self.require(t)
        return rows

    def branch(self,group,point,selected,title):
        self.branch_candidates(group,point)
        return self.core.branch(group,point,selected,title)

    def memories(self):
        rows = []
        for bucket,key,m in self.core.vault('memory'):
            source = owner(m)
            if source==self.current or (self.current in m.get('readers',()) and
                    source in self.records and not self.records[source].get('archived')):
                rows.append((bucket,key,m))
        return rows

    def owned_memory(self,key):
        for _,k,item in self.memories():
            if k==key:
                self.require(item)
                return item
        raise ValueError('未找到可修改的记忆。')

    def save_memory(self,key,item):
        if key:
            self.owned_memory(key)
        # A grant applies to the exact text the user reviewed.
        self.core.save('memory',key or uid(),dict(item,role_id=self.current,readers=[]))

    def delete_memory(self,key):
        self.owned_memory(key)
        self.core.call('vaultDrop','memory',key)

    def share(self,key,readers):
        item = self.owned_memory(key)
        if any(k==self.current or k not in self.records or
               (self.records[k].get('archived') and k not in item.get('readers',[])) for k in readers):
            raise ValueError('请选择有效的接收角色。')
        self.core.save('memory',key,dict(item,readers=sorted(set(readers))))


def role_fields(box,core,prefs):
    name = field('角色名',prefs.get('name',''),16)
    name.setObjectName('role_name')
    persona = area('性格、背景、称呼和相处方式',prefs.get('persona',''),94)
    profiles = core.call('profiles')
    keys = ['']+[p[0] for p in profiles]
    choices = ['跟随全局连接']+[p[1]+' · '+p[4] for p in profiles]
    selected = prefs.get('model_id','')
    if selected not in keys:
        keys.append(selected)
        choices.append('原连接不可用，请重新选择')
    model = combo(choices,keys.index(selected))
    model.setObjectName('role_model')
    model.setAccessibleName('角色模型连接')
    life = check('允许使用生活助手，写入前仍需确认',prefs.get('allow_life',False))
    life.setObjectName('role_life')
    box.addWidget(row(label('角色名称',13,muted=True),(name,1)))
    counter = label('',12,muted=True)
    def count():
        counter.setText(f'{len(persona.toPlainText())} / 800')
    persona.textChanged.connect(count)
    count()
    box.addWidget(row(label('角色设定',13,muted=True),None,counter))
    box.addWidget(persona)
    box.addWidget(row(label('模型连接',13,muted=True),(model,1)))
    box.addWidget(life)
    box.addWidget(label('角色设定也用于临时聊天。共享记忆需要单独授权。',13,muted=True,wrap=True))
    def read():
        return dict(name=name.text().strip(),persona=persona.toPlainText(),
                    model_id=keys[model.currentIndex()],allow_life=life.isChecked())
    return read


def create_role(page):
    d = Sheet(page.app,'新建角色','创建并切换',530)
    read = role_fields(d.body,page.core,{})
    d.add(label('新角色从空白会话开始，不继承资料、记忆和主动关心设置。',13,muted=True,wrap=True))
    created = None
    def create():
        nonlocal created
        if not created:
            created = page.roles.create(**read())
    d.submit = create
    if d.exec_() and created:
        page.switch_role(created)


def role_picker(page):
    roles = page.roles
    d = CompanionSheet(page,'角色管理')
    d.archived = check('已归档')
    launch = None
    def route(action):
        nonlocal launch
        launch = action
        d.reject()
    d.search_bar('搜索角色名',32,d.archived,button('新建角色',lambda:route(page.new_role),I.ADD,'primary'))
    summary = label('',13,muted=True,wrap=True)
    d.viewLayout.insertWidget(2,summary)
    def choose(key):
        try:
            if page.switch_role(key):
                d.reject()
        except (ValueError,RuntimeError) as exc:
            d.error.setText(str(exc))
            d.error.show()
    def archive(key,value):
        try:
            roles.archive(key,value)
            render()
        except (ValueError,RuntimeError) as exc:
            d.error.setText(str(exc))
            d.error.show()
    def render():
        clear(d.body)
        d.error.hide()
        archived = d.archived.isChecked()
        query = d.query.text().strip().casefold()
        d.matches = sorted((k for k,p in roles.records.items()
                            if bool(p.get('archived'))==archived and query in p['name'].casefold()),
                           key=lambda k:(k!=roles.current,roles.records[k]['name'].casefold()))
        hint = '恢复角色也会恢复已授权的共享。' if archived else '只有当前角色会主动联系你。'
        summary.setText(f'{len(d.matches)} 个角色   ·   {hint}')
        if not d.matches:
            d.add(label('没找到这个角色，试试其他名字。' if query else '还没有归档的角色。',muted=True))
        for key in d.matches:
            prefs = roles.records[key]
            current = key==roles.current
            card,box = column(10,True)
            info,lines = column(3)
            lines.addWidget(label(prefs['name'],16,True,wrap=True))
            detail = ('独立连接' if prefs.get('model_id') else '跟随全局连接')
            detail += '   ·   生活助手' + ('已开启' if prefs.get('allow_life') else '已关闭')
            lines.addWidget(label(detail,13,muted=True,wrap=True))
            parts = [avatar(44,role_picture(key,prefs['name'])),(info,1)]
            if current:
                parts.append(label('当前角色',13,True))
            elif archived:
                parts.append(button('恢复',lambda k=key:archive(k,False),I.RETURN))
            else:
                parts.append(button('切换',lambda k=key:choose(k)))
                if key!=PREFS_KEY:
                    parts.append(tool(I.HIDE,'归档角色并暂停共享',lambda k=key:archive(k,True)))
            box.addWidget(row(*parts))
            if current:
                memory = button('记忆中心',lambda:route(page.memory_center),I.BOOK_SHELF,'quiet')
                memory.setObjectName('manage_memory')
                box.addWidget(row(button('陪伴设置',lambda:route(page.preferences),I.SETTING,'quiet'),
                                  memory,button('主动关心',lambda:route(page.care.settings),I.RINGER,'quiet'),
                                  button('历史会话',lambda:route(page.history),I.HISTORY,'quiet'),None,gap=4))
            d.add(card)
        d.scroller.verticalScrollBar().setValue(0)
    d.query.textChanged.connect(render)
    d.archived.toggled.connect(render)
    render()
    d.exec_()
    if launch:
        launch()

def share_dialog(page,key):
    roles = page.roles
    item = roles.owned_memory(key)
    d = Sheet(page.app,'共享这条记忆','保存授权',500)
    d.add(label(item['text'],wrap=True),label('仅共享这一条。接收角色只能查看，发送前仍需勾选。取消勾选可撤回授权，已经发送的内容无法撤回。',13,muted=True,wrap=True))
    readers = {}
    for k,prefs in roles.records.items():
        if k==roles.current:
            continue
        selected = k in item.get('readers',[])
        if prefs.get('archived') and not selected:
            continue
        mark = check(prefs['name']+(' · 已归档' if prefs.get('archived') else ''),selected)
        mark.setObjectName('reader_'+k)
        readers[k] = mark
        d.add(mark)
    if not readers:
        raise ValueError('请先创建或恢复其他角色。')
    d.submit = lambda:roles.share(key,[k for k,w in readers.items() if w.isChecked()])
    return d.exec_()
