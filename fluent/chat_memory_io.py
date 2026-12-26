"""Private, opt-in JSON exchange and local review of one role's memories."""
import json
import re
import unicodedata
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path

from PyQt5.QtCore import QIODevice,QSaveFile
from PyQt5.QtWidgets import QFileDialog
from chat_memory import CATEGORIES,stamp,timestamp
from chat_roles import owner
from core import uid
from widgets_echo import I,Sheet,area,button,check,clear,column,combo,confirm,label,row,tool


FORMAT = 'EchoDot.memory'
MAX_BYTES = 4*1024*1024
LIMIT = 1000
DATES = ('at','updated_at','renewed_at')
FIELDS = ('text','topic','category','pinned',*DATES)
FILE_FILTER = 'EchoDot 记忆 (*.json)'


def open_file(parent):
    return QFileDialog.getOpenFileName(parent,'导入记忆','',FILE_FILTER)[0]


def unique_object(pairs):
    obj = dict(pairs)
    if len(obj)!=len(pairs):
        raise ValueError('文件含有重复字段。')
    return obj


def portable(item):
    # Local permissions, role IDs, source pointers and revisions never cross the boundary.
    if not isinstance(item,dict) or item.keys()-set(FIELDS):
        raise ValueError('存在不支持的记忆字段。')
    result = dict(category='未分类',topic='',pinned=False)
    result.update(item)
    for k,limit in [('text',600),('topic',100)]:
        s = result.get(k)
        if not isinstance(s,str) or len(s)>limit or '\x00' in s or re.search(r'[\ud800-\udfff]',s):
            raise ValueError('内容或关键词无效。')
        result[k] = s.strip()
    if not result['text'] or result['category'] not in [*CATEGORIES,'未分类'] or type(result['pinned']) is not bool:
        raise ValueError('记忆内容、类别或固定状态无效。')
    for k in DATES:
        if k in result and (type(result[k]) is not int or not 0<=result[k]<=253402214400000):
            raise ValueError('记忆时间无效。')
    return result


def read_file(path):
    try:
        with Path(path).open('rb') as file:
            raw = file.read(MAX_BYTES+1)
    except OSError as e:
        raise ValueError('读取失败，请检查文件和访问权限。') from e
    if len(raw)>MAX_BYTES:
        raise ValueError('文件超过 4 MiB，请拆分导入。')
    try:
        doc = json.loads(raw.decode('utf-8-sig'),object_pairs_hook=unique_object)
    except (ValueError,RecursionError) as e:
        raise ValueError('无法解析，请选择 UTF-8 编码的 EchoDot 记忆 JSON 文件。') from e
    if (not isinstance(doc,dict) or set(doc)!={'format','version','items'} or
            doc['format']!=FORMAT or type(doc['version']) is not int or doc['version']!=1):
        raise ValueError('不支持此文件格式或版本。')
    if not isinstance(doc['items'],list) or not 1<=len(doc['items'])<=LIMIT:
        raise ValueError('每次可导入 1 至 1000 条记忆。')
    items = []
    for i,item in enumerate(doc['items'],1):
        try:
            items.append(portable(item))
        except ValueError as e:
            raise ValueError(f'第 {i} 条无效，未导入任何记忆。{e}') from e
    return items


def normalized(text):
    return ' '.join(unicodedata.normalize('NFKC',text).casefold().split())


def signature(m):
    text = normalized(m['text'])
    text = re.sub(r'(?<=[\u3400-\u9fff]) | (?=[\u3400-\u9fff])','',text)
    text = text.rstrip('。.!！') or text
    topics = frozenset(normalized(m.get('topic','')).split())
    return text,(m.get('category','未分类'),topics,bool(m.get('pinned')))


class Matches:
    """Find a candidate, never decide which statement is true."""
    def __init__(self):
        self.entries = []
        self.exact = {}
        self.tokens = {}
        self.grams = defaultdict(list)

    def compare(self,key,item,register_only=False):
        text,settings = signature(item)
        negative = re.sub(r'不再|不|没[有]?|从未|讨厌|喜欢|最爱|厌恶','',text)
        slots = re.match(r'^(.{0,12}?(?:住在|住址|生日|名字|叫做|手机号|工作地|最喜欢的.{1,5}是|起床时间|睡觉时间|居住地))',text)
        tokens = [('正文相同，设置不同',text)]
        if len(negative)>=2:
            tokens.append(('表述接近，偏好可能不同',negative))
        if slots:
            tokens.append(('同一事项',slots[1]))
        tokens.extend(('关键词相同',t) for t in sorted(settings[1]))
        grams = {text[i:i+2] for i in range(len(text)-1)}
        hit = self.exact.get((text,settings))
        reason = '正文和设置相同'
        if not hit:
            for token in tokens:
                if token in self.tokens:
                    hit,reason = self.tokens[token],token[0]
                    break
        if not register_only and not hit and len(grams)>=3:
            counts = defaultdict(int)
            for gram in grams:
                for idx in self.grams[gram]:
                    counts[idx] += 1
            if counts:
                idx = max(counts,key=lambda i:(counts[i]/(len(grams)+i[1]),-i[0]))
                if 2*counts[idx]>=0.65*(len(grams)+idx[1]):
                    hit,reason = self.entries[idx[0]],'措辞相似'
        ref = (key,item)
        self.exact.setdefault((text,settings),ref)
        for token in tokens:
            self.tokens.setdefault(token,ref)
        idx = (len(self.entries),len(grams))
        self.entries.append(ref)
        for gram in grams:
            self.grams[gram].append(idx)
        if hit:
            return ('重复' if reason=='正文和设置相同' else '疑似冲突',reason,*hit)
        return '新增','','',None


@dataclass
class Entry:
    item: dict
    key: str
    kind: str
    action: str
    reason: str = ''
    target: str = ''
    match: dict = None
    merged: str = ''

    def options(self):
        if self.kind=='导出':
            return ['跳过','导出']
        if self.kind=='新增':
            return ['跳过','新增']
        if self.key:
            return ['跳过','移除本条','合并']
        if not self.target:
            return ['跳过','两条都留']
        return ['跳过','两条都留','用导入替换','合并']


class Batch:
    def __init__(self,book,mode,selection=None):
        book.page.require_regular()
        self.book = book
        self.role = book.roles.current
        self.mode = mode
        self.snapshot = self.owned()
        self.rows = []
        index = Matches()
        if mode=='import':
            items = read_file(selection)
            for key,m in self.snapshot.items():
                index.compare(key,m,register_only=True)
            pairs = [('',item) for item in items]
        else:
            keys = self.snapshot if selection is None else dict.fromkeys(selection)
            pairs = [(k,self.snapshot[k]) for k in keys if k in self.snapshot]
        for key,item in pairs:
            if mode=='export':
                self.rows.append(Entry(item,key,'导出','导出'))
                continue
            kind,reason,target,match = index.compare(key,item)
            if mode=='scan' and not match:
                continue
            action = '新增' if kind=='新增' else '跳过'
            self.rows.append(Entry(item,key,kind,action,reason,target,match))

    def owned(self):
        return {k:m for k,m in self.book.search() if owner(m)==self.role}

    def check_role(self):
        self.book.page.require_regular()
        if self.role!=self.book.roles.current:
            raise ValueError('当前角色已变化，请重新预览。')

    def save(self,path):
        self.check_role()
        if self.mode!='export' or self.owned()!=self.snapshot:
            raise ValueError('记忆已变化，请重新预览。')
        items = [portable({k:r.item[k] for k in FIELDS if k in r.item})
                 for r in self.rows if r.action=='导出']
        if not 1<=len(items)<=LIMIT:
            raise ValueError('请选择 1 至 1000 条自有记忆。')
        raw = json.dumps(dict(format=FORMAT,version=1,items=items),ensure_ascii=False,indent=2).encode()
        if len(raw)>MAX_BYTES:
            raise ValueError('内容超过 4 MiB，请分批导出。')
        file = QSaveFile(str(path))
        if not file.open(QIODevice.WriteOnly) or file.write(raw)!=len(raw) or not file.commit():
            raise ValueError('导出失败，请检查保存位置和可用空间。')

    def apply(self):
        self.check_role()
        if self.mode not in ('import','scan'):
            raise ValueError('请选择导入或查重。')
        additions,changes = [],{}
        required = set()
        for i,r in enumerate(self.rows,1):
            if r.action not in r.options():
                raise ValueError(f'请重新选择第 {i} 条的处理方式。')
            if r.action=='跳过':
                continue
            if r.action in ('新增','两条都留'):
                m = portable(r.item)
                m.setdefault('at',timestamp())
                additions.append(dict(m,revision=uid(),source='文件导入'))
                continue
            if r.key:
                changes[r.key] = None
                if r.action=='移除本条':
                    required.add(r.target)
                    continue
            if r.target in changes:
                raise ValueError('同一条记忆不能被处理两次，请分批操作。')
            original = self.snapshot[r.target]
            new = dict(original,revision=uid(),updated_at=timestamp())
            new.pop('renewed_at',None)
            if r.action=='合并':
                if not 1<=len(r.merged.strip())<=600:
                    raise ValueError(f'请填写第 {i} 条合并后的内容，最多 600 字。')
                new['text'] = r.merged.strip()
            else:
                new.update({k:r.item[k] for k in ('text','category','topic','pinned')})
            changes[r.target] = new
        if not changes and not additions:
            raise ValueError('尚未选择要处理的记忆。')
        if any(changes.get(k,True) is None for k in required):
            raise ValueError('不能同时移除用作对照的记忆，请分批处理。')
        self.book.apply_changes(self.snapshot,changes,additions,full=True)


class Review(Sheet):
    per_page = 4
    reserved_height = 335

    def __init__(self,batch):
        self.batch = batch
        self.mode = batch.mode
        self.page = batch.book.page
        title,action,note = {
            'export':('导出记忆','选择保存位置','仅含筛选范围内的自有记忆。JSON 为明文，不含聊天、角色标识和授权，请妥善保管。'),
            'import':('导入预览','确认导入','仅写入当前角色。重复和疑似冲突默认跳过，文件内的相似项也会标出。'),
            'scan':('查找重复记忆','确认整理','只比较筛选范围内的自有记忆。默认全部保留，移除或合并需逐条选择。')
        }[self.mode]
        super().__init__(self.page.app,title+' · '+self.page.prefs['name'],action,650)
        self.viewLayout.insertWidget(1,label(note,13,muted=True,wrap=True))
        self.tally = label('',13)
        self.position = label('',13,muted=True)
        self.back = tool(I.PAGE_LEFT,'上一页',lambda:self.render(self.offset-self.per_page))
        self.forward = tool(I.PAGE_RIGHT,'下一页',lambda:self.render(self.offset+self.per_page))
        controls = [self.position,self.back,self.forward,None]
        if self.mode!='export':
            self.filter = combo(['全部条目','重复','疑似冲突']+(['新增'] if self.mode=='import' else []))
            self.filter.currentIndexChanged.connect(lambda:self.render(0))
            controls.append(self.filter)
        if self.mode!='scan':
            controls.extend([button('全选' if self.mode=='export' else '勾选新增',lambda:self.select(True),kind='quiet'),
                             button('全部跳过',lambda:self.select(False),kind='quiet')])
        self.viewLayout.insertWidget(2,self.tally)
        self.viewLayout.insertWidget(3,row(*controls,gap=5))
        self.submit = self.finish
        self.render(0)

    def select(self,selected):
        for r in self.batch.rows:
            if not selected:
                r.action = '跳过'
            elif r.kind in ('导出','新增'):
                r.action = r.kind
        self.render(self.offset)

    def count(self):
        entries = self.batch.rows
        selected = sum(r.action!='跳过' for r in entries)
        parts = [f'已选 {selected} / {len(entries)} 条']
        for kind in ('新增','重复','疑似冲突'):
            n = sum(r.kind==kind for r in entries)
            if n:
                parts.append(f'{kind} {n}')
        self.tally.setText('    '.join(parts))
        self.yesButton.setEnabled(bool(selected))

    def render(self,offset):
        self.error.hide()
        clear(self.body)
        kind = self.filter.currentText() if self.mode!='export' and self.filter.currentIndex() else ''
        visible = [(i,r) for i,r in enumerate(self.batch.rows,1) if not kind or r.kind==kind]
        self.offset = offset
        n = self.per_page
        self.position.setText(f'第 {offset//n+1} / {max(1,(len(visible)+n-1)//n)} 页')
        self.back.setEnabled(offset>0)
        self.forward.setEnabled(offset+n<len(visible))
        self.count()
        if not visible:
            self.add(label('此分类没有条目。',muted=True))
        for i,r in visible[offset:offset+n]:
            self.add(self.card(i,r))
        self.scroller.verticalScrollBar().setValue(0)

    def card(self,i,r):
        panel,b = column(6,True)
        def display(prefix,m):
            info = [prefix,m.get('category','未分类'),stamp(m['at']) if m.get('at') else '']
            if m.get('pinned'):
                info.append('已固定')
            if m.get('topic'):
                info.append('关键词 '+m['topic'])
            if m.get('readers'):
                info.append('已共享')
            b.addWidget(label(' · '.join(filter(None,info)),12,muted=True,wrap=True))
            b.addWidget(label(m['text'],15,wrap=True))
        if not r.match:
            mark = check(f'{i}  {r.kind}',r.action!='跳过')
            def toggle():
                r.action = r.kind if mark.isChecked() else '跳过'
                self.count()
            mark.stateChanged.connect(toggle)
            b.addWidget(mark)
            display('',r.item)
            return panel
        options = r.options()
        choice = combo(options,options.index(r.action))
        choice.setObjectName(f'choice_{i}')
        choice.setAccessibleName(f'第 {i} 条处理方式')
        b.addWidget(row((label(f'{i}  {r.kind} · {r.reason}',14,True,wrap=True),1),choice))
        display('本地对照' if r.target else '文件中较早的条目',r.match)
        display('本条' if r.key else '待导入',r.item)
        if '合并' in options:
            editor = area('填写合并后的内容，保留本地对照的类别、关键词和固定状态',r.merged,84)
            editor.setObjectName(f'merge_{i}')
            editor.textChanged.connect(lambda:setattr(r,'merged',editor.toPlainText()))
            editor.setVisible(r.action=='合并')
            b.addWidget(editor)
        def pick():
            r.action = choice.currentText()
            if '合并' in options:
                editor.setVisible(r.action=='合并')
            self.count()
        choice.currentIndexChanged.connect(pick)
        return panel

    def finish(self):
        if self.mode=='export':
            path,_ = QFileDialog.getSaveFileName(self,'导出明文记忆','EchoDot-记忆.json',FILE_FILTER)
            if not path:
                return False
            self.batch.save(path)
            return True
        destructive = sum(r.action in ('合并','移除本条','用导入替换') for r in self.batch.rows)
        if destructive and not confirm(self.page.app,f'确认处理 {destructive} 项改动？',
                '替换会采用导入内容和设置。合并保留本地对照的设置，整理时会移除被合并的另一条。'
                '改动将撤回相关共享，停止自动附带旧上下文，无法撤销。','确认处理'):
            return False
        self.batch.apply()
        return True
