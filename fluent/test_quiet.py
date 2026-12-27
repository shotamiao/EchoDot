"""Local quiet sessions with real offscreen Qt controls and no network or disk."""
import json
import unittest
from unittest.mock import patch
from PyQt5.QtWidgets import QApplication, QWidget
from PyQt5.QtTest import QTest
import chat


class Offline:
    def __init__(self):
        self.requests = []
        self.profiles = []
        self.reads = []

    def vault(self,bucket,limit=None):
        self.reads.append(bucket)
        if bucket=='memory':
            return [('memory','one',{'text':'私密记忆'})]
        return []

    def vault_pages(self,bucket):
        return iter([self.vault(bucket)])

    def call(self,op,*args,callback=None):
        if op=='profiles':
            return self.profiles
        if op=='ask':
            self.requests.append(json.loads(args[-1]))
            self.respond = callback
            return
        raise AssertionError(op)


class QuietTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.qt = QApplication.instance() or QApplication(['quiet','-platform','offscreen'])

    def setUp(self):
        self.owner = QWidget()
        self.owner.core = self.core = Offline()
        self.owner.resize(900,680)
        self.owner.go = self.fail
        self.p = chat.Chat(self.owner)
        self.p.resize(620,540)
        self.p.refresh()
        self.p.show()
        self.core.reads.clear()

    def tearDown(self):
        self.owner.deleteLater()
        self.p.deleteLater()
        QTest.qWait(5)

    def start(self):
        self.p.mode.setCurrentIndex(4)
        self.assertEqual(self.p.mode.currentText(),'安静陪伴')
        self.assertTrue(self.p.quiet.isVisible())
        return self.p.quiet

    def test_start_and_end_without_model_or_history(self):
        p = self.p
        p.mode.setCurrentIndex(chat.LISTEN)
        for text in ['小铃，安静陪我一会儿吧。','开启安静陪伴']:
            p.input.setPlainText(text)
            p.send()
            self.assertEqual(p.mode.currentText(),'安静陪伴')
            self.assertFalse(p.input.toPlainText())
        p.input.setPlainText('结束安静陪伴')
        p.send()
        self.assertEqual(p.mode.currentIndex(),chat.LISTEN)
        self.assertFalse(p.turns or self.core.requests or self.core.reads)

    def test_only_direct_commands(self):
        for text in ['他说安静陪我一会儿','> 开启安静陪伴','不要安静陪伴',
                     '安静陪伴是什么意思？','安静陪我一会儿，提醒我喝水']:
            self.assertEqual(chat.message_mode(chat.CHAT,text),
                             chat.ASSISTANT if '提醒' in text else chat.CHAT)
        self.assertEqual(chat.message_mode(chat.CHAT,'陪我安静一会儿'),4)
        self.assertEqual(chat.message_mode(4,'帮我记一下这个公式'),4)

    def test_personal_name_and_exit_alias(self):
        p = self.p
        p.prefs['name'] = '棉花糖'
        p.input.setPlainText('棉花糖，能不能安静地陪着我一会儿？')
        p.send()
        self.assertEqual(p.mode.currentIndex(),4)
        p.input.setPlainText('可以继续聊天了')
        p.send()
        self.assertEqual(p.mode.currentIndex(),chat.CHAT)
        self.assertFalse(self.core.requests or p.turns)

    def test_visible_mini_follows_theme(self):
        q = self.start()
        initial = chat.f.qconfig.theme
        try:
            chat.f.setTheme(chat.f.Theme.LIGHT,save=False)
            q.float_btn.click()
            QTest.qWait(10)
            light = q.mini.grab().toImage().pixelColor(3,3).lightness()
            chat.f.setTheme(chat.f.Theme.DARK,save=False)
            QTest.qWait(10)
            dark = q.mini.grab().toImage().pixelColor(3,3).lightness()
            self.assertLess(dark,light-80)
        finally:
            chat.f.setTheme(initial,save=False)

    def test_refresh_and_popup_preserve_draft(self):
        p = self.p
        p.input.setPlainText('私人草稿')
        q = self.start()
        q.activity.setCurrentIndex(1)
        q.float_btn.click()
        self.assertTrue(q.mini.isVisible())
        self.assertIn('听歌',q.mini.windowTitle())
        self.assertNotIn('私人草稿',q.mini.windowTitle())
        p.refresh()
        q.mini.close()
        self.assertFalse(q.mini.isVisible())
        self.assertTrue(q.timer.isActive())
        self.assertEqual(q.activity.currentIndex(),1)
        q.float_btn.click()
        q.end_btn.click()
        self.assertFalse(q.timer.isActive() or q.mini.isVisible())
        self.assertEqual(p.input.toPlainText(),'私人草稿')
        self.assertFalse(p.turns or self.core.requests or self.core.reads)

    def test_deadline_uses_elapsed_time_and_returns_silently(self):
        p = self.p
        p.mode.setCurrentIndex(chat.ADVICE)
        q = self.start()
        q.duration.setCurrentIndex(1)
        q.float_btn.click()
        q.started -= 1498
        q.tick()
        self.assertTrue(q.timer.isActive())
        self.assertEqual(q.clock.text(),q.mini_clock.text())
        self.assertIn('00:0',q.clock.text())
        q.started -= 4
        q.tick()
        self.assertEqual(p.mode.currentIndex(),chat.ADVICE)
        self.assertFalse(q.timer.isActive() or q.mini.isVisible())
        self.assertFalse(p.turns or self.core.requests or self.core.reads)

    def test_switch_only_ends_session_on_success(self):
        q = self.start()
        self.p.input.setPlainText('草稿')
        with patch.object(chat,'confirm',return_value=False):
            self.p.switch_temp(True)
        self.assertTrue(q.timer.isActive())
        self.p.input.clear()
        self.p.switch_temp(True)
        self.assertFalse(q.timer.isActive())
        self.p.switch_temp(False)
        self.assertEqual(self.p.mode.currentIndex(),chat.CHAT)
        self.assertFalse(q.isVisible())

    def test_only_explicit_question_uses_model(self):
        p = self.p
        self.core.profiles = [['fake','测试','chat','https://example.invalid','fixture','0','1']]
        p.open('',True)
        q = self.start()
        p.input.setPlainText('帮我记一下这个公式')
        with patch.object(chat.Sheet,'exec_',return_value=0):
            p.send()
        self.assertFalse(self.core.requests or p.turns)
        with patch.object(chat.Sheet,'exec_',return_value=1):
            p.send()
        self.assertFalse(p.mode.isEnabled())
        self.assertEqual(len(self.core.requests),1)
        self.assertIn('安静陪伴',self.core.requests[0]['messages'][0]['content'])
        self.assertFalse(p.turns[0]['assistant'])
        self.core.respond('ok',b'{"choices":[{"message":{"content":"ok"}}]}')
        self.assertTrue(p.mode.isEnabled() and q.timer.isActive())
        self.assertEqual(p.turns[0]['reply'],'ok')
        self.assertTrue(p.turns[0]['quiet'])
        self.assertEqual(len(self.core.requests),1)

    def test_memory_requires_opt_in(self):
        p = self.p
        self.core.profiles = [['fake','测试','chat','https://example.invalid','fixture','0','1']]
        p.refresh()
        self.start()
        p.input.setPlainText('怎么理解这道题？')
        def preview(d):
            self.assertNotIn('私密记忆',d.findChild(chat.f.PlainTextEdit).toPlainText())
            return 0
        with patch.object(chat.Sheet,'exec_',preview):
            p.send()
        self.assertFalse(self.core.requests or p.turns)

    def test_timeout_during_reply_does_not_interrupt_or_restart(self):
        p = self.p
        self.core.profiles = [['fake','测试','chat','https://example.invalid','fixture','0','1']]
        p.open('',True)
        q = self.start()
        q.duration.setCurrentIndex(1)
        p.input.setPlainText('什么是向量？')
        with patch.object(chat.Sheet,'exec_',return_value=1):
            p.send()
        q.started -= 1501
        q.tick()
        self.assertIsNotNone(p.job)
        self.core.respond('ok',b'{"choices":[{"message":{"content":"ok"}}]}')
        self.assertEqual(p.mode.currentIndex(),chat.CHAT)
        self.assertFalse(q.timer.isActive())
        self.assertEqual(p.turns[0]['reply'],'ok')
        self.assertEqual(len(self.core.requests),1)


if __name__=='__main__':
    unittest.main(verbosity=2)
