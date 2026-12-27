"""Source-only context checks. Offscreen Qt, simulated replies, no personal data."""
import json
import unittest
from unittest.mock import patch
from PyQt5.QtCore import QTimer
from PyQt5.QtWidgets import QApplication, QWidget
from PyQt5.QtTest import QTest
import chat
from core import uid, encode
from test_chat import Fixture
from chat_context import assemble, summarize


def turn(text, **extra):
    return dict(dict(id=uid(),text=text,reply='回复'+text,title='话题',epoch=''),**extra)


class ContextTests(unittest.TestCase):
    def test_split_and_budget(self):
        turns = [turn('话题'+str(i)) for i in range(12)]
        ctx = assemble(turns,'',count=2)
        self.assertEqual([m['content'] for m in ctx.messages],['话题10','回复话题10','话题11','回复话题11'])
        self.assertNotIn('话题10',str(ctx.notes))
        self.assertIn('话题9',str(ctx.notes))
        long = [turn('长'*5000,reply='答'*8000) for _ in range(45)]
        ctx = assemble(long,'')
        self.assertFalse(ctx.messages)
        self.assertTrue(ctx.notes)
        self.assertLessEqual(len(encode(ctx.notes)),1200)
        self.assertLessEqual(len(encode(assemble([turn('字'*700)]*10,'',count=8).messages)),4800)

    def test_permissions(self):
        for fields in [dict(assistant=True),dict(used=1),dict(epoch='old'),dict(shared=['birthday'])]:
            rows = [turn('之前的内容'),turn('隔离内容',**fields),turn('正常')]
            self.assertFalse(assemble(rows,'',count=1).notes)
        rows = [turn('可以看',shared=['nickname']),turn('失败',status='未完成'),turn('正常')]
        ctx = assemble(rows,'',shared=['nickname'],count=1)
        self.assertIn('可以看',str(ctx.notes))
        self.assertNotIn('失败',str(ctx.notes))
        self.assertFalse(assemble(rows,'',count=1).notes)

    def test_extract_and_correct(self):
        old = turn('嗯。后来决定周五去海边。',reply='需要帮你查车次吗？')
        self.assertIn('周五去海边',summarize(old))
        old['summary_override'] = '周六去海边'
        ctx = assemble([old,turn('后来')],'')
        self.assertIn('周六',str(ctx.notes))
        self.assertNotIn('周五',str(ctx))
        old['summary_override'] = ''
        self.assertNotIn('海边',str(assemble([old],'')))

    def test_dependencies(self):
        source = turn('原约定')
        child = turn('回忆原约定',context_refs=[source['id']])
        grandchild = turn('继续回忆',context_refs=[child['id']])
        self.assertIn('继续回忆',str(assemble([source,child,grandchild],'')))
        self.assertNotIn('回忆',str(assemble([child,grandchild],'')))
        source.update(context_version=uid(),summary_override='新的约定')
        self.assertNotIn('回忆',str(assemble([source,child,grandchild],'')))


class ContextFlow(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.qt = QApplication.instance() or QApplication(['context-test','-platform','offscreen'])
        cls.store = Fixture(True,lambda *_:0)
        cls.store.stream = '0'

    @classmethod
    def tearDownClass(cls):
        cls.store.lib.endEcho()

    def setUp(self):
        self.store.clear_drafts()
        self.owner = QWidget()
        self.owner.resize(960,720)
        self.owner.core = self.store
        self.page = chat.Chat(self.owner)
        self.page.refresh()
        self.group = uid()
        self.rows = [turn('早期暗号是雨伞')]+[turn(f'散步{i}') for i in range(1,31)]
        for t in self.rows:
            self.store.save(self.group,t['id'],t)
        self.page.open(self.group)

    def tearDown(self):
        self.page.deleteLater()
        self.owner.deleteLater()
        QTest.qWait(10)

    def test_older_than_window_and_request(self):
        p = self.page
        self.assertEqual(len(p.turns),24)
        self.store.response = '暗号是雨伞'
        p.input.setPlainText('还记得暗号吗')
        def inspect(d):
            text = d.findChild(chat.f.PlainTextEdit)
            mark = d.findChild(chat.f.CheckBox,'include_summary')
            self.assertFalse(mark.isChecked())
            self.assertNotIn('雨伞',text.toPlainText())
            mark.click()
            self.assertIn('雨伞',text.toPlainText())
            d.findChild(chat.f.ComboBox,'recent_count').setCurrentIndex(0)
            self.sent = json.loads(text.toPlainText())
            self.assertEqual(len(self.sent['messages']),6)
            return 1
        with patch.object(chat.Sheet,'exec_',inspect):
            p.send()
        QTest.qWait(100)
        self.assertEqual(self.sent,self.store.request)
        self.assertIn(self.rows[0]['id'],p.turns[-1]['context_refs'])
        p.set_summary(self.rows[0]['id'],'暗号改为松树')
        p.open(self.group)
        ctx = assemble(p.context_turns(),'',query='暗号')
        self.assertIn('松树',str(ctx.notes))
        self.assertNotIn('雨伞',str(ctx.messages)+str(ctx.notes))
        p.locate_context(self.rows[0]['id'])
        self.assertEqual(p.target.text(),'早期暗号是雨伞')
        with patch.object(chat,'confirm',return_value=True):
            p.delete_turn(p.turns[0])
        ctx = assemble(p.context_turns(),'',query='暗号')
        self.assertNotIn('松树',str(ctx.notes))
        self.assertNotIn('雨伞',str(ctx.messages)+str(ctx.notes))

    def test_isolation_and_retry(self):
        p = self.page
        p.set_summary(self.rows[2]['id'],'只在原话题')
        p.set_summary(self.rows[3]['id'],'')
        child = self.store.branch(self.group,self.rows[4]['id'],[t['id'] for t in self.rows[2:5]],'新话题')
        self.assertNotIn('只在原话题',str(self.store.vault(child)))
        p.open(child)
        self.assertNotIn('散步3',str(assemble(p.context_turns(),'')))
        p.open(self.group)
        self.assertEqual(p.context_turns(p.turns[0])[-1]['text'],'散步6')
        def inspect(d):
            self.assertIsNone(d.findChild(chat.f.CheckBox,'include_summary'))
            self.assertNotIn('只在原话题',d.findChild(chat.f.PlainTextEdit).toPlainText())
            return 0
        with patch.object(chat.Sheet,'exec_',inspect):
            p.input.setPlainText('帮我记下明天开会')
            p.send()
            p.input.clear()
            p.open('',True)
            p.turns = [turn(f'临时{i}') for i in range(8)]
            p.input.setPlainText('继续')
            p.send()

    def test_corrected_source_rewrite(self):
        p = self.page
        p.set_summary(self.rows[0]['id'],'旧的纠正稿')
        p.locate_context(self.rows[0]['id'])
        self.store.response = '改好了'
        with patch.object(chat.Sheet,'exec_',return_value=1):
            p.retry(p.turns[0],'新的约定在周五')
        QTest.qWait(100)
        self.assertIsNone(p.job)
        self.assertNotIn('旧的纠正稿',str(self.store.vault(self.group)))
        ctx = assemble(p.context_turns(),'',query='周五')
        self.assertIn('周五',str(ctx.notes))
        self.assertNotIn('雨伞',str(ctx.notes))
        self.assertNotIn('散步',str(self.store.request))

    def test_live_sheet_and_cancel(self):
        self.owner.show()
        p = self.page
        p.input.setPlainText('未发送的草稿')
        failures = []
        def run():
            d = self.owner.findChild(chat.ContextSheet)
            try:
                self.assertTrue(d.isVisible())
                self.assertIn('4 轮原文',d.info.text())
                d.show_page(30)
                source = d.turns[0]
                def correct(editor):
                    editor.findChild(chat.f.PlainTextEdit).setPlainText('纠正稿')
                    self.assertTrue(editor.validate())
                    return 1
                with patch.object(chat.Sheet,'exec_',correct):
                    d.edit(source)
                self.assertEqual(summarize(d.turns[0]),'纠正稿')
                with patch('chat_context.confirm',return_value=True):
                    d.exclude(d.turns[0])
                    self.assertEqual(summarize(d.turns[0]),'')
                    d.restore(d.turns[0])
                self.assertIn('雨伞',summarize(d.turns[0]))
                d.locate(source['id'])
            except Exception as exc:
                failures.append(exc)
                d.reject()
        QTimer.singleShot(100,run)
        p.manage_context()
        if failures:
            raise failures[0]
        self.assertEqual(p.target.text(),'早期暗号是雨伞')
        def inspect(d):
            history = d.findChild(chat.f.CheckBox,'include_history')
            history.click()
            text = d.findChild(chat.f.PlainTextEdit)
            self.assertEqual(len(json.loads(text.toPlainText())['messages']),2)
            self.assertNotIn('散步',text.toPlainText())
            return 0
        with patch.object(chat.Sheet,'exec_',inspect):
            p.send()
        self.assertIsNone(p.job)
        self.assertEqual(p.input.toPlainText(),'未发送的草稿')

    def test_revoke_before_confirm(self):
        p = self.page
        p.prefs['me'] = {'nickname':'蓝莓'}
        t = self.rows[0]
        self.store.chat_change(self.group,t,dict(t,shared=['nickname']))
        p.input.setPlainText('暗号')
        def inspect(d):
            preview = d.findChild(chat.f.PlainTextEdit)
            d.findChild(chat.f.CheckBox,'include_summary').click()
            nick = d.findChild(chat.f.CheckBox,'share_nickname')
            self.assertNotIn('雨伞',preview.toPlainText())
            nick.click()
            self.assertIn('雨伞',preview.toPlainText())
            nick.click()
            self.assertNotIn('雨伞',preview.toPlainText())
            return 1
        self.store.response = '知道了'
        with patch.object(chat.Sheet,'exec_',inspect):
            p.send()
        QTest.qWait(100)
        self.assertNotIn('雨伞',str(self.store.request))
        self.assertNotIn('蓝莓',str(self.store.request))


if __name__=='__main__':
    unittest.main(verbosity=2)
