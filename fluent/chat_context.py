"""Local, extractive conversation summaries. Only explicit corrections are stored."""
import re
from datetime import datetime
from typing import NamedTuple
from PyQt5.QtWidgets import QDialog
from core import encode
from widgets_echo import I, Sheet, area, button, clear, column, confirm, label, row, tool


RAW_LIMIT = 4800
NOTE_LIMIT = 1200
MAX_NOTES = 12


def version(t):
    return t.get('context_version') or t.get('id','')


def excerpt(text, limit):
    """Prefer a complete sentence with a decision, date, preference or question."""
    sentences = re.split(r'(?<=[。！？!?])|[\r\n]+',text)
    def score(s):
        key = re.search(r'决定|改到|改为|取消|约好|计划|希望|喜欢|讨厌|担心|开心|难过|记得|周[一二三四五六日天]|\d+[月日点]|[？?]',s)
        return bool(key),min(len(s),limit)
    best = max((s.strip() for s in sentences if s.strip()),key=score,default='')
    return best if len(best)<=limit else best[:limit-1]+'…'


def summarize(t):
    if 'summary_override' in t:
        return t['summary_override']
    return '我说「'+excerpt(t['text'],68)+'」  对方回复「'+excerpt(t['reply'],44)+'」'


def terms(text):
    # Character pairs allow Chinese topic matching without another model or dictionary.
    parts = re.findall(r'[\u4e00-\u9fff]+|[a-z0-9]+',text.casefold())
    return {word[i:i+2] for word in parts for i in range(len(word)-1)}


def eligible(turns, epoch, shared):
    # Keep the existing boundary for permissions, assistant actions and memory.
    start = 0
    for i in range(len(turns)-1,-1,-1):
        t = turns[i]
        if (t.get('assistant') or t.get('plan') or t.get('used') or t.get('epoch')!=epoch
                or not set(t.get('shared',())).issubset(shared)):
            start = i+1
            break
    valid = set()
    for t in turns[start:]:
        if t.get('status') or not t.get('reply') or t.get('summary_override')=='':
            continue
        # Never reuse an answer based on a deleted, corrected or unauthorized summary.
        if not valid.issuperset(t.get('context_refs',())):
            continue
        valid.add(version(t))
        yield t


class Context(NamedTuple):
    messages: list
    notes: list
    raw_keys: list
    note_keys: list
    derived: list
    sources: list


def assemble(turns,epoch,shared=(),count=4,query='',allow_notes=True):
    """Reserve complete recent pairs first. Rank older notes, then restore chronology."""
    raw,other,messages = [],[],[]
    full = False
    for t in reversed(list(eligible(turns,epoch,shared))):
        if not full and len(raw)<count and 'summary_override' not in t:
            pair = [dict(role='user',content=t['text']),dict(role='assistant',content=t['reply'])]
            if len(encode(pair+messages))<=RAW_LIMIT:
                raw.append(t)
                messages[:0] = pair
                continue
            full = True
        if allow_notes:
            other.append(t)
    topic = terms(query)
    scored = []
    for i,t in enumerate(other):
        note = summarize(t)
        match = len(topic & terms(note)) if topic else 0
        day = datetime.fromtimestamp(t['at']/1000).strftime('%Y-%m-%d') if t.get('at') else ''
        scored.append((match,'summary_override' in t,-i,day+' '+note if day else note,t))
    chosen = []
    size = 2
    for _,_,order,note,t in sorted(scored,reverse=True):
        cost = len(encode(note))+bool(chosen)
        if size+cost<=NOTE_LIMIT:
            chosen.append((order,note,t))
            size += cost
            if len(chosen)==MAX_NOTES:
                break
    chosen.sort()
    return Context(messages,[n for _,n,_ in chosen],[t.get('id') for t in raw],
                   [t.get('id') for _,_,t in chosen],
                   [version(t) for t in raw if t.get('context_refs')],
                   [version(t) for _,_,t in chosen])


class ContextSheet(Sheet):
    """Inspect local sources independently from the send confirmation dialog."""
    def __init__(self,page):
        super().__init__(page.app,'会话摘要与上下文','完成',610)
        self.page = page
        self.location = None
        self.cancelButton.hide()
        self.turns = page.context_turns()
        self.info = label('',13,muted=True,wrap=True)
        self.viewLayout.insertWidget(1,self.info)
        self.viewLayout.insertWidget(2,label('本机自动摘录，修改立即保存。纠正后只用纠正稿，排除后不再附带本轮原文或摘要。',13,muted=True,wrap=True))
        self.show_page(0)

    def done(self,code):
        # Fluent's entering animation clears the opacity effect after 200 ms.
        # Starting another animation on that effect can leave exec_ waiting forever.
        if self.graphicsEffect() is not None:
            QDialog.done(self,code)
        else:
            super().done(code)

    def show_page(self,offset):
        self.offset = offset
        clear(self.body)
        epoch = self.page.prefs['epoch']
        ctx = assemble(self.turns,epoch,query=self.page.input.toPlainText())
        allowed = {t['id'] for t in eligible(self.turns,epoch,())}
        self.info.setText(f'当前草稿可用 {len(ctx.raw_keys)} 轮原文、{len(ctx.notes)} 条摘要。摘要需在发送前勾选。')
        rows = [t for t in reversed(self.turns) if t.get('reply') and not t.get('status')
                and not t.get('assistant') and not t.get('plan')]
        if not rows:
            self.add(label('还没有已完成的陪伴回复。',muted=True))
        for t in rows[offset:offset+6]:
            key = t['id']
            excluded = t.get('summary_override')==''
            if excluded:
                status = '已排除'
            elif key not in allowed:
                status = '授权或来源限制 · 未纳入'
            elif key in ctx.raw_keys:
                status = '最近原文'
            elif key in ctx.note_keys:
                status = '备选摘要'
            else:
                status = '本次未选入'
            if t.get('summary_override'):
                status += ' · 已纠正'
            stamp = datetime.fromtimestamp(t['at']/1000).strftime('%m-%d %H:%M') if t.get('at') else ''
            item,b = column(4)
            controls = [label(status+'  '+stamp,13,True),None,
                        button('原文',lambda k=key:self.locate(k),kind='quiet')]
            if key in allowed:
                controls.append(tool(I.EDIT,'纠正摘要',lambda t=t:self.edit(t)))
            if not excluded:
                controls.append(button('排除',lambda t=t:self.exclude(t),kind='quiet'))
            if 'summary_override' in t:
                controls.append(button('恢复自动',lambda t=t:self.restore(t),kind='quiet'))
            b.addWidget(row(*controls,gap=4))
            if key in allowed:
                b.addWidget(label(summarize(t),14,wrap=True))
            self.add(item)
        nav = []
        if offset:
            nav.append(button('较新',lambda:self.show_page(offset-6)))
        if offset+6<len(rows):
            nav.append(button('更早',lambda:self.show_page(offset+6)))
        if nav:
            self.add(row(None,*nav,None))
        self.scroller.verticalScrollBar().setValue(0)

    def locate(self,key):
        self.location = key
        self.accept()

    def change(self,t,value):
        updated = self.page.set_summary(t['id'],value)
        self.turns[self.turns.index(t)] = updated
        self.show_page(self.offset)

    def edit(self,t):
        d = Sheet(self.page.app,'纠正本轮摘要','保存',500)
        text = area('只填写这一轮的要点',summarize(t),height=120)
        d.add(label('仅修改摘要，保留原始问答。最多 240 字。',13,muted=True),text)
        def save():
            value = text.toPlainText().strip()
            if not 1<=len(value)<=240:
                raise ValueError('请填写 1 到 240 字的摘要。')
            self.change(t,value)
        d.submit = save
        d.exec_()

    def exclude(self,t):
        if confirm(self.page.app,'排除这轮对话？','清除纠正稿，今后不再附带本轮原文或自动摘要。已发给模型的内容无法撤回。','排除'):
            self.change(t,'')

    def restore(self,t):
        if confirm(self.page.app,'恢复自动摘录？','本轮将重新参与原文和摘要选择，已有的纠正稿会被清除。','恢复'):
            self.change(t,None)
