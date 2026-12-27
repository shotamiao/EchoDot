"""On-demand, role-scoped memory search and recall. No plaintext search index."""
import time
from datetime import datetime
from PyQt5.QtCore import QSignalBlocker,QTimer
from PyQt5.QtGui import QColor
from chat_history import Hit
from chat_roles import owner
from core import branchable,encode,uid
from widgets_echo import I,Sheet,CompanionSheet,area,button,check,clear,column,combo,confirm,field,label,row,tool


DAY = 86400000
CATEGORIES = ['偏好','进行中的项目','重要决定','生活背景','共同经历','人物与关系','约定与未来事项','日常琐事']
SCOPES = ['全部记忆','已固定','已淡出','收到的共享','我共享的']


def timestamp():
    return int(time.time()*1000)


def stamp(at):
    return datetime.fromtimestamp(at/1000).strftime('%Y-%m-%d %H:%M') if at else '时间未知'


def freshness(m):
    return m.get('renewed_at') or m.get('updated_at') or m.get('at') or 0


def retention(m,now):
    if m.get('pinned'):
        return '已固定'
    at = freshness(m)
    if not at:
        return '普通'
    if now-at>=90*DAY:
        return '已淡出'
    return '仅匹配话题' if now-at>=30*DAY else '普通'


class MemoryBook:
    def __init__(self,page):
        self.page = page
        self.roles = page.roles

    def source_name(self,m):
        if owner(m)!=self.roles.current:
            return '来自'+self.roles.records[owner(m)]['name']+' · 只读'
        return m.get('source') or '早期记录'

    def batch(self,mode,selection=None):
        from chat_memory_io import Batch
        return Batch(self,mode,selection)

    def search(self,query='',category='',scope='',rows=None):
        self.page.require_regular()
        terms = query.casefold().split()
        result = []
        now = timestamp()
        for _,key,m in self.roles.memories() if rows is None else rows:
            shared = owner(m)!=self.roles.current
            if shared:
                # The sender's matching rules, source pointer and other recipients stay private.
                m = {k:m[k] for k in ('text','role_id','pinned','at','updated_at','renewed_at') if k in m}
                m['category'] = '共享记忆'
            kind = m.get('category','未分类')
            if category and category!=kind:
                continue
            state = retention(m,now)
            if scope in ('已固定','已淡出') and state!=scope:
                continue
            if scope=='收到的共享' and not shared:
                continue
            if scope=='我共享的' and (shared or not m.get('readers')):
                continue
            haystack = ' '.join([m['text'],m.get('topic',''),kind,self.source_name(m),state]).casefold()
            if all(word in haystack for word in terms):
                result.append((key,m))
        return sorted(result,key=lambda pair:(bool(pair[1].get('pinned')),freshness(pair[1])),reverse=True)

    def recommend(self,text):
        if self.page.temp or not self.page.prefs['enabled']:
            return []
        now = timestamp()
        matches = []
        query = text.casefold()
        for _,key,m in self.roles.memories():
            state = retention(m,now)
            if state=='已淡出':
                continue
            topics = m.get('topic','').casefold().split()
            if topics and not any(word in query for word in topics):
                continue
            if state=='仅匹配话题' and not topics:
                continue
            reason = '话题匹配' if topics else '通用记忆'
            if m.get('pinned'):
                reason = '已固定 · '+reason
            matches.append((key,m,reason))
        matches.sort(key=lambda r:(bool(r[1].get('pinned')),bool(r[1].get('topic')),freshness(r[1])),reverse=True)
        return matches[:4]

    def explain(self,turn):
        self.page.require_regular()
        self.roles.require(turn)
        visible = {k:m for _,k,m in self.roles.memories()}
        reasons = []
        for ref in turn.get('memory_refs',[]):
            m = visible.get(ref['key'])
            if not m or m.get('revision')!=ref.get('revision'):
                reasons.append('记忆已纠正、遗忘或不再共享。')
            else:
                reasons.append(self.source_name(m)+' · '+ref['why']+'\n'+m['text'])
        return reasons or ['这轮早期对话仅记录了附带数量，无法确认具体记忆。']

    def show_usage(self,turn):
        d = Sheet(self.page.app,'本轮附带的记忆','完成',520)
        d.cancelButton.hide()
        d.add(label('这里列出发送时勾选的背景及推荐原因，无法判断模型实际采用了哪些内容。',13,muted=True,wrap=True))
        for text in self.explain(turn):
            d.add(label(text,wrap=True))
        d.exec_()

    def source(self,key):
        self.page.require_regular()
        origin = self.roles.owned_memory(key).get('origin')
        if origin:
            rank = 0
            for batch in self.roles.vault_pages(origin['group']):
                for group,k,t in batch:
                    if k==origin['turn']:
                        if t.get('text_revision')!=origin.get('revision'):
                            return None
                        return Hit(group,k,rank,'','',t.get('at',0),False,False)
                    rank += 1
        return None

    def pin(self,key):
        self.page.require_regular()
        m = self.roles.owned_memory(key)
        self.page.core.save('memory',key,dict(m,pinned=not m.get('pinned')))

    def renew(self,key):
        self.page.require_regular()
        m = self.roles.owned_memory(key)
        self.page.core.save('memory',key,dict(m,renewed_at=timestamp()))

    def edit(self,key='',turn=None):
        p = self.page
        p.require_regular()
        m = self.roles.owned_memory(key) if key else {}
        if turn is not None:
            self.roles.require(turn)
            if key or not branchable(turn) or turn.get('summary_override')=='' or turn not in p.turns:
                raise ValueError('请从当前普通会话中选择未排除的完整问答。')
            m = dict(text=turn['text'],source='聊天消息',
                     origin=dict(group=p.group,turn=turn['id'],at=turn.get('at',0),revision=turn.get('text_revision')))
        d = Sheet(p.app,'纠正记忆' if key else '添加记忆','保存',520)
        kinds = CATEGORIES.copy()
        category = m.get('category','未分类' if key else '偏好')
        if category not in kinds:
            kinds.append(category)
        kind = combo(kinds,kinds.index(category))
        text = area('只保留希望记住的内容，最多 600 字',m.get('text',''),120)
        topic = field('关键词用空格分开，留空为通用',m.get('topic',''),100)
        pinned = check('固定这条记忆，不随时间淡出',m.get('pinned',False))
        d.pair('类别',kind)
        d.add(text,topic,pinned)
        if key:
            d.add(label('纠正内容、关键词或类别会撤回共享，并停止自动附带此前的上下文。只改固定状态不受影响。',13,muted=True,wrap=True))
        elif turn is not None:
            d.add(label('仅保存上面的内容和原消息位置，不自动保存对方的回复。',13,muted=True,wrap=True))
        def save():
            value = text.toPlainText().strip()
            if not 1<=len(value)<=600:
                raise ValueError('请填写 1 到 600 字的记忆。')
            if key and (value,topic.text().strip(),kind.currentText())==(m['text'],m.get('topic',''),category):
                if pinned.isChecked()!=bool(m.get('pinned')):
                    self.pin(key)
                return
            item = dict(m,text=value,category=kind.currentText(),topic=topic.text().strip(),
                        pinned=pinned.isChecked(),revision=uid())
            from chat_memory_io import Matches
            index = Matches()
            for k,other in self.search():
                if k!=key and owner(other)==self.roles.current:
                    index.compare(k,other,register_only=True)
            kind_name,reason,_,match = index.compare('',item)
            if match and not confirm(p.app,f'发现{kind_name}，仍要保存？',
                    f'{reason}。已有记忆会保留。\n\n{match["text"]}','仍然保存'):
                return False
            if key:
                item.pop('renewed_at',None)
                item['updated_at'] = timestamp()
                self.replace(key,m,item)
            else:
                item.update(at=timestamp(),source=m.get('source','用户手动保存'))
                self.roles.save_memory('',item)
        d.submit = save
        return d.exec_()

    def forget(self,key):
        self.page.require_regular()
        m = self.roles.owned_memory(key)
        if confirm(self.page.app,'永久遗忘这条记忆？',
                   '删除记忆并撤回共享，旧上下文不再自动附带。原聊天保留，关联消息将排除。已发送给模型的内容无法撤回。','永久遗忘'):
            self.replace(key,m,None)
            return True

    def choose_removals(self,group,turn,ask):
        linked = []
        if not self.page.temp:
            for _,key,m in self.roles.memories():
                origin = m.get('origin',{})
                if owner(m)==self.roles.current and origin.get('group')==group and (not turn or origin['turn']==turn):
                    linked.append((key,m))
        title = '删除这一轮对话？' if turn else '删除整个会话？'
        msg = '已添加的生活记录和独立分支会保留。删除后无法从这些消息撤销生活操作。'
        if not turn and self.roles.draft(group):
            msg = '这段会话的未发送草稿也会删除。'+msg
        if not linked:
            return [] if ask(self.page.app,title,msg,'删除') else None
        d = Sheet(self.page.app,title,'确认删除',540)
        d.add(label(msg,13,muted=True,wrap=True),
              label('勾选要一起永久遗忘的记忆。未勾选的内容和共享授权会保留。',wrap=True))
        marks = []
        for key,m in linked:
            mark = check('遗忘')
            mark.setObjectName('forget_'+key)
            d.add(row(mark,(label(m['text'],wrap=True),1)))
            marks.append((key,mark))
        if d.exec_():
            return [key for key,mark in marks if mark.isChecked()]
        return None

    def delete_with(self,group,keys,remove):
        if not keys:
            return remove()
        p = self.page
        p.require_regular()
        prefs = dict(p.prefs,epoch=uid())
        p.core.call('chatBegin',group)
        try:
            for key in keys:
                item = self.roles.owned_memory(key)
                if item.get('origin',{}).get('group')!=group:
                    raise ValueError('记忆来源已变化，请重新确认。')
                p.core.call('vaultDrop','memory',key)
            p.core.save('prefs',self.roles.current,prefs)
            result = remove()
            p.core.call('chatCommit')
        except Exception:
            p.core.call('chatAbort')
            raise
        p.prefs = prefs
        self.roles.records[self.roles.current] = prefs.copy()
        return result

    def replace(self,key,old,new):
        self.apply_changes({key:old},{key:new},[])

    def apply_changes(self,expected,changes,additions,full=False):
        """Check the preview and invalidate linked turns in the same savepoint."""
        p = self.page
        p.require_regular()
        role = self.roles.current
        pending = p.care.config['items']
        sources = {}
        current = {}
        p.core.call('chatBegin',role)
        try:
            own = {k:m for _,k,m in self.roles.memories() if owner(m)==role}
            if (full and own!=expected) or any(k not in own or own[k]!=expected.get(k) for k in changes):
                raise ValueError('记忆已变化，请重新预览。')
            for key,new in changes.items():
                origin = own[key].get('origin')
                if origin:
                    sources.setdefault(origin['group'],{}).setdefault(origin['turn'],set()).add(origin.get('revision'))
                if new is None:
                    p.core.call('vaultDrop','memory',key)
                else:
                    p.core.save('memory',key,dict(new,role_id=role,readers=[]))
            for group,revisions in sources.items():
                for _,k,t in (row for page in self.roles.vault_pages(group) for row in page):
                    if k not in revisions or t.get('text_revision') not in revisions[k]:
                        continue
                    updated = dict(t,summary_override='',context_version=uid())
                    p.core.call('chatUpdate',group,t['id'],encode(updated))
                    if group==p.group:
                        current[k] = updated
            for item in additions:
                self.roles.save_memory('',item)
            if changes:
                prefs = dict(p.prefs,epoch=uid())
                linked = {k for group in sources.values() for k in group}
                if linked.intersection(pending):
                    prefs['care'] = dict(p.care.config,items={k:v for k,v in pending.items() if k not in linked})
                p.core.save('prefs',role,prefs)
            p.core.call('chatCommit')
        except Exception:
            p.core.call('chatAbort')
            raise
        if changes:
            p.prefs = prefs
            self.roles.records[role] = prefs.copy()
            if p.care.active and p.care.active[0] in linked:
                p.care.dismiss()
            for t in p.turns:
                if t['id'] in current:
                    t.update(current[t['id']])


class MemoryCenter(CompanionSheet):
    """Keep filtering in memory and rebuild only one screen of result widgets."""
    size_per_page = 6

    def __init__(self,page):
        super().__init__(page,'记忆中心')
        self.page = page
        self.book = page.book
        self.location = None
        self.scope = combo(SCOPES)
        self.category = combo(['全部类别',*CATEGORIES,'未分类','共享记忆'])
        self.scope.setAccessibleName('记忆范围')
        self.category.setAccessibleName('记忆类别')
        self.reset_button = button('清除筛选',self.reset_filters,kind='quiet')
        self.search_bar('搜索内容、关键词或来源',120,self.category,self.scope,self.reset_button)
        self.count = label('',13,muted=True)
        self.back = tool(I.PAGE_LEFT,'上一页',lambda:self.render(self.offset-self.size_per_page))
        self.forward = tool(I.PAGE_RIGHT,'下一页',lambda:self.render(self.offset+self.size_per_page))
        self.viewLayout.insertWidget(2,row(self.count,self.back,self.forward,None,
                                           button('查重',lambda:self.run(self.transfer,'scan'),kind='quiet'),
                                           button('导入',lambda:self.run(self.transfer,'import'),kind='quiet'),
                                           button('导出',lambda:self.run(self.transfer,'export'),kind='quiet'),
                                           button('添加记忆',lambda:self.run(self.book.edit),I.ADD,'primary'),gap=5))
        self.offset = 0
        self.debounce = QTimer(self)
        self.debounce.setSingleShot(True)
        self.debounce.timeout.connect(lambda:self.render(0))
        self.query.textChanged.connect(lambda:self.debounce.start(150))
        self.query.returnPressed.connect(lambda:self.render(0))
        self.query.searchSignal.connect(lambda:self.render(0))
        for picker in (self.category,self.scope):
            picker.currentIndexChanged.connect(lambda:self.render(0))
        self.finished.connect(self.debounce.stop)
        self.reload()

    def reset_filters(self):
        self.query.clear()
        with QSignalBlocker(self.category),QSignalBlocker(self.scope):
            self.category.setCurrentIndex(0)
            self.scope.setCurrentIndex(0)
        self.render(0)
        self.query.setFocus()

    def reload(self):
        self.rows = self.page.roles.memories()
        self.render(self.offset)

    def run(self,action,*args):
        try:
            action(*args)
            self.reload()
        except (ValueError,RuntimeError) as exc:
            self.error.setText(str(exc))
            self.error.show()

    def transfer(self,mode):
        from chat_memory_io import Review,open_file
        if mode=='import':
            selection = open_file(self)
            if not selection:
                return
        else:
            selection = [key for key,_ in self.filtered()]
        batch = self.book.batch(mode,selection)
        if not batch.rows:
            raise ValueError('当前筛选内没有疑似重复或冲突。' if mode=='scan' else '当前筛选内没有可导出的自有记忆。')
        if Review(batch).exec_():
            self.offset = 0
            if mode=='import':
                self.reset_filters()

    def locate(self,key):
        hit = self.book.source(key)
        if not hit:
            self.error.setText('原消息已删除或改写，保留的记忆仍可纠正或遗忘。')
            self.error.show()
            return
        self.location = hit
        self.accept()

    def filtered(self):
        category = self.category.currentText() if self.category.currentIndex() else ''
        return self.book.search(self.query.text(),category,self.scope.currentText(),self.rows)

    def render(self,offset):
        self.debounce.stop()
        clear(self.body)
        self.error.hide()
        results = self.filtered()
        total,n = len(results),self.size_per_page
        self.offset = max(0,min(offset,((total-1)//n)*n))
        self.reset_button.setEnabled(bool(self.query.text() or self.category.currentIndex() or self.scope.currentIndex()))
        self.count.setText(f'共 {total} 条' if total<=n else f'{total} 条   ·   {self.offset//n+1} / {(total+n-1)//n} 页')
        self.back.setVisible(total>n)
        self.forward.setVisible(total>n)
        self.back.setEnabled(self.offset>0)
        self.forward.setEnabled(self.offset+n<total)
        if not results:
            empty,b = column(7,True)
            b.addWidget(label('没有匹配的记忆' if self.rows else '还没有保存记忆',16,True))
            b.addWidget(label('试试其他关键词，或清除筛选。' if self.rows else '点击「添加记忆」，也可以从聊天回复旁的「…」保存。',muted=True,wrap=True))
            self.add(empty)
        for key,m in results[self.offset:self.offset+n]:
            self.add(self.item(key,m))
        self.scroller.verticalScrollBar().setValue(0)

    def item(self,key,m):
        panel,b = column(6,True)
        b.setContentsMargins(16,10,14,14)
        mine = owner(m)==self.page.roles.current
        state = retention(m,timestamp())
        status = label(state,13,muted=True)
        if m.get('pinned'):
            status.setTextColor(QColor('#07675a'),QColor('#83e2ca'))
        parts = [label(m.get('category','未分类'),14,True),status,None]
        if mine:
            if state in ('已淡出','仅匹配话题'):
                parts.append(button('恢复推荐',lambda:self.run(self.book.renew,key),kind='quiet'))
            if m.get('origin'):
                parts.append(button('原文',lambda:self.locate(key),kind='quiet'))
            if len(self.page.roles.records)>1:
                parts.append(tool(I.SHARE,'共享或撤回授权',lambda:self.run(self.page.share_memory,key)))
            parts.extend([tool(I.UNPIN if m.get('pinned') else I.PIN,'取消固定' if m.get('pinned') else '固定记忆',
                               lambda:self.run(self.book.pin,key)),
                          tool(I.EDIT,'纠正记忆',lambda:self.run(self.book.edit,key)),
                          tool(I.DELETE,'永久遗忘',lambda:self.run(self.book.forget,key))])
        b.addWidget(row(*parts,gap=4))
        b.addWidget(label(m['text'],15,wrap=True))
        meta = [self.book.source_name(m)]
        if mine:
            meta.append(stamp(m.get('at')))
            if m.get('updated_at'):
                meta.append('纠正于 '+stamp(m['updated_at']))
            if m.get('readers'):
                meta.append(f'已共享给 {len(m["readers"])} 个角色')
        if m.get('topic'):
            meta.append('关键词 '+m['topic'])
        b.addWidget(label(' · '.join(meta),12,muted=True,wrap=True))
        return panel
