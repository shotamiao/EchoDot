"""Role boundaries using encrypted, in-memory Windows fixtures and a fake model."""
import json
import unittest
from unittest.mock import patch
from PyQt5.QtTest import QTest
from PyQt5.QtWidgets import QApplication,QWidget
import chat
from chat_history import search_pages
from core import uid,PREFS_KEY
from test_chat import Fixture,exchange


class RoleTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.qt = QApplication.instance() or QApplication(['roles','-platform','offscreen'])
        cls.s = Fixture(True,lambda *_:0)

    @classmethod
    def tearDownClass(cls):
        cls.s.lib.endEcho()

    def setUp(self):
        for group,_,_ in self.s.vault('history'):
            self.s.call('vaultDrop',group)
        for bucket in ('prefs','memory'):
            for _,key,_ in self.s.vault(bucket):
                self.s.call('vaultDrop',bucket,key)
        self.s.stream = '0'
        self.owner = QWidget()
        self.owner.resize(950,730)
        self.owner.core = self.s
        self.old = uid()
        t = dict(id=uid(),text='旧秘密',reply='旧回复',title='旧标题',epoch='')
        self.s.save(self.old,t['id'],t)
        self.key = uid()
        self.s.save('memory',self.key,dict(text='旧记忆'))
        self.s.save('prefs',PREFS_KEY,dict(name='小铃',me=dict(nickname='旧称呼'),care=dict(level=2)))
        self.p = chat.Chat(self.owner)
        self.p.refresh()

    def tearDown(self):
        self.p.deleteLater()
        self.owner.deleteLater()
        QTest.qWait(12)

    def another(self):
        self.assertTrue(hasattr(self.p,'roles'),'缺少独立角色存储')
        key = self.p.roles.create('小雨','喜欢旅行。')
        self.p.switch_role(key)
        return key

    def test_directory_filters_and_routes_current_role(self):
        p = self.p
        key = p.roles.create('River','不要展示的设定')
        p.roles.archive(key,True)
        def inspect(d):
            d.query.setText(' river ')
            self.assertEqual(d.matches,[])
            d.archived.click()
            self.assertEqual(d.matches,[key])
            d.query.clear()
            self.assertEqual(d.matches,[key])
            d.archived.click()
            self.assertEqual(d.matches,[PREFS_KEY])
            d.findChild(chat.f.PushButton,'manage_memory').click()
            return 0
        with patch.object(chat.Sheet,'exec_',inspect),patch.object(p,'memory_center') as open_memory:
            p.manage_roles()
            open_memory.assert_called_once_with()
        self.assertEqual(p.roles.current,PREFS_KEY)

    def test_history_dates_and_reset(self):
        from chat_history import date_label
        from datetime import date
        today = date(2026,1,1)
        self.assertEqual(date_label(today,today),'今天')
        self.assertEqual(date_label(date(2025,12,31),today),'昨天')
        self.assertIn('2025',date_label(date(2025,12,30),today))
        self.assertNotIn('2026',date_label(date(2026,1,3),today))
        d = chat.History(self.p)
        d.query.setText('找不到')
        d.stars.click()
        d.children_only.click()
        d.reset_filters()
        QTest.qWait(70)
        self.assertEqual(d.count,1)
        self.assertFalse(d.stars.isChecked() or d.children_only.isChecked() or d.query.text())
        d.deleteLater()

    def test_history_cancel_keeps_filtered_view_and_draft(self):
        p = self.p
        p.open('')
        p.input.setPlainText('未发送的草稿')
        d = chat.History(p)
        d.query.setText('旧标题')
        d.reset()
        QTest.qWait(70)
        with patch('chat.confirm',return_value=0),patch.object(d,'accept') as accept:
            next(w for w in d.findChildren(chat.f.PushButton) if w.text()=='定位').click()
            accept.assert_not_called()
        self.assertEqual(p.input.toPlainText(),'未发送的草稿')
        self.assertEqual(d.query.text(),'旧标题')
        d.deleteLater()

    def test_drafts_follow_role_and_session_without_sending(self):
        p = self.p
        other = p.roles.create('小雨','')
        p.input.setPlainText('旧会话\n未发送 🌙')
        cursor = p.input.textCursor()
        cursor.setPosition(3)
        p.input.setTextCursor(cursor)
        with patch.object(chat,'confirm',return_value=True):
            p.open('')
            empty = p.group
            self.assertFalse(p.input.toPlainText())
            p.input.setPlainText('留给小铃的新话题')
            p.switch_role(other)
            self.assertFalse(p.input.toPlainText())
            self.assertFalse(p.roles.drafts())
            p.input.setPlainText('小雨的草稿')
            p.switch_role(PREFS_KEY)
            self.assertEqual(p.group,empty)
            self.assertEqual(p.input.toPlainText(),'留给小铃的新话题')
            p.open(self.old)
            self.assertEqual(p.input.toPlainText(),'旧会话\n未发送 🌙')
            self.assertEqual(p.input.textCursor().position(),3)
            self.assertEqual(len(p.roles.records),2)
            self.assertFalse([h for batch in search_pages(p.roles,'未发送') for h in batch])
            messages = exchange(p,'新问题','好',False)
            self.assertNotIn('草稿',str(messages))
            self.assertNotIn(self.old,p.roles.drafts())
            self.assertIn(empty,p.roles.drafts())
            p.switch_role(other)
            self.assertEqual(p.input.toPlainText(),'小雨的草稿')

    def test_draft_autosave_temporary_isolation_and_clear(self):
        p = self.p
        p.input.setPlainText('保留这一段')
        QTest.qWait(650)
        reopened = chat.Chat(self.owner)
        reopened.refresh()
        self.assertEqual(reopened.input.toPlainText(),'保留这一段')
        with patch.object(chat,'confirm',return_value=True):
            p.switch_temp(True)
            self.assertFalse(p.input.toPlainText())
            p.input.setPlainText('临时机密')
            QTest.qWait(650)
            p.flush_draft()
            self.assertNotIn('临时机密',str(self.s.vault('prefs')))
            p.switch_temp(False)
        self.assertEqual(p.input.toPlainText(),'保留这一段')
        p.input.clear()
        p.flush_draft()
        self.assertNotIn('保留这一段',str(self.s.vault('prefs')))
        reopened.deleteLater()

    def test_draft_history_discard_and_delete(self):
        p = self.p
        p.input.setPlainText('保留聊天')
        p.flush_draft()
        d = chat.History(p)
        d.drafts_only.click()
        d.query.setText('保留聊天')
        d.reset()
        QTest.qWait(80)
        self.assertEqual(d.count,1)
        with patch('chat_history.confirm',return_value=True):
            d.discard(self.old)
            self.assertTrue(p.turns)
            self.assertFalse(p.input.toPlainText())
            p.input.setPlainText('跟随会话删除')
            p.flush_draft()
            d.remove(self.old)
        self.assertFalse(p.roles.drafts() or p.input.toPlainText() or self.s.vault(self.old))
        d.timer.stop()
        d.deleteLater()

    def test_save_failure_leaves_draft_and_no_partial_send(self):
        p = self.p
        p.input.setPlainText('珍贵草稿')
        with patch.object(self.s,'save',side_effect=ValueError('存储失败')),patch.object(chat,'confirm',return_value=True):
            with self.assertRaises(ValueError):
                p.open('')
        self.assertEqual(p.group,self.old)
        p.flush_draft()
        original = self.s.call
        def fail_drop(op,*args,**kwargs):
            if op=='vaultDrop' and args[0]=='prefs':
                raise ValueError('清除失败')
            return original(op,*args,**kwargs)
        with patch.object(self.s,'call',side_effect=fail_drop),patch.object(chat.Sheet,'exec_',return_value=1):
            with self.assertRaises(ValueError):
                p.send()
        self.assertEqual(len(self.s.vault(self.old)),1)
        self.assertEqual(p.input.toPlainText(),'珍贵草稿')
        self.assertFalse(p.job)
        with patch.object(self.s,'save',side_effect=ValueError('写消息失败')),patch.object(chat.Sheet,'exec_',return_value=1):
            with self.assertRaises(ValueError):
                p.send()
        self.assertIn('珍贵草稿',str(self.s.vault('prefs')))
        self.assertEqual(p.input.toPlainText(),'珍贵草稿')

    def test_open_unsent_draft_from_history_after_reopen(self):
        p = self.p
        p.open('')
        draft = p.group
        p.input.setPlainText('新话题 先写一半')
        with patch.object(chat,'confirm',return_value=True):
            p.open(self.old)
        exchange(p,'今天聊得很开心','我也是',False)
        reopened = chat.Chat(self.owner)
        reopened.refresh()
        self.assertEqual(reopened.group,self.old)
        d = chat.History(reopened)
        d.drafts_only.click()
        d.query.setText('一半 新话题')
        d.reset()
        QTest.qWait(80)
        with patch.object(d,'accept') as accepted:
            next(b for b in d.findChildren(chat.f.PushButton) if b.text()=='继续写').click()
            accepted.assert_called_once_with()
        self.assertEqual(reopened.group,draft)
        self.assertEqual(reopened.input.toPlainText(),'新话题 先写一半')
        self.assertFalse(reopened.turns)
        self.assertEqual(len(self.s.vault('history')),1)
        with patch.object(chat.Sheet,'exec_',return_value=0):
            reopened.send()
        self.assertTrue(reopened.roles.draft(draft))
        d.deleteLater()
        reopened.deleteLater()

    def test_legacy_is_default_and_switch_survives_restart(self):
        p = self.p
        self.assertEqual(p.turns[0]['text'],'旧秘密')
        key = self.another()
        self.assertFalse(p.turns or p.prefs.get('me') or p.care.config['level'])
        self.assertEqual(p.prefs['name'],'小雨')
        p.save_prefs(me={'nickname':'小雨的称呼'})
        p.care.save(dict(level=1))
        exchange(p,'只和小雨说','嗯',False)
        self.assertNotIn('旧',str(self.s.request))
        other = chat.Chat(self.owner)
        other.refresh()
        self.assertEqual(other.roles.current,key)
        self.assertEqual(other.turns[0]['text'],'只和小雨说')
        other.switch_role(PREFS_KEY)
        self.assertEqual(other.group,self.old)
        self.assertEqual(other.prefs['me']['nickname'],'旧称呼')
        self.assertEqual(other.care.config['level'],2)
        other.deleteLater()

    def test_history_branch_and_foreign_ids(self):
        p = self.p
        original = p.turns[0]
        key = self.another()
        self.assertFalse([h for batch in search_pages(p.roles,'旧',False) for h in batch])
        for action in (lambda:p.open(self.old),lambda:p.roles.drop_group(self.old),
                       lambda:p.retry(original),lambda:p.roles.branch(self.old,original['id'],[original['id']],'错')):
            with self.assertRaises(ValueError):
                action()
        exchange(p,'雨滴','收到',False)
        point = p.turns[-1]['id']
        branch = p.roles.branch(p.group,point,[point],'下雨')
        p.open(branch)
        self.assertEqual(p.turns[0]['role_id'],key)
        p.switch_role(PREFS_KEY)
        self.assertEqual(p.group,self.old)
        self.assertFalse([h for b in search_pages(p.roles,'雨',False) for h in b])
        with self.assertRaises(ValueError):
            p.open(branch)

    def test_explicit_share_requires_opt_in_and_can_be_revoked(self):
        p = self.p
        key = self.another()
        self.assertFalse(p.roles.memories())
        with self.assertRaises(ValueError):
            p.roles.delete_memory(self.key)
        p.switch_role(PREFS_KEY)
        p.roles.share(self.key,[key])
        p.switch_role(key)
        self.assertEqual(p.roles.memories()[0][2]['text'],'旧记忆')
        with self.assertRaises(ValueError):
            p.roles.share(self.key,[])
        def inspect(d):
            preview = d.findChild(chat.f.PlainTextEdit)
            self.assertNotIn('旧记忆',preview.toPlainText())
            d.findChild(chat.f.CheckBox,'shared_memory').click()
            self.assertIn('旧记忆',preview.toPlainText())
            return 1
        self.s.response = '引用了旧记忆'
        p.input.setPlainText('还记得吗')
        with patch.object(chat.Sheet,'exec_',inspect):
            p.send()
        QTest.qWait(100)
        p.switch_role(PREFS_KEY)
        p.roles.share(self.key,[])
        p.switch_role(key)
        self.assertFalse(p.roles.memories())
        exchange(p,'再来聊聊','好',False)
        self.assertNotIn('旧记忆',str(self.s.request))

    def test_tool_denied_before_preview_and_after_revocation(self):
        self.another()
        p = self.p
        p.input.setPlainText('帮我记下明天开会')
        with patch.object(chat.Sheet,'exec_',side_effect=AssertionError),self.assertRaises(ValueError):
            p.send()
        self.assertFalse(p.job or p.turns)
        p.save_prefs(allow_life=True)
        self.s.response = json.dumps({'items':[dict(kind='task',title='开会')]})
        with patch.object(chat.Sheet,'exec_',return_value=1):
            p.send()
        QTest.qWait(80)
        self.assertIn('plan',p.turns[0])
        p.save_prefs(allow_life=False)
        with self.assertRaises(ValueError):
            p.review(p.turns[0],False)
        self.assertFalse(self.s.cards('3'))

    def test_switch_preserves_cancel_and_blocks_busy_temporary(self):
        p = self.p
        key = self.another()
        p.mode.setCurrentIndex(chat.QUIET)
        p.input.setPlainText('不能串过去')
        with patch.object(chat,'confirm',return_value=False):
            p.switch_role(PREFS_KEY)
        self.assertEqual(p.roles.current,key)
        self.assertTrue(p.quiet.timer.isActive())
        with patch.object(chat,'confirm',return_value=True):
            p.switch_role(PREFS_KEY)
        self.assertFalse(p.input.toPlainText() or p.quiet.timer.isActive())
        p.job = {'id':'busy'}
        with self.assertRaises(ValueError):
            p.switch_role(key)
        p.job = None
        p.open('',True)
        with self.assertRaises(ValueError):
            p.switch_role(key)

    def test_removed_model_does_not_fall_back(self):
        self.another()
        p = self.p
        p.save_prefs(model_id='unavailable')
        p.refresh()
        self.assertIsNone(p.profile)
        p.switch_role(PREFS_KEY)
        self.assertEqual(p.profile[0],'fake')

    def test_manager_create_archive_and_restore(self):
        p = self.p
        self.assertTrue(hasattr(p,'manage_roles'))
        def create(d):
            name = d.findChild(chat.f.LineEdit,'role_name')
            name.setText('小铃')
            self.assertFalse(d.validate())
            name.setText('小满')
            d.findChild(chat.f.ComboBox,'role_model').setCurrentIndex(1)
            self.assertFalse(d.findChild(chat.f.CheckBox,'role_life').isChecked())
            return int(d.validate())
        with patch.object(chat.Sheet,'exec_',create):
            p.new_role()
        self.assertEqual(p.prefs['name'],'小满')
        self.assertEqual(p.prefs['model_id'],'fake')
        key = p.roles.current
        with self.assertRaises(ValueError):
            p.roles.archive(key,True)
        p.switch_role(PREFS_KEY)
        p.roles.archive(key,True)
        with self.assertRaises(ValueError):
            p.switch_role(key)
        p.roles.archive(key,False)
        p.switch_role(key)
        self.assertEqual(p.prefs['name'],'小满')

    def test_share_form_and_edit_revoke(self):
        p = self.p
        key = self.another()
        p.switch_role(PREFS_KEY)
        self.assertTrue(hasattr(p,'share_memory'))
        def choose(d):
            d.findChild(chat.f.CheckBox,'reader_'+key).click()
            return int(d.validate())
        with patch.object(chat.Sheet,'exec_',choose):
            p.share_memory(self.key)
        p.switch_role(key)
        self.assertEqual(len(p.roles.memories()),1)
        p.switch_role(PREFS_KEY)
        p.roles.save_memory(self.key,dict(text='新内容'))
        p.switch_role(key)
        self.assertFalse(p.roles.memories())

    def test_pinned_request_uses_selected_credential_without_global_switch(self):
        p = self.p
        self.another()
        p.save_prefs(model_id='b'*32)
        base = self.s.call
        sent = []
        def call(op,*args,callback=None):
            if op=='profiles':
                return base(op)+[['b'*32,'备用','chat','https://other.invalid','model-b','0','0']]
            if op=='askProfile':
                sent.append(args)
                return base('ask',*args[1:],callback=callback)
            self.assertNotIn(op,('ask','profileUse'))
            return base(op,*args,callback=callback)
        with patch.object(self.s,'call',side_effect=call):
            exchange(p,'你好','回复',False)
        self.assertEqual(sent[0][:4],('b'*32,'chat','https://other.invalid','model-b'))
        self.assertEqual(json.loads(sent[0][-1])['model'],'model-b')
        self.assertEqual(self.s.call('profiles')[0][-1],'1')

    def test_role_identity_survives_rename_and_quiet_uses_same_portrait(self):
        p = self.p
        base = p.quiet.portrait.pic.toImage()
        key = self.another()
        p.roles.save_memory('',dict(text='雨滴记忆'))
        p.save_prefs(name='雨天')
        p.refresh()
        p.mode.setCurrentIndex(chat.QUIET)
        self.assertNotEqual(base,p.quiet.portrait.pic.toImage())
        self.assertEqual(p.quiet.mini_portrait.pic.toImage(),p.quiet.portrait.pic.toImage())
        p.switch_role(PREFS_KEY)
        self.assertEqual(p.quiet.portrait.pic.toImage(),base)
        self.assertNotIn('雨滴记忆',str(p.roles.memories()))
        p.switch_role(key)
        self.assertEqual(p.prefs['name'],'雨天')
        self.assertIn('雨滴记忆',str(p.roles.memories()))

    def test_stale_turn_cannot_be_resent_under_other_role(self):
        p = self.p
        original = p.turns[0]
        self.another()
        with patch.object(chat.Sheet,'exec_',side_effect=AssertionError),self.assertRaises(ValueError):
            p.send(replace=original,retry_mode=chat.CHAT)

    def test_memory_grant_does_not_include_third_role(self):
        p = self.p
        a = self.another()
        b = p.roles.create('小满','喜欢猫')
        p.switch_role(PREFS_KEY)
        p.roles.share(self.key,[a])
        p.switch_role(b)
        self.assertFalse(p.roles.memories())
        p.switch_role(a)
        p.save_prefs(enabled=False)
        exchange(p,'之前的事','好',False)
        self.assertNotIn('旧记忆',str(self.s.request))


if __name__=='__main__':
    unittest.main(verbosity=2)
