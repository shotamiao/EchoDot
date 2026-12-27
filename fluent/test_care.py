"""Check local follow-ups with a controlled clock, fake model and encrypted fixtures."""
from datetime import datetime,timedelta
import unittest
from unittest.mock import patch
from PyQt5.QtWidgets import QApplication,QWidget
from PyQt5.QtTest import QTest
import chat
from core import uid,PREFS_KEY
from test_chat import Fixture,exchange


class CareTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.qt = QApplication.instance() or QApplication(['care','-platform','offscreen'])
        cls.store = Fixture(True,lambda *_:0)
        cls.store.stream = '0'

    @classmethod
    def tearDownClass(cls):
        cls.store.lib.endEcho()

    def setUp(self):
        self.store.clear_drafts()
        self.store.call('vaultDrop','prefs',PREFS_KEY)
        self.owner = QWidget()
        self.owner.resize(980,730)
        self.owner.core = self.store
        self.alerts = []
        self.owner.notify = lambda *args:self.alerts.append(args)
        self.p = chat.Chat(self.owner)
        self.p.refresh()
        self.p.open('')
        self.at = datetime(2032,12,30,16,5)

    def tearDown(self):
        self.p.deleteLater()
        self.owner.deleteLater()
        QTest.qWait(15)

    def setup_care(self,**options):
        self.assertTrue(hasattr(self.p,'care'),'缺少主动关心入口')
        c = self.p.care
        c.save(dict(dict(level=2,daily='16:05',tray=True,until='',seen='',last='',count=0),**options))
        c.checked = self.at-timedelta(seconds=22)
        return c

    def test_default_off_and_settings_cancel(self):
        self.assertTrue(hasattr(self.p,'care'))
        c = self.p.care
        c.tick(self.at)
        self.assertFalse(self.alerts or self.store.vault('prefs'))
        def cancel(d):
            pause = next(w for w in d.findChildren(chat.f.PushButton) if w.text()=='24 小时')
            self.assertFalse(pause.isEnabled())
            d.findChild(chat.f.ComboBox,'care_level').setCurrentIndex(2)
            self.assertTrue(pause.isEnabled())
            pause.click()
            self.assertTrue(d.findChild(chat.f.LineEdit,'care_until').text())
            return 0
        with patch.object(chat.Sheet,'exec_',cancel):
            c.settings()
        self.assertFalse(self.store.vault('prefs'))

    def test_settings_and_reopen(self):
        self.assertTrue(hasattr(self.p,'care'))
        self.p.save_prefs(me={'nickname':'小橙'})
        epoch = self.p.prefs['epoch']
        def edit(d):
            d.findChild(chat.f.ComboBox,'care_level').setCurrentIndex(2)
            start = d.findChild(chat.f.LineEdit,'care_start')
            start.setText('26:00')
            self.assertFalse(d.validate())
            start.setText('23:30')
            d.findChild(chat.f.ComboBox,'care_pace').setCurrentIndex(1)
            self.assertTrue(d.validate())
            return 1
        with patch.object(chat.Sheet,'exec_',edit):
            self.p.care.settings()
        p = chat.Chat(self.owner)
        p.refresh()
        self.assertEqual(p.prefs['care']['level'],2)
        self.assertEqual(p.prefs['care']['start'],'23:30')
        self.assertGreater(p.prefs['care']['pace'],0)
        self.assertEqual(p.prefs['epoch'],epoch)
        self.assertEqual(p.prefs['me'],{'nickname':'小橙'})
        p.deleteLater()

    def test_once_and_restart(self):
        c = self.setup_care()
        c.tick(self.at)
        c.tick(self.at+timedelta(seconds=25))
        self.assertEqual(len(self.alerts),1)
        self.assertFalse(c.bar.isHidden())
        self.assertFalse(self.p.turns)
        p = chat.Chat(self.owner)
        p.care.checked = self.at-timedelta(seconds=5)
        p.care.tick(self.at)
        self.assertEqual(len(self.alerts),1)
        p.deleteLater()

    def test_overnight_and_end_boundary(self):
        c = self.setup_care(start='22:00',end='08:00',daily='22:00')
        for i,(hour,minute) in enumerate([(22,0),(23,30),(0,30),(7,59),(8,0)]):
            at = self.at.replace(hour=hour,minute=minute)+timedelta(days=i)
            c.save({'daily':at.strftime('%H:%M')})
            c.checked = at-timedelta(seconds=10)
            c.tick(at)
            self.assertEqual(len(self.alerts),int(hour==8))

    def test_pause_blocked_and_old_are_not_replayed(self):
        for i in range(6):
            c = self.setup_care()
            if i==0:
                c.save({'until':'2032-12-31 11:00'})
            if i==1:
                self.p.mode.setCurrentIndex(chat.QUIET)
            if i==2:
                self.p.open('',True)
            if i==3:
                self.p.input.setPlainText('在写了')
            if i==4:
                self.p.job = {'id':'busy'}
            c.tick(self.at+timedelta(seconds=180 if i==5 else 0))
            self.p.job = None
            self.p.input.clear()
            self.p.open('')
            c.tick(self.at+timedelta(seconds=26))
            self.assertFalse(self.alerts)

    def event(self):
        row = [uid(),'6','私人面试','','2032-12-30','15:00','16:00','','0','2032-12-30 14:40']
        self.store.call('newItem',*row)
        return row

    def test_event_follows_new_end_and_never_changes_alarm(self):
        c = self.setup_care(level=1)
        row = self.event()
        with patch.object(chat.Sheet,'exec_',lambda d:int(d.validate())):
            c.event(row[0])
        moved = row.copy()
        moved[6] = '17:00'
        self.store.call('editItem',*row,*moved)
        c.checked = self.at-timedelta(seconds=10)
        c.tick(self.at)
        self.assertFalse(self.alerts)
        c.checked = self.at+timedelta(minutes=59,seconds=40)
        c.tick(self.at+timedelta(hours=1))
        self.assertEqual(len(self.alerts),1)
        self.assertNotIn('私人面试',str(self.alerts))
        self.assertIn('私人面试',c.message.text())
        self.assertEqual(self.store.call('record',row[0])[0],moved)

    def test_cancelled_event(self):
        c = self.setup_care(level=1)
        row = self.event()
        with patch.object(chat.Sheet,'exec_',lambda d:int(d.validate())):
            c.event(row[0])
        self.store.call('removeItem',*row)
        c.tick(self.at)
        self.assertFalse(c.config['items'] or self.alerts)

    def test_interval_and_daily_limit(self):
        for attrs in [dict(last='2032-12-30 15:35',gap=60),
                      dict(last='2032-12-30 08:00',quota=1,count=1)]:
            c = self.setup_care(**attrs)
            c.tick(self.at)
            self.assertFalse(self.alerts)

    def test_conversation_time_and_stop(self):
        c = self.setup_care(level=1)
        exchange(self.p,'明天下午三点到四点面试','祝你顺利。',False)
        t = self.p.turns[-1]
        t['at'] = int(datetime(2032,12,29,18).timestamp()*1000)
        with patch.object(chat.Sheet,'exec_',lambda d:int(d.validate())):
            c.follow(t)
        self.assertEqual(c.config['items'][t['id']]['due'],'2032-12-30 16:05')
        self.p.input.setPlainText('别再问了')
        self.p.send()
        self.assertEqual(len(self.p.turns),1)
        self.assertFalse(c.config['items'])
        self.assertFalse(self.p.input.toPlainText())

    def test_waiting_can_stop_before_network(self):
        c = self.setup_care(pace=8)
        exchange(self.p,'第一句','回应',False)
        self.p.input.setPlainText('第二句')
        with patch.object(chat.Sheet,'exec_',return_value=1):
            self.p.send()
        self.assertNotIn('第二句',str(self.store.request))
        self.p.send()
        self.assertIsNone(self.p.job)
        self.assertEqual(self.p.turns[-1]['status'],'已停止')

    def test_delayed_reply_dispatches_once(self):
        self.setup_care(pace=3)
        exchange(self.p,'第一条','先回复',False)
        self.p.last_reply -= 2.8
        self.store.response = '第二次回应'
        self.p.input.setPlainText('下一条')
        with patch.object(chat.Sheet,'exec_',return_value=1):
            self.p.send()
        self.assertNotIn('下一条',str(self.store.request))
        QTest.qWait(450)
        self.assertIsNone(self.p.job)
        self.assertEqual(self.p.turns[-1]['reply'],'第二次回应')
        self.assertEqual(len(self.p.turns),2)

    def test_follow_up_reply_returns_to_source(self):
        c = self.setup_care(level=1)
        exchange(self.p,'明天有面试','加油',False)
        t = self.p.turns[-1]
        source = self.p.group
        c.save(dict(items={t['id']:dict(group=source,topic='面试',due='2032-12-30 16:05')}))
        self.p.open('')
        c.tick(self.at)
        self.assertFalse(c.config['items'])
        c.answer()
        self.assertEqual(self.p.group,source)
        self.assertIn('面试',self.p.input.toPlainText())
        self.assertEqual(len(self.p.turns),1)
        self.assertTrue(c.bar.isHidden())

    def test_excluding_source_cancels_future_contact(self):
        c = self.setup_care(level=1)
        exchange(self.p,'事情','好',False)
        key = self.p.turns[-1]['id']
        c.save(dict(items={key:dict(group=self.p.group,topic='事情',due='2032-12-30 16:05')}))
        self.p.set_summary(key,'')
        self.assertFalse(c.config['items'])

    def test_event_opt_out_preserves_formal_alarm(self):
        c = self.setup_care(level=1)
        row = self.event()
        with patch.object(chat.Sheet,'exec_',lambda d:int(d.validate())):
            c.event(row[0])
        self.p.input.setPlainText('别再问了')
        with patch.object(chat.Sheet,'exec_',lambda d:int(d.validate())):
            self.p.send()
        self.assertFalse(c.config['items'])
        self.assertEqual(self.store.call('record',row[0])[0],row)

    def test_both_slots_blocked_once_then_next_day(self):
        c = self.setup_care()
        row = self.event()
        c.save(dict(items={row[0]:{'event':True}}))
        c.tick(self.at,blocked=True)
        self.assertFalse(c.config['items'] or self.alerts)
        c.tick(self.at+timedelta(seconds=10))
        self.assertFalse(self.alerts)
        c.checked = self.at+timedelta(days=1,seconds=-15)
        c.tick(self.at+timedelta(days=1))
        self.assertEqual(len(self.alerts),1)

    def test_stop_daily_after_acknowledgement(self):
        c = self.setup_care()
        c.tick(self.at)
        c.dismiss()
        self.p.input.setPlainText('别再问了')
        with patch.object(chat.Sheet,'exec_',lambda d:int(d.validate())):
            self.p.send()
        self.assertEqual(c.config['level'],1)
        self.assertFalse(self.p.turns)

    def test_revoke_one_then_disable_all(self):
        c = self.setup_care(level=1)
        a,b = self.event(),self.event()
        c.save(dict(items={a[0]:dict(event=True),b[0]:dict(event=True)}))
        def revoke(d):
            choices = [w for w in d.findChildren(chat.f.CheckBox) if '已聊过' in w.text()]
            choices[0].click()
            return int(d.validate())
        with patch.object(chat.Sheet,'exec_',revoke):
            c.settings()
        self.assertEqual(list(c.config['items']),[b[0]])
        def disable(d):
            d.findChild(chat.f.ComboBox,'care_level').setCurrentIndex(0)
            return int(d.validate())
        with patch.object(chat.Sheet,'exec_',disable):
            c.settings()
        self.assertFalse(c.config['items'])
        self.assertEqual(self.store.call('record',b[0])[0],b)

    def test_dismissed_event_does_not_replace_active_plan(self):
        c = self.setup_care()
        self.p.mode.setCurrentIndex(chat.ASSISTANT)
        c.tick(self.at)
        c.answer()
        self.assertEqual(self.p.mode.currentIndex(),chat.CHAT)
        self.assertFalse(self.p.turns)

    def test_clear_range_and_ambiguous_date(self):
        from chat_care import suggested_time
        start = int(datetime(2032,12,31,23).timestamp()*1000)
        self.assertEqual(suggested_time(dict(at=start,text='明天上午十点到十一点面试')),'2033-01-01 11:05')
        self.assertFalse(suggested_time(dict(at=start,text='明天面试，后天 12:00 到 13:00 吃饭')))


if __name__=='__main__':
    unittest.main(verbosity=2)
