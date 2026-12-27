"""Source-only chat profile tests. Uses the existing DLL in memory mode."""
import json
import unittest
from unittest.mock import patch
from PyQt5.QtCore import QTimer
from PyQt5.QtTest import QTest
from PyQt5.QtWidgets import QApplication, QWidget
import chat
import core
from test_chat import Fixture


class ProfileTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.qt = QApplication.instance() or QApplication(['profile-test','-platform','offscreen'])
        cls.store = Fixture(True,lambda *_:0)
        cls.store.stream = '0'

    @classmethod
    def tearDownClass(cls):
        cls.store.lib.endEcho()

    def setUp(self):
        self.store.clear_drafts()
        self.store.call('vaultDrop','prefs',core.PREFS_KEY)
        self.owner = QWidget()
        self.owner.resize(980,720)
        self.owner.core = self.store
        self.page = chat.Chat(self.owner)
        self.page.refresh()
        self.page.open('')

    def tearDown(self):
        self.page.deleteLater()
        self.owner.deleteLater()
        QTest.qWait(10)

    def preview(self,text,inspect):
        self.page.input.setPlainText(text)
        with patch.object(chat.Sheet,'exec_',inspect):
            self.page.send()
        if self.page.job:
            QTest.qWait(100)
            self.assertIsNone(self.page.job)

    def test_form_and_reopen(self):
        def fill(d):
            name = d.findChild(chat.f.LineEdit,'me_nickname')
            self.assertIsNotNone(name)
            name.setText('小橙')
            birthday = d.findChild(chat.f.LineEdit,'me_birthday')
            birthday.setText('02-30')
            self.assertFalse(d.validate())
            birthday.setText('02-29')
            d.findChild(chat.f.ComboBox,'style_length').setCurrentIndex(1)
            self.assertTrue(d.validate())
            return 1
        with patch.object(chat.Sheet,'exec_',fill):
            self.page.preferences()
        reopened = chat.Chat(self.owner)
        reopened.refresh()
        self.assertEqual(reopened.prefs['name'],'小铃')
        self.assertEqual(reopened.prefs['me'],dict(nickname='小橙',birthday='02-29'))
        self.assertEqual(reopened.prefs['style'],dict(length='简短'))
        reopened.deleteLater()

    def test_invalid_role_or_profile_keeps_editor_and_blocks_shortcuts(self):
        def inspect(d):
            tabs = d.findChild(chat.f.SegmentedWidget)
            tabs.setCurrentItem('style')
            name = d.findChild(chat.f.LineEdit,'role_name')
            name.clear()
            self.assertFalse(d.validate())
            self.assertEqual(tabs.currentItem(),tabs.items['role'])
            name.setText('小铃')
            d.findChild(chat.f.LineEdit,'me_birthday').setText('02-30')
            d.findChild(chat.f.PushButton,'save_care').click()
            self.assertEqual(tabs.currentItem(),tabs.items['me'])
            return 0
        with patch.object(chat.Sheet,'exec_',inspect),patch.object(self.page.care,'settings') as care:
            self.page.preferences()
            care.assert_not_called()
        self.assertFalse(self.store.vault('prefs'))

    def test_care_shortcut_does_not_reset_unchanged_context(self):
        epoch = self.page.prefs['epoch']
        def inspect(d):
            d.findChild(chat.f.SegmentedWidget).setCurrentItem('memory')
            d.findChild(chat.f.PushButton,'save_care').click()
            return 1
        with patch.object(chat.Sheet,'exec_',inspect),patch.object(self.page.care,'settings') as care:
            self.page.preferences()
            care.assert_called_once_with()
        self.assertEqual(self.page.prefs['epoch'],epoch)

    def test_tabs_and_cancel(self):
        self.owner.resize(754,580)
        self.owner.show()
        result = []
        def navigate():
            d = self.owner.findChild(chat.Sheet)
            try:
                tabs = d.findChild(chat.f.SegmentedWidget)
                nickname = d.findChild(chat.f.LineEdit,'me_nickname')
                for key in ['role','me','memory','me']:
                    tabs.items[key].click()
                    QTest.qWait(40)
                    result.append(nickname.isVisible())
                nickname.setText('不要保存')
                result.append(d.scroller.verticalScrollBar().maximum()>0)
            finally:
                d.reject()
        QTimer.singleShot(200,navigate)
        self.page.preferences()
        self.assertEqual(result,[False,True,False,True,True])
        self.assertFalse(self.store.vault('prefs'))

    def test_style_and_removed_details(self):
        self.page.save_prefs(me=dict(nickname='旧称呼'),style=dict(emoji='不用表情'))
        def inspect(d):
            preview = d.findChild(chat.f.PlainTextEdit)
            self.assertIn('不用表情',preview.toPlainText())
            next(w for w in d.findChildren(chat.f.CheckBox) if w.text()=='使用回复偏好').click()
            self.assertNotIn('不用表情',preview.toPlainText())
            return 0
        self.preview('聊聊今天',inspect)
        previous = self.page.prefs['epoch']
        def clear_name(d):
            d.findChild(chat.f.LineEdit,'me_nickname').clear()
            self.assertTrue(d.validate())
            return 1
        with patch.object(chat.Sheet,'exec_',clear_name):
            self.page.preferences()
        self.assertNotEqual(previous,self.page.prefs['epoch'])
        self.assertNotIn('旧称呼',str(self.store.vault('prefs')))
        self.assertEqual(self.page.input.toPlainText(),'聊聊今天')

    def test_preview_consent_and_context(self):
        self.page.save_prefs(me=dict(nickname='小橙',interests='观星'),style=dict(tone='轻松'))
        self.store.response = '小橙，今晚想聊什么？'
        def choose(d):
            def body():
                return json.loads(d.findChild(chat.f.PlainTextEdit).toPlainText())['messages']
            self.assertNotIn('小橙',str(body()))
            self.assertIn('轻松',str(body()))
            d.findChild(chat.f.CheckBox,'share_nickname').click()
            self.assertIn('小橙',str(body()))
            self.assertNotIn('观星',str(body()))
            self.assertIn('小铃',str(body()))
            self.sent = body()
            return 1
        self.preview('晚上好',choose)
        self.assertEqual(self.sent,self.store.request['messages'])
        self.assertEqual(self.page.turns[-1]['shared'],['nickname'])
        def followup(d):
            preview = d.findChild(chat.f.PlainTextEdit)
            self.assertNotIn('小橙',preview.toPlainText())
            d.findChild(chat.f.CheckBox,'share_nickname').click()
            self.assertIn(self.store.response,preview.toPlainText())
            d.findChild(chat.f.CheckBox,'share_nickname').click()
            self.assertNotIn('小橙',preview.toPlainText())
            return 0
        self.preview('刚刚说到哪了',followup)
        self.assertEqual(len(self.page.turns),1)
        self.assertEqual(self.page.input.toPlainText(),'刚刚说到哪了')

    def test_private_and_task_requests(self):
        self.page.save_prefs(me=dict(nickname='小橙'),style=dict(tone='轻松'))
        def inspect(d):
            text = d.findChild(chat.f.PlainTextEdit).toPlainText()
            self.assertNotIn('小橙',text)
            self.assertNotIn('轻松',text)
            self.assertIsNone(d.findChild(chat.f.CheckBox,'share_nickname'))
            return 0
        self.preview('帮我记下明天开会',inspect)
        self.page.input.clear()
        self.page.open('',True)
        self.preview('晚上好',inspect)


if __name__ == '__main__':
    unittest.main(verbosity=2)
