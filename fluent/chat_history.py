"""Local conversation lookup. Decrypt a page at a time, with no search index."""
from datetime import date,datetime
from typing import NamedTuple

from PyQt5.QtCore import QTimer, QSaveFile, QIODevice
from PyQt5.QtWidgets import QFileDialog
from core import uid
from widgets_echo import (I, Sheet, CompanionSheet, button, check, clear, column, confirm, field,
                          label, row, tool)


class Hit(NamedTuple):
    group: str
    key: str
    rank: int
    title: str
    excerpt: str
    at: int
    starred: bool
    reply: bool
    branch: bool = False


def snippet(value, query=''):
    value = ' '.join(value.split())
    pos = max(0,value.casefold().find(query)-20) if query else 0
    return ('…' if pos else '') + value[pos:pos+70] + ('…' if len(value)>pos+70 else '')


def search_pages(store, query='', stars=False, source=None):
    query = ' '.join(query.split()).casefold()
    for heads in store.vault_pages('history'):
        for group,key,latest in heads:
            origin = latest.get('branch') or {}
            if source and origin.get('source') != source:
                continue
            title = latest.get('title') or latest['text'][:36]
            if not query and not stars:
                yield [Hit(group,key,0,title,snippet(latest['reply'] or latest['text']),
                           latest.get('at',0),False,False,bool(origin))]
                continue
            title_match = query and query in ' '.join(title.split()).casefold()
            rank = 0
            for page in store.vault_pages(group):
                found = []
                for _,key,t in page:
                    star = bool(t.get('starred'))
                    if star or not stars:
                        for part in ('text','reply'):
                            if query in ' '.join(t[part].split()).casefold():
                                prefix = '回复 · ' if part=='reply' else '我 · '
                                found.append(Hit(group,key,rank,title,prefix+snippet(t[part],query),
                                                 t.get('at',0),star,part=='reply',bool(origin)))
                                title_match = False
                                break
                    rank += 1
                yield found
            if title_match and not stars:
                yield [Hit(group,latest['id'],0,title,'标题匹配',latest.get('at',0),False,False,bool(origin))]
        # Yield control even if a branch filter skips the entire page.
        if source:
            yield []


def quoted(text):
    return '\n'.join('> '+line for line in text.splitlines())+'\n\n'


def transcript(turns, name):
    blocks = []
    for t in turns:
        speaker = '生活助手' if t.get('assistant') else name
        blocks.append(f"我\n{t['text']}\n\n{speaker}\n{t['reply']}")
    return '\n\n———\n\n'.join(blocks)+'\n'


def export_text(owner, turns, name):
    if not confirm(owner,'导出聊天内容？',f'将 {len(turns)} 轮提问和回复保存为明文 TXT。内容可能包含隐私，请选择安全的位置。','选择位置'):
        return
    path,_ = QFileDialog.getSaveFileName(owner,'导出聊天','EchoDot-聊天.txt','文本文件 (*.txt)')
    if not path:
        return
    data = transcript(turns,name).encode('utf-8-sig')
    file = QSaveFile(path)
    if not file.open(QIODevice.WriteOnly) or file.write(data)!=len(data) or not file.commit():
        raise ValueError('导出失败，请检查保存位置和可用空间。')
    owner.message('聊天内容已导出')


class BranchPicker(Sheet):
    def __init__(self,page,point):
        candidates = page.roles.branch_candidates(page.group,point)
        super().__init__(page.app,'从这里另开分支','创建分支',580)
        self.candidates = candidates
        self.point = point
        self.group = None
        self.name = field('给这个话题起个名字',datetime.now().strftime('%m月%d日 %H:%M · 新话题'),48)
        self.pair('分支名称',self.name)
        self.add(label('勾选的问答将独立保存。删除原会话后，分支仍保留。生活操作和收藏不会复制。创建时不发送给模型。',13,muted=True,wrap=True))
        if page.input.toPlainText():
            self.add(label('草稿会复制到新分支，两边可以分别编辑。',13,muted=True))
        self.count = label('',13,True)
        self.add(row(self.count,None,button('仅本轮',self.only_point,kind='quiet'),
                     button('全选',self.select_all,kind='quiet')))
        items,self.listing = column(8)
        self.add(items)
        self.selected = {t['id'] for t in candidates[-4:]}
        self.offset = 0
        self.show_page(0)
        def create():
            if self.group:
                return
            self.group = page.roles.branch(page.group,point,self.selected,self.name.text())
            self.yesButton.setEnabled(False)
            self.cancelButton.setEnabled(False)
        self.submit = create

    def only_point(self):
        self.selected = {self.point}
        self.show_page(0)

    def select_all(self):
        self.selected = {t['id'] for t in self.candidates}
        self.show_page(self.offset)

    def selection(self,key,on):
        if on:
            self.selected.add(key)
        elif key!=self.point:
            self.selected.discard(key)
        self.count.setText(f'已选 {len(self.selected)} / {len(self.candidates)} 轮')

    def show_page(self,offset):
        self.offset = offset
        clear(self.listing)
        self.selection(self.point,True)
        end = len(self.candidates)-offset
        for t in reversed(self.candidates[max(0,end-8):end]):
            key = t['id']
            mark = check('起点' if key==self.point else '带入',key in self.selected)
            mark.setEnabled(key!=self.point)
            mark.toggled.connect(lambda on,k=key:self.selection(k,on))
            preview,b = column(3)
            b.addWidget(label(snippet(t['text']),14,True,wrap=True))
            b.addWidget(label(snippet(t['reply']),13,muted=True,wrap=True))
            self.listing.addWidget(row(mark,(preview,1)))
        controls = []
        if end>8:
            controls.append(button('更早的对话',lambda:self.show_page(offset+8)))
        if offset:
            controls.append(button('较新的对话',lambda:self.show_page(offset-8)))
        if controls:
            self.listing.addWidget(row(None,*controls,None))
        self.scroller.verticalScrollBar().setValue(0)


def date_label(day,today):
    """Port of Kelivo _dateLabel (AGPL-3.0, see THIRD_PARTY.md)."""
    if day is None:
        return '日期未知'
    days = (today-day).days
    if days==0:
        return '今天'
    if days==1:
        return '昨天'
    return day.strftime('%m 月 %d 日' if day.year==today.year else '%Y 年 %m 月 %d 日')


class History(CompanionSheet):
    def __init__(self, page):
        super().__init__(page,'历史会话')
        self.page = page
        page.flush_draft()
        self.stars = check('仅看收藏')
        self.children_only = check('本会话的分支')
        self.status = label('',13,muted=True)
        self.search_bar('搜索标题、我的消息或回复',128,self.stars,self.children_only)
        self.children_only.setVisible(bool(page.turns) and not page.temp)
        self.reset_button = button('清除筛选',self.reset_filters,kind='quiet')
        self.drafts_only = check('只看草稿')
        self.drafts_only.setVisible(not page.temp)
        self.viewLayout.insertWidget(2,row(self.status,None,self.drafts_only,self.reset_button))
        self.timer = QTimer(self)
        self.timer.setSingleShot(True)
        self.timer.timeout.connect(self.scan)
        self.query.textChanged.connect(lambda:self.reset(200))
        self.stars.toggled.connect(lambda:self.reset())
        self.children_only.toggled.connect(lambda:self.reset())
        self.drafts_only.toggled.connect(self.toggle_drafts)
        self.query.returnPressed.connect(lambda:self.reset())
        self.query.searchSignal.connect(lambda:self.reset())
        self.finished.connect(self.timer.stop)
        self.reset()

    def reset_filters(self):
        self.drafts_only.setChecked(False)
        self.query.clear()
        self.stars.setChecked(False)
        self.children_only.setChecked(False)
        self.reset()
        self.query.setFocus()

    def toggle_drafts(self,enabled):
        self.stars.setVisible(not enabled)
        self.children_only.setVisible(not enabled and bool(self.page.turns) and not self.page.temp)
        self.query.setPlaceholderText('搜索当前角色的草稿' if enabled else self.query.accessibleName())
        self.reset()

    def draft_pages(self):
        query = self.query.text().casefold().split()
        drafts = sorted(self.page.roles.drafts().values(),key=lambda d:d['at'],reverse=True)
        for item in drafts:
            if all(term in item['text'].casefold() for term in query):
                rows = self.page.roles.vault(item['group'],1)
                turn = rows[0][2] if rows else {}
                title = turn.get('title') or '新会话'
                yield [dict(item,title=('分支 · ' if turn.get('branch') else '')+title)]

    def reset(self, delay=0):
        self.timer.stop()
        clear(self.body)
        self.count = 0
        self.threshold = 20
        self.today = date.today()
        self.last_day = ''
        self.searching = bool(self.query.text().strip() or self.stars.isChecked())
        source = self.page.group if self.children_only.isChecked() else None
        self.show_drafts = self.drafts_only.isChecked() and not self.page.temp
        self.reset_button.setEnabled(bool(self.show_drafts or self.searching or source))
        self.pages = self.draft_pages() if self.show_drafts else search_pages(self.page.roles,self.query.text(),self.stars.isChecked(),source)
        self.status.setText('正在查找本机会话…')
        self.scroller.verticalScrollBar().setValue(0)
        self.timer.start(delay)

    def scan(self):
        try:
            hits = next(self.pages)
        except StopIteration:
            unit = '条匹配' if self.searching else '个会话'
            empty = '没有找到匹配的消息' if self.searching else '暂无保存的会话'
            if self.children_only.isChecked() and not self.searching:
                empty = '本会话尚未创建分支'
            if self.show_drafts:
                unit = '份草稿'
                empty = '没有匹配的草稿' if self.query.text().strip() else '当前角色没有草稿'
            self.status.setText(f'{self.count} {unit}' if self.count else empty)
            return
        except ValueError:
            self.status.setText('部分历史记录无法读取，请检查 Windows 账户。')
            return
        for hit in hits:
            if self.show_drafts:
                self.add_draft(hit)
            else:
                self.add_hit(hit)
            self.count += 1
        if self.count >= self.threshold:
            self.status.setText(f'已显示 {self.count} 项')
            def more():
                self.body.removeWidget(next_page)
                next_page.hide()
                next_page.deleteLater()
                self.threshold = self.count+20
                self.timer.start(0)
            next_page = button('显示更多',more,kind='quiet')
            self.add(next_page)
        else:
            self.timer.start(0)

    def choose(self,group,hit=None):
        try:
            if self.page.open(group,hit=hit):
                self.accept()
        except (ValueError,RuntimeError) as exc:
            self.status.setText(str(exc))

    def add_draft(self,item):
        group = item['group']
        card,box = column(4,True)
        stamp = datetime.fromtimestamp(item['at']/1000).strftime('%Y-%m-%d %H:%M')
        info,b = column(3)
        b.addWidget(row((label(snippet(item['title']),14,True,wrap=True),1),label(stamp,12,muted=True)))
        b.addWidget(label(snippet(item['text'],self.query.text().casefold()),14,wrap=True))
        box.addWidget(row((info,1),button('继续写',lambda:self.choose(group)),
                          tool(I.DELETE,'仅丢弃草稿',lambda:self.discard(group))))
        self.add(card)

    def discard(self,group):
        self.page.require_regular()
        if confirm(self.page.app,'丢弃草稿？','只删除这份未发送的文字，保留聊天记录和分支。','丢弃'):
            self.page.roles.consume_draft(group)
            if group==self.page.group:
                self.page.restore_draft()
            self.reset()

    def add_hit(self, hit):
        instant = datetime.fromtimestamp(hit.at/1000) if hit.at else None
        day = date_label(instant.date() if instant else None,self.today)
        # A message search streams hits by session, not globally by date.
        if not self.searching and self.last_day!=day:
            self.add(label(day,14,True))
            self.last_day = day
        card,box = column(4,True)
        box.setContentsMargins(16,12,14,12)
        info,b = column(3)
        stamp = instant.strftime('%H:%M') if instant else ''
        if self.searching:
            stamp = (day+'  '+stamp).strip()
        prefix = ('♥  ' if hit.starred else '')+('分支 · ' if hit.branch else '')
        if not self.page.temp and self.page.roles.draft(hit.group):
            prefix = '草稿 · '+prefix
        b.addWidget(row((label(prefix+snippet(hit.title),15,True,wrap=True),1),label(stamp,12,muted=True)))
        b.addWidget(label(hit.excerpt,13,muted=True,wrap=True))
        def choose():
            self.choose(hit.group,hit if self.searching else None)
        controls = [button('定位' if self.searching else '打开',choose)]
        if not self.searching:
            controls.append(tool(I.DELETE,'删除整个会话',lambda:self.remove(hit.group)))
        box.addWidget(row((info,1),*controls))
        self.add(card)

    def remove(self, group):
        forget = self.page.book.choose_removals(group,None,confirm)
        if forget is not None:
            self.page.care.forget(group)
            self.page.roles.consume_draft(group,lambda:self.page.book.delete_with(
                group,forget,lambda:self.page.roles.drop_group(group)))
            if group==self.page.group:
                self.page.turns = []
                self.page.group = uid()
                self.page.restore_draft()
                self.page.refresh()
            self.reset()
