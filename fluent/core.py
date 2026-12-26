import ctypes as c
import sys
import json
import re
import uuid
from datetime import datetime, date
from pathlib import Path
from PyQt5.QtCore import QTimer

ROOT = Path(getattr(sys, '_MEIPASS', Path(__file__).resolve().parents[1]))
FROZEN = getattr(sys, 'frozen', False)
BIN = ROOT if FROZEN else ROOT / '.build'
AVATAR = ROOT / ('echo_suzu.png' if FROZEN else 'android/res/drawable-nodpi/echo_suzu.png')
NAMES = ['随记', '日记', '备忘', '待办', '目标', '里程碑', '日程']
PREFS_KEY = '0' * 32
Reply = c.CFUNCTYPE(None, c.c_wchar_p)
Notify = c.CFUNCTYPE(c.c_int, c.c_wchar_p, c.c_wchar_p)


def uid():
    return uuid.uuid4().hex


def branchable(turn):
    return bool(turn.get('reply') and not turn.get('status') and
                not turn.get('assistant') and not turn.get('plan'))


def today():
    return date.today().isoformat()


def encode(obj):
    return json.dumps(obj, ensure_ascii=False, separators=(',', ':'))


def unpack(value):
    return bytes.fromhex(value).decode()


def validate(row):
    _, k, title, body, day, start, end, parent, done, alarm = row
    if not title.strip() or len(title) > 96 or len(body) > 8192 or '\x00' in ''.join(row):
        raise ValueError('请填写 1 到 96 字的标题，并检查正文长度。')
    if k == '5' and not parent:
        raise ValueError('里程碑需要选择所属目标。')
    if day or k in '016':
        if not re.fullmatch(r'\d{4}-\d\d-\d\d', day) or not valid_time(day, '%Y-%m-%d'):
            raise ValueError('日期请按年、月、日填写，例如 2026-12-23。')
    if k == '6' or start or end:
        if not day or not valid_time(start, '%H:%M'):
            raise ValueError('请填写日期和开始时间，例如 09:30。')
        if (k == '6' or end) and (not valid_time(end, '%H:%M') or end <= start):
            raise ValueError('结束时间应晚于开始时间，且在同一天。')
    if alarm and (not day or not valid_time(alarm, '%Y-%m-%d %H:%M')):
        raise ValueError('请先填写日期，提醒格式为 2026-12-23 09:30。')
    return row


def valid_time(value, fmt):
    try:
        return datetime.strptime(value, fmt).strftime(fmt) == value
    except ValueError:
        return False


def parse_plan(raw):
    data = json.loads(re.sub(r'^' + chr(96)*3 + r'(?:json)?\s*|\s*' + chr(96)*3 + '$', '', raw.strip()))
    kinds = dict(task='3', note='0', diary='1', event='6')
    items = data.get('items') if isinstance(data, dict) else None
    if not isinstance(items, list) or len(items) > 8 or set(data) - {'items', 'question'}:
        raise ValueError('返回的草稿格式无效。')
    rows = []
    for item in items:
        keys = 'kind title body day start end alarm'.split()
        if not isinstance(item, dict) or set(item)-set(keys) or any(type(x) is not str for x in item.values()):
            raise ValueError('草稿包含不支持的字段。')
        kind, title, body, day, start, end, alarm = [item.get(x, '').strip() for x in keys]
        if kind not in kinds or not title or len(title)>96 or len(body)>1500 or any(len(x)>16 for x in [day,start,end,alarm]):
            raise ValueError('请缩短内容并重新生成。')
        rows.append([uid(), kinds[kind], title, body, day or (today() if kind in ('note','diary') else ''), start, end, '', '0', alarm])
    if not rows:
        q = str(data.get('question',''))
        return ('尚未添加。' + (q if len(q)<181 and q.endswith(('?', '？')) else '请补充想记录的内容或时间。'), {'state':'question'})
    return (f'整理出 {len(rows)} 项，确认后才会添加。', {'state':'pending','rows':rows})


class Core:
    def __init__(self, testing, notify):
        self.test = testing
        self.serial = 0
        self.pending = {}
        self.results = {}
        self.reply = Reply(self.receive)
        self.notify = Notify(notify)
        self.lib = c.CDLL(str(BIN / 'echo_core.dll'))
        self.lib.beginEcho.argtypes = [c.c_int, Reply, Notify]
        self.lib.command.argtypes = [c.c_wchar_p]
        self.lib.command.restype = self.lib.endEcho.restype = None
        self.lib.backup.argtypes = [c.c_wchar_p, c.c_int, c.c_wchar_p]
        if not self.lib.beginEcho(testing, self.reply, self.notify):
            raise RuntimeError('无法打开本机资料库，请检查目录权限和 Windows SQLite 组件。')

    def receive(self, message):
        ticket, status, *lines = message.split('\n')
        if ticket in self.pending:
            callback = self.pending[ticket]
            if status != 'part':
                del self.pending[ticket]
            QTimer.singleShot(0, lambda: callback(status, bytes.fromhex(lines[0]) if lines else b''))
        elif ticket == str(self.serial):
            self.results[ticket] = (status, lines)

    def call(self, op, *args, callback=None):
        self.serial += 1
        ticket = str(self.serial)
        raw = '|'.join([ticket, op] + [str(a).encode().hex() for a in args])
        if len(raw)>500000:
            raise ValueError('内容过长，请分成几次操作。')
        if self.test and op in ('fleetJoin','fleetLeave','fleetRefresh','fleetNotify','fleetRule','ask','stream','askProfile','streamProfile','probe','discover','theme','privateMode'):
            raise ValueError('测试模式禁止外部连接和更改系统设置。')
        if callback:
            self.pending[ticket] = callback
        self.lib.command(raw)
        if callback:
            return ticket
        status, lines = self.results.pop(ticket, ('error', []))
        if status != 'ok':
            raise ValueError({
                'profileSave':'请检查名称是否重复、接口地址、模型及密钥。更换地址需重填密钥。',
                'undoBatch':'项目已有变化或已撤销，未修改任何记录。',
                'removeItem':'记录已有变化或仍有关联的子项，请刷新后重试。',
                'editItem':'记录已变化，请重新打开并检查时间与关联计划。',
                'fleetJoin':'无法加入，请检查密码、隐身设置和网络。',
                'vaultList':'本机无法解密此内容，请使用原 Windows 账户。',
            }.get(op,'操作未完成，请检查输入内容或刷新后重试。'))
        return [[unpack(x) for x in line.split('|')] for line in lines]

    def cards(self, kinds, day='*', search='', done='*', offset=0):
        return self.call('cards', kinds, day, search, done, offset)

    def vault_pages(self, bucket):
        before = '9223372036854775807'
        while True:
            rows = self.call('vaultList', bucket, before)
            if rows:
                yield [(group,key,json.loads(raw)) for _,group,key,raw in rows]
            if len(rows)<8:
                return
            before = rows[-1][0]

    def vault(self, bucket, limit=None):
        out = []
        for page in self.vault_pages(bucket):
            out.extend(page)
            if limit and len(out)>=limit:
                return out[:limit]
        return out

    def chat_change(self, group, old, new):
        """Replace or delete one encrypted turn without reordering the conversation."""
        key = old['id']
        first = self.call('chatBegin',group)
        title = None
        try:
            if not first or (new is not None and new['id'] != key):
                raise ValueError('消息已变化，请重新打开会话。')
            if new is None:
                self.call('vaultDrop',group,key)
            else:
                self.call('chatUpdate',group,key,encode(new))
            if not old.get('branch') and first[0][0] == key and (new is None or old['text'] != new['text']):
                # v0.10 copies the first question into every encrypted row.
                turns = self.vault(group)
                title = turns[-1][2]['text'][:36] if turns else ''
                for _,k,t in turns:
                    if t.get('title') != title:
                        self.call('chatUpdate',group,k,encode(dict(t,title=title)))
            self.call('chatCommit')
        except Exception:
            self.call('chatAbort')
            raise
        return title

    def branch_candidates(self, source, point):
        """Read past the visible window but never include later turns."""
        candidates = []
        for page in self.vault_pages(source):
            for _,key,t in page:
                if not candidates and key!=point:
                    continue
                if not branchable(t):
                    if key==point:
                        raise ValueError('请从已完成的陪伴回复处创建分支。')
                    continue
                candidates.append(t)
        if not candidates:
            raise ValueError('未找到分支起点，请重新打开来源会话。')
        return candidates[::-1]

    def branch(self, source, point, selected, title):
        """Create an independent snapshot using the encrypted chat savepoint."""
        title = title.strip()
        if not 1<=len(title)<=48:
            raise ValueError('请填写 1 到 48 字的分支名称。')
        keys = set(selected)
        if point not in keys:
            raise ValueError('请保留分支起点。')
        group = uid()
        self.call('chatBegin',source)
        try:
            turns = [t for t in self.branch_candidates(source,point) if t['id'] in keys]
            if len(turns)!=len(keys):
                raise ValueError('部分消息已变化，请重新选择。')
            # Allow-list conversational data. Actions, ticket IDs and stars stay in the source.
            fields = ('text','reply','at','epoch','shared','used','listening','advice','quiet','role_id')
            for t in turns:
                item = {k:t[k] for k in fields if k in t}
                # An independent branch cannot validate the parent's derived context.
                if 'summary_override' in t or t.get('context_refs'):
                    item['summary_override'] = ''
                item.update(id=uid(),title=title,inherited=True,branch=dict(source=source,point=point))
                self.save(group,item['id'],item)
            self.call('chatCommit')
        except Exception:
            self.call('chatAbort')
            raise
        return group

    def save(self, bucket, key, obj):
        self.call('vaultSave', bucket, key, encode(obj))

    def commit(self, group, turn, rows, undo=False):
        for row in rows:
            validate(row)
        if len(set(tuple(r[1:]) for r in rows)) != len(rows):
            raise ValueError('有重复项目，请核对。')
        next_turn = dict(turn, reply=('已撤销' if undo else '已添加') + f' {len(rows)} 项。',
                         plan=dict(state='undone' if undo else 'saved', rows=rows))
        self.call('undoBatch' if undo else 'createBatch', group, turn['id'], encode(next_turn) if group else '',
                  *(x for row in rows for x in row))
        turn.update(next_turn)
