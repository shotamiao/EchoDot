"""Cross-process integration test. Run via tests/chat-restart.ps1 only."""
import json
import sys
from pathlib import Path
from unittest.mock import patch
from tempfile import TemporaryDirectory
from PyQt5.QtWidgets import QApplication, QWidget
from PyQt5.QtTest import QTest
import core
import chat


class Fixture(core.Core):
    def clear_drafts(self):
        for _,key,data in self.vault('prefs'):
            if data.get('kind')=='composer-draft':
                self.call('vaultDrop','prefs',key)

    def call(self, op, *args, callback=None):
        if op == 'profiles':
            return [['fake','测试模型','chat','https://example.invalid','fixture',self.stream,'1']]
        if op not in ('ask','stream'):
            return super().call(op, *args, callback=callback)
        # Feed the same ticket, hex and queued Qt callback path as native replies.
        self.request = json.loads(args[-1])
        self.serial += 1
        ticket = str(self.serial)
        self.pending[ticket] = callback
        def emit(status, data):
            self.receive(ticket+'\n'+status+'\n'+data.hex())
        if self.response is None:
            emit('part',b'data: {"choices":[{"delta":{"content":"unfinished"}}]}\n')
            self.late = lambda: emit('ok',b'')
        elif op == 'ask':
            emit('ok',core.encode({'choices':[{'message':{'content':self.response}}]}).encode())
        else:
            data = 'data: '+core.encode({'choices':[{'delta':{'content':self.response}}]})+'\n\ndata: [DONE]\n'
            for chunk in data.encode():
                emit('part',bytes([chunk]))
            emit('ok',b'')
        return ticket


def exchange(page, text, response, stream=True):
    c = page.core
    c.stream = str(int(stream))
    c.response = response
    page.refresh()
    page.input.setPlainText(text)
    with patch.object(chat.Sheet,'exec_',return_value=1):
        page.send()
    assert page.job
    for _ in range(100):
        QTest.qWait(10)
        if not page.job:
            break
    t = page.turns[-1]
    assert not page.job and not t['status'] and t['reply'] == response
    assert not t.get('assistant') and 'plan' not in t
    return [m['content'] for m in c.request['messages']]


FIRST = '我只想吐槽，又让我新建表格'
ANSWER = '忙了一天还要改表格，真够累的。'
PRIVATE = '临时对话里的暗号是星星'
MEMORY = '只在普通会话使用的背景'


def check(page, phase):
    c = page.core
    c.stream = '1'
    page.refresh()
    if phase == 'history':
        check_history(page)
        return
    if phase == 'history-reopen':
        from chat_history import search_pages, export_text
        hits = [hit for batch in search_pages(c,'',True) for hit in batch]
        assert len(hits)==1 and hits[0].rank==27
        assert '修订后' in hits[0].excerpt
        assert len(c.cards('3')) == 0  # Life data stays in memory for this fixture.
        page.open(hits[0].group,hit=hits[0])
        assert page.target.text()=='修订后'
        assert len(page.turns)==30
        with TemporaryDirectory() as directory, patch.object(page.app,'message',create=True):
            path = Path(directory)/'聊天.txt'
            with patch('chat_history.QFileDialog.getSaveFileName',return_value=(str(path),'txt')):
                with patch('chat_history.confirm',return_value=False):
                    page.export_group()
                assert not path.exists()
                with patch('chat_history.confirm',return_value=True):
                    export_text(page.app,[page.turns[2]],'小铃')
                    data = path.read_text('utf-8-sig')
                    assert '修订后' in data and '散步29' not in data
                    page.open(page.group)
                    assert len(page.turns)==24
                    page.export_group()
                    data = path.read_text('utf-8-sig')
                    assert data.index('散步0') < data.index('修订后') < data.index('散步29')
                    assert PRIVATE not in data and MEMORY not in data
        for i in range(55):
            t = dict(id=core.uid(),title='散步0',text=f'新消息{i}',reply='收到',epoch='')
            c.save(page.group,t['id'],t)
        old, = [hit for batch in search_pages(c,'修订后') for hit in batch]
        page.open(old.group,hit=old)
        assert len(page.turns)==85 and page.target.text()=='修订后'
        assert page.body.count()<=100
        page.refresh()
        assert page.target is None and page.turns[-1]['text']=='新消息54'
        return
    if phase == 'write':
        assert not page.turns
        c.save('memory',core.uid(),dict(text=MEMORY))
        messages = exchange(page,FIRST,ANSWER)
        assert '只倾听' in messages[0] and MEMORY not in messages[0]
        assert page.turns[-1]['listening'] and not c.cards('3')
        page.input.setPlainText('重启后继续编辑')
        page.flush_draft()
        assert Path('fixture-companion.db').is_file(), 'disk fixture did not persist'
        return
    if phase == 'check':
        assert len(c.vault('history')) == 1 and len(page.turns) == 5
        assert PRIVATE not in str(page.turns) and page.turns[-1]['reply'] == '好。'
        assert page.turns[-2]['status'] == '已停止' and page.turns[1]['advice']
        return
    assert [t['reply'] for t in page.turns] == [ANSWER]
    assert page.input.toPlainText()=='重启后继续编辑'
    group = page.group
    page.mode.setCurrentIndex(chat.LISTEN)
    messages = exchange(page,'现在帮我想想办法','要不要先问清楚哪张表最急？',False)
    assert not page.roles.drafts() and '重启后继续编辑' not in str(messages)
    assert messages[1:3] == [FIRST,ANSWER]
    assert '只倾听' not in messages[0] and '建议' in messages[0] and MEMORY not in messages[0]
    assert page.mode.currentIndex() == chat.LISTEN and page.turns[-1]['advice']
    assert '只倾听' in exchange(page,'我还是很烦','嗯，我在听。')[0]
    saved = c.vault(group)
    page.temporary.click()
    temp = page.group
    assert page.temp and not page.turns
    messages = exchange(page,PRIVATE,'听到了。',False)
    assert len(messages) == 2 and MEMORY not in messages[0]
    assert exchange(page,'暗号是什么？','星星。')[1] == PRIVATE
    assert not c.vault(temp) and c.vault(group) == saved
    with patch.object(chat,'confirm',return_value=False):
        page.temporary.click()
    assert page.temp and len(page.turns) == 2
    with patch.object(chat,'confirm',return_value=True):
        page.temporary.click()
    assert not page.temp and page.group == group and len(page.turns) == len(saved)
    assert page.mode.currentIndex() == chat.LISTEN
    c.response = None
    page.input.setPlainText('这句话不能带进下一轮')
    with patch.object(chat.Sheet,'exec_',return_value=1):
        page.send()
    QTest.qWait(50)
    assert page.job and page.job['reply'] == 'unfinished'
    page.send()
    assert page.turns[-1]['status'] == '已停止'
    c.late()
    messages = exchange(page,'继续聊表格','好。')
    assert PRIVATE not in str(messages) and FIRST in messages and MEMORY not in str(messages)
    assert 'unfinished' not in messages and '这句话不能带进下一轮' not in messages
    assert not c.vault(temp) and len(c.vault('history')) == 1 and len(c.vault('memory')) == 1
    assert not c.cards('3')


def check_history(page):
    from chat_history import search_pages
    c = page.core
    page.open('')
    group = page.group
    for i in range(30):
        t = dict(id=core.uid(),title='散步0',text=f'散步{i}',reply=f'回音{i}',epoch='')
        c.save(group,t['id'],t)
    hit, = [h for batch in search_pages(c,'回音2',False) for h in batch if h.rank>20]
    page.open(group,hit=hit)
    item = page.turns[2]
    assert item['id']==hit.key
    anchor = chat.tool(chat.I.MORE,'测试菜单',lambda:None)
    page.message_menu(item,anchor)
    menu = anchor.findChild(chat.f.RoundMenu)
    actions = {a.text():a for a in menu.menuActions()}
    assert {'编辑并重发','重新生成','删除本轮','导出本轮','导出整个会话'} <= actions.keys()
    with patch('chat.QApplication') as fake:
        actions['复制回复'].trigger()
        fake.clipboard.return_value.setText.assert_called_once_with('回音2')
    page.input.setPlainText('草稿')
    actions['引用回复'].trigger()
    menu.close()
    page.star(item)
    assert page.input.toPlainText().startswith('> 回音2') and '草稿' in page.input.toPlainText()
    draft = page.input.toPlainText()
    with patch.object(chat.Sheet,'exec_',return_value=0):
        page.retry(item)
    assert not page.job and page.turns[2]['reply']=='回音2'
    c.response = '新回答'
    with patch.object(chat.Sheet,'exec_',return_value=1):
        page.retry(item,'修订后')
    QTest.qWait(120)
    assert not page.job and len(page.turns)==30 and page.input.toPlainText()==draft
    assert page.turns[2]['reply']=='新回答' and page.turns[2]['starred']
    assert '回音3' not in str(c.request) and '回音2' not in str(c.request)
    assert '回音1' in str(c.request) and '修订后' in str(c.request)
    with patch.object(chat.Sheet,'exec_',return_value=1):
        page.retry(page.turns[2])
        page.send()  # stop before the queued response arrives
    QTest.qWait(50)
    assert page.turns[2]['reply']=='新回答' and page.turns[2]['text']=='修订后'
    assert not [h for batch in search_pages(c,PRIVATE) for h in batch]
    saved = dict(id=core.uid(),title='散步0',text='新建待办',assistant=True,reply='草稿')
    c.save(group,saved['id'],saved)
    page.turns.append(saved)
    c.commit(group,saved,[[core.uid(),'3','测试生活记录','',core.today(),'','','','0','']])
    try:
        page.retry(saved)
    except ValueError:
        pass
    else:
        raise AssertionError('confirmed action was regenerated')
    with patch.object(chat,'confirm',return_value=True):
        page.delete_turn(saved)
    assert len(c.cards('3'))==1 and len(c.vault(group))==30
    assert not [h for batch in search_pages(c,'新建待办') for h in batch]


if __name__ == '__main__':
    core.BIN = Path.cwd()
    app = QApplication(['chat-test','-platform','offscreen'])
    owner = QWidget()
    owner.core = Fixture(True,lambda *_:0)
    try:
        check(chat.Chat(owner),sys.argv[1])
        print('PASS',sys.argv[1])
    finally:
        owner.core.lib.endEcho()
