"""Source-only tests with simulated replies and an in-memory encrypted vault."""
import unittest
from unittest.mock import patch

from PyQt5.QtCore import QTimer
from PyQt5.QtTest import QTest
from PyQt5.QtWidgets import QApplication, QWidget
import chat
from chat_history import search_pages
from core import uid, today
from test_chat import Fixture, exchange


class BranchTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.qt = QApplication.instance() or QApplication(['branch-test','-platform','offscreen'])
        cls.store = Fixture(True,lambda *_:0)
        cls.store.stream = '0'

    @classmethod
    def tearDownClass(cls):
        cls.store.lib.endEcho()

    def setUp(self):
        self.store.clear_drafts()
        for group,_,_ in self.store.vault('history'):
            self.store.call('vaultDrop',group)
        self.owner = QWidget()
        self.owner.resize(950,720)
        self.owner.core = self.store
        self.page = chat.Chat(self.owner)
        self.page.refresh()
        self.source = self.page.group

    def tearDown(self):
        self.page.deleteLater()
        self.owner.deleteLater()
        QTest.qWait(10)

    def add(self,text,**fields):
        t = dict(id=uid(),title='原会话',text=text,reply='回答'+text,epoch='',at=1234567890000)
        t.update(fields)
        self.store.save(self.source,t['id'],t)
        return t

    def test_selected_snapshot_and_guards(self):
        a = self.add('甲',starred=True,shared=['nickname'],listening=True)
        self.add('不带入')
        b = self.add('乙',advice=True)
        c = self.add('后来的消息')
        before = self.store.vault(self.source)
        branch = self.store.branch(self.source,b['id'],[b['id'],a['id']],'另一个思路')
        rows = [t for _,_,t in reversed(self.store.vault(branch))]
        self.assertEqual([t['text'] for t in rows],['甲','乙'])
        self.assertTrue(rows[0]['listening'] and rows[1]['advice'])
        self.assertFalse(any(t.get('starred') for t in rows))
        self.assertTrue(all(t['title']=='另一个思路' and t['id'] not in (a['id'],b['id']) for t in rows))
        self.assertEqual(rows[0]['branch'],dict(source=self.source,point=b['id']))
        self.assertEqual(len(chat.recent_messages(rows,'')),2)
        self.assertEqual(len(chat.recent_messages(rows,'',['nickname'])),4)
        self.assertEqual(self.store.vault(self.source),before)
        for ids in ([],[a['id']],[b['id'],c['id']],[uid(),b['id']]):
            with self.assertRaises(ValueError):
                self.store.branch(self.source,b['id'],ids,'不可创建')
        self.assertEqual(len(self.store.vault('history')),2)

    def test_no_action_replay(self):
        a = self.add('普通聊天',used=1)
        draft = self.add('草稿',assistant=True,plan=dict(state='pending',rows=[]))
        saved = self.add('待办',assistant=True)
        self.store.commit(self.source,saved,[[uid(),'3','分支不重放','',today(),'','','','0','']])
        stopped = self.add('中断',status='已停止')
        b = self.add('继续')
        self.assertEqual([t['text'] for t in self.store.branch_candidates(self.source,b['id'])],
                         ['普通聊天','继续'])
        for excluded in (draft,saved,stopped):
            with self.assertRaises(ValueError):
                self.store.branch(self.source,b['id'],[excluded['id'],b['id']],'拒绝')
        branch = self.store.branch(self.source,b['id'],[a['id'],b['id']],'普通聊天')
        rows = [t for _,_,t in reversed(self.store.vault(branch))]
        self.assertEqual(len(chat.recent_messages(rows,'')),2)
        self.assertFalse(any('plan' in t for t in rows))
        self.assertEqual(len(self.store.cards('3')),1)

    def test_rollback(self):
        a,b = self.add('一'),self.add('二')
        save = self.store.save
        def fail(group,key,t):
            if t['text']=='二':
                raise ValueError('模拟第二轮写入失败')
            save(group,key,t)
        with patch.object(self.store,'save',side_effect=fail),self.assertRaisesRegex(ValueError,'第二轮'):
            self.store.branch(self.source,b['id'],[a['id'],b['id']],'中断')
        self.assertEqual([g for g,_,_ in self.store.vault('history')],[self.source])
        self.assertEqual(len(self.store.vault(self.source)),2)

    def test_dialog_and_return(self):
        turns = [self.add('原文'+str(i)) for i in range(35)]
        page = self.page
        page.open(self.source)
        self.assertEqual(len(page.turns),24)
        page.input.setPlainText('未发草稿')
        with patch.object(chat.Sheet,'exec_',return_value=0):
            page.fork(page.turns[0])
        self.assertEqual(page.group,self.source)
        def pick(d):
            self.assertEqual(len(d.selected),4)
            self.assertEqual(len(d.candidates),12)
            d.name.setText('周末出游')
            d.select_all()
            self.assertTrue(d.validate())
            return 1
        with patch.object(chat.Sheet,'exec_',pick):
            page.fork(page.turns[0])
        child = page.group
        self.assertNotEqual(child,self.source)
        self.assertEqual(page.input.toPlainText(),'未发草稿')
        page.input.setPlainText('只留在分支')
        with patch.object(chat,'confirm',return_value=True):
            page.go_origin()
            self.assertEqual(page.input.toPlainText(),'未发草稿')
            page.open(child)
            self.assertEqual(page.input.toPlainText(),'只留在分支')
        self.assertEqual(len(page.turns),12)
        self.assertEqual(page.turns[-1]['text'],turns[11]['text'])
        messages = exchange(page,'换个话题','好呀',False)
        self.assertIn('原文11',messages)
        self.assertNotIn('原文12',messages)
        reopened = chat.Chat(self.owner)
        reopened.refresh()
        self.assertEqual(reopened.group,child)
        self.assertEqual(reopened.turns[-1]['branch']['source'],self.source)
        hits = [hit for batch in search_pages(self.store,'周末出游',source=self.source) for hit in batch]
        self.assertEqual([h.group for h in hits],[child])
        reopened.go_origin()
        self.assertEqual(reopened.group,self.source)
        self.assertEqual(reopened.input.toPlainText(),'未发草稿')
        self.assertEqual(reopened.target.text(),'原文11')
        reopened.deleteLater()
        self.assertEqual(len(self.store.vault(self.source)),35)
        self.store.call('vaultDrop',self.source)
        with self.assertRaises(ValueError):
            page.go_origin()
        self.assertEqual(page.group,child)
        self.assertEqual(len(self.store.vault(child)),13)

    def test_temporary_and_busy(self):
        page = self.page
        page.open('',True)
        exchange(page,'临时话题','临时回复')
        with self.assertRaises(ValueError):
            page.fork(page.turns[0])
        self.assertFalse(self.store.vault('history'))
        page.job = page.turns[0]
        with self.assertRaisesRegex(ValueError,'停止'):
            page.fork(page.turns[0])

    def test_quiet_answer_keeps_tone_without_resuming_timer(self):
        p = self.page
        p.mode.setCurrentIndex(chat.QUIET)
        exchange(p,'帮我记一下这个公式','可以用图来理解。',stream=False)
        self.assertTrue(p.quiet.timer.isActive())
        key = p.turns[0]['id']
        child = self.store.branch(self.source,key,[key],'换个思路')
        p.open(child)
        self.assertFalse(p.quiet.timer.isActive())
        self.assertTrue(p.turns[0]['quiet'])
        self.store.response = '另一种理解。'
        with patch.object(chat.Sheet,'exec_',return_value=1):
            p.retry(p.turns[0])
        QTest.qWait(100)
        self.assertIsNone(p.job)
        self.assertIn('安静陪伴',self.store.request['messages'][0]['content'])
        self.assertFalse(p.quiet.timer.isActive())
        self.assertEqual(self.store.vault(child)[0][2]['reply'],'另一种理解。')
        self.assertEqual(self.store.vault(self.source)[0][2]['reply'],'可以用图来理解。')

    def test_nested_and_independent_changes(self):
        a,b = self.add('甲'),self.add('乙')
        s = self.store
        first = s.branch(self.source,b['id'],[a['id'],b['id']],'第一条路线')
        sibling = s.branch(self.source,b['id'],[b['id']],'另一个方向')
        latest = s.vault(first)[0][2]
        second = s.branch(first,latest['id'],[latest['id']],'再想想')
        self.page.open(second)
        self.page.go_origin()
        self.assertEqual(self.page.group,first)
        self.assertEqual(self.page.target.text(),'乙')
        self.page.star(self.page.turns[0])
        with patch.object(chat,'confirm',return_value=True):
            self.page.delete_turn(self.page.turns[0])
        self.assertEqual(s.vault(first)[0][2]['title'],'第一条路线')
        self.assertEqual(len(s.vault(self.source)),2)
        self.assertFalse(s.vault(self.source)[-1][2].get('starred'))
        self.assertEqual(len(s.vault(sibling)),1)
        self.assertEqual(len(s.vault(second)),1)
        hits = [hit.group for batch in search_pages(s,source=self.source) for hit in batch]
        self.assertCountEqual(hits,[first,sibling])
        s.chat_change(self.source,b,None)
        with patch.object(chat,'confirm',return_value=False):
            self.page.go_origin()
        self.assertEqual(self.page.group,first)
        with patch.object(chat,'confirm',return_value=True):
            self.page.go_origin()
        self.assertEqual(self.page.group,self.source)
        self.assertEqual(len(self.page.turns),1)

    def test_live_picker_and_filter(self):
        self.owner.show()
        page = self.page
        turns = [self.add('第'+str(i)+'轮') for i in range(11)]
        page.open(self.source)
        errors = []
        def drive(cls,callback):
            def run():
                d = self.owner.findChild(cls)
                try:
                    callback(d)
                except Exception as exc:
                    errors.append(exc)
                    if d is not None:
                        d.reject()
            QTimer.singleShot(200,run)
        def pick(d):
            self.assertTrue(d.isVisible())
            d.name.setText('  ')
            d.yesButton.click()
            self.assertTrue(d.error.isVisible())
            d.name.setText('海边散步')
            d.only_point()
            QTest.qWait(40)
            next(b for b in d.findChildren(chat.f.PushButton) if b.isVisible() and b.text()=='更早的对话').click()
            QTest.qWait(40)
            self.assertEqual(d.offset,8)
            next(b for b in d.findChildren(chat.f.CheckBox) if b.isVisible()).click()
            self.assertEqual(d.selected,{turns[2]['id'],turns[-1]['id']})
            d.yesButton.click()
            self.assertTrue(d.group)
            d.yesButton.click()
        drive(chat.BranchPicker,pick)
        page.fork(page.turns[-1])
        if errors:
            raise errors[0]
        self.assertEqual([t['text'] for t in page.turns],['第2轮','第10轮'])
        self.assertEqual(len(self.store.vault('history')),2)
        self.assertIn('海边散步',page.branch_name.text())
        child = page.group
        page.go_origin()
        def history(d):
            d.children_only.click()
            QTest.qWait(100)
            self.assertEqual(d.count,1)
            next(b for b in d.findChildren(chat.f.PushButton) if b.isVisible() and b.text()=='打开').click()
        drive(chat.History,history)
        page.history()
        if errors:
            raise errors[0]
        self.assertEqual(page.group,child)


if __name__=='__main__':
    unittest.main(verbosity=2)
