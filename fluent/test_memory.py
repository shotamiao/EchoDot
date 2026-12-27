"""Memory search, privacy, retention and provenance. No live model or user vault."""
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from PyQt5.QtCore import QTimer
from PyQt5.QtWidgets import QApplication,QWidget
from PyQt5.QtTest import QTest
import chat
from core import uid
from test_chat import Fixture,exchange


class MemoryTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.qt = QApplication.instance() or QApplication(['memory','-platform','offscreen'])
        cls.s = Fixture(True,lambda *_:0)
        cls.s.stream = '0'

    @classmethod
    def tearDownClass(cls):
        cls.s.lib.endEcho()

    def setUp(self):
        for g,_,_ in self.s.vault('history'):
            self.s.call('vaultDrop',g)
        for bucket in ('prefs','memory'):
            for _,key,_ in self.s.vault(bucket):
                self.s.call('vaultDrop',bucket,key)
        self.owner = QWidget()
        self.owner.resize(960,740)
        self.owner.core = self.s
        self.p = chat.Chat(self.owner)
        self.p.refresh()
        self.addCleanup(self.cleanup_page)
        self.assertTrue(hasattr(self.p,'book'),'还没有记忆中心')
        self.book = self.p.book
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.path = Path(folder.name)/'记忆.json'

    def cleanup_page(self):
        self.p.deleteLater()
        self.owner.deleteLater()
        QTest.qWait(15)

    def add(self,text,**fields):
        key = uid()
        self.s.save('memory',key,dict(dict(text=text,at=chat.now()),**fields))
        return key

    def remember(self):
        exchange(self.p,'喜欢红茶','记得了',False)
        with patch.object(chat.Sheet,'exec_',lambda d:int(d.validate())):
            self.book.edit(turn=self.p.turns[-1])
        return self.s.vault('memory')[0][1]

    def test_search_across_pages_and_pin(self):
        key = self.add('Café 晨光',category='生活背景',topic='拿铁')
        for i in range(23):
            self.add('其他'+str(i))
        self.assertEqual([k for k,_ in self.book.search('CAFÉ 拿铁')],[key])
        self.assertFalse(self.book.search('晨光',category='偏好'))
        self.book.pin(key)
        self.assertEqual(self.book.search()[0][0],key)
        self.assertEqual(len(self.book.search(scope='已固定')),1)
        self.book.pin(key)
        self.assertFalse(self.book.search(scope='已固定'))

    def test_retention_does_not_delete_or_bypass_topic(self):
        day = 86400000
        now = chat.now()
        key = self.add('旧偏好',at=now-92*day,topic='红茶')
        self.add('旧琐事',at=now-40*day)
        self.add('老记录',at=now-36*day,topic='红茶')
        self.assertFalse(self.book.recommend('你好'))
        self.assertEqual(len(self.book.recommend('红茶')),1)
        self.assertEqual(len(self.book.search()),3)
        self.book.pin(key)
        self.assertFalse(self.book.recommend('你好'))
        self.assertEqual(self.book.recommend('红茶')[0][0],key)
        self.book.pin(key)
        self.assertEqual(len(self.book.recommend('红茶')),1)
        self.book.renew(key)
        self.assertEqual(len(self.book.recommend('红茶')),2)

    def test_trace_original_and_use_reason(self):
        key = self.remember()
        group = self.p.group
        self.p.open('')
        exchange(self.p,'喝点什么','红茶',False)
        answer = self.p.turns[0]
        self.assertEqual(answer['memory_refs'][0]['key'],key)
        self.assertIn('通用',self.book.explain(answer)[0])
        self.assertNotIn('红茶',str(answer['memory_refs']))
        self.assertNotIn('memory_refs',str(self.s.request))
        hit = self.book.source(key)
        self.assertEqual(hit.group,group)
        self.p.open(hit.group,hit=hit)
        self.assertEqual(self.p.target.text(),'喜欢红茶')

    def test_correction_preserves_source_but_invalidates_summary_and_sharing(self):
        key = self.remember()
        other = self.p.roles.create('晚晴','')
        self.p.roles.share(key,[other])
        self.book.pin(key)
        self.p.set_summary(self.p.turns[0]['id'],'旧摘要红茶')
        original = self.p.roles.owned_memory(key)
        def edit(d):
            d.findChild(chat.f.PlainTextEdit).setPlainText('喜欢花茶')
            return int(d.validate())
        with patch.object(chat.Sheet,'exec_',edit):
            self.book.edit(key)
        updated = self.p.roles.owned_memory(key)
        self.assertEqual(updated['at'],original['at'])
        self.assertEqual(updated['origin'],original['origin'])
        self.assertTrue(updated['pinned'])
        self.assertFalse(updated['readers'])
        self.assertFalse(self.book.search('红茶'))
        self.assertEqual(self.p.turns[0]['summary_override'],'')
        exchange(self.p,'继续','好',False)
        self.assertNotIn('红茶',str(self.s.request))
        self.assertIn('花茶',str(self.s.request))
        self.p.switch_role(other)
        self.assertFalse(self.book.search())

    def test_forget_and_cancel(self):
        key = self.remember()
        exchange(self.p,'你好','还喜欢红茶吗',False)
        reply = self.p.turns[-1]
        with patch.object(chat.Sheet,'exec_',return_value=0):
            self.book.forget(key)
        self.assertEqual(len(self.book.search()),1)
        with patch.object(chat.Sheet,'exec_',return_value=1):
            self.book.forget(key)
        self.assertFalse(self.s.vault('memory'))
        self.assertNotIn('红茶',str(self.book.explain(reply)))
        self.assertEqual(self.p.turns[0]['text'],'喜欢红茶')
        exchange(self.p,'继续','好',False)
        self.assertNotIn('红茶',str(self.s.request))

    def test_shared_source_cannot_be_opened_or_modified(self):
        key = self.remember()
        other = self.p.roles.create('阿离','')
        self.p.roles.share(key,[other])
        self.p.switch_role(other)
        self.assertEqual(len(self.book.search(scope='收到的共享')),1)
        for action in (self.book.pin,self.book.edit,self.book.source,self.book.renew,self.book.forget):
            with self.assertRaises(ValueError):
                action(key)
        self.p.open('',True)
        with self.assertRaises(ValueError):
            self.p.memory_center()

    def test_forget_rollback(self):
        key = self.remember()
        original = self.s.call
        def fail(op,*a,**kw):
            if op=='vaultDrop':
                raise ValueError('模拟存储失败')
            return original(op,*a,**kw)
        with patch.object(self.s,'call',side_effect=fail),patch.object(chat.Sheet,'exec_',return_value=1):
            with self.assertRaises(ValueError):
                self.book.forget(key)
        self.assertEqual(len(self.book.search()),1)
        self.assertNotIn('summary_override',self.s.vault(self.p.group)[0][2])
        self.assertEqual(self.p.prefs['epoch'],'')

    def test_delete_single_turn_or_keep_the_memory(self):
        key = self.remember()
        def keep(d):
            marks = d.findChildren(chat.f.CheckBox)
            self.assertEqual(len(marks),1)
            self.assertFalse(marks[0].isChecked())
            return 1
        with patch.object(chat.Sheet,'exec_',keep):
            self.p.delete_turn(self.p.turns[0])
        self.assertFalse(self.p.turns)
        self.assertIsNone(self.book.source(key))
        self.assertEqual(self.book.search()[0][0],key)

    def test_delete_history_with_selected_memories(self):
        key = self.remember()
        exchange(self.p,'喜欢紫色','好',False)
        with patch.object(chat.Sheet,'exec_',lambda d:int(d.validate())):
            self.book.edit(turn=self.p.turns[-1])
        group = self.p.group
        def choose(d):
            marks = d.findChildren(chat.f.CheckBox)
            self.assertEqual(len(marks),2)
            next(w for w in marks if w.objectName()=='forget_'+key).click()
            return 1
        self.p.input.setPlainText('随会话一起丢弃')
        d = chat.History(self.p)
        self.assertTrue(self.p.roles.draft(group))
        with patch.object(chat.Sheet,'exec_',choose):
            d.remove(group)
        d.timer.stop()
        d.deleteLater()
        self.assertFalse(self.s.vault(group))
        self.assertFalse(self.p.roles.draft(group) or self.p.input.toPlainText())
        self.assertNotIn('随会话一起丢弃',str(self.s.vault('prefs')))
        self.assertEqual([m['text'] for _,m in self.book.search()],['喜欢紫色'])

    def test_reset_all_filters_and_page(self):
        self.add('咖啡',category='偏好',pinned=True)
        self.add('散步')
        d = chat.MemoryCenter(self.p)
        d.scope.setCurrentIndex(1)
        d.category.setCurrentIndex(1)
        d.query.setText('散步')
        self.assertFalse(d.filtered())
        d.reset_filters()
        self.assertEqual(len(d.filtered()),2)
        self.assertEqual(d.offset,0)
        self.assertFalse(d.debounce.isActive())
        d.deleteLater()

    def test_window_and_jump(self):
        key = self.remember()
        for i in range(8):
            self.add('其他'+str(i))
        self.owner.show()
        self.p.input.setPlainText('草稿')
        failures = []
        def inspect():
            d = self.owner.findChild(chat.MemoryCenter)
            try:
                self.assertTrue(d.forward.isEnabled())
                d.forward.click()
                self.assertTrue(d.back.isEnabled())
                d.query.setText('红茶')
                QTest.qWait(180)
                self.assertFalse(d.forward.isEnabled())
                self.assertEqual(d.offset,0)
                d.locate(key)
            except Exception as exc:
                failures.append(exc)
                d.reject()
        QTimer.singleShot(270,inspect)
        self.p.memory_center()
        if failures:
            raise failures[0]
        self.assertEqual(self.p.target.text(),'喜欢红茶')
        self.assertEqual(self.p.input.toPlainText(),'草稿')

    def test_source_edited_is_not_presented_as_original(self):
        key = self.remember()
        self.s.response = '知道了'
        with patch.object(chat.Sheet,'exec_',return_value=1):
            self.p.retry(self.p.turns[0],'换个话题')
        QTest.qWait(90)
        self.assertIsNone(self.book.source(key))

    def test_pin_from_editor_keeps_existing_grant_and_context(self):
        key = self.remember()
        other = self.p.roles.create('小雪','')
        self.p.roles.share(key,[other])
        epoch = self.p.prefs['epoch']
        def pin(d):
            d.findChild(chat.f.CheckBox).click()
            return int(d.validate())
        with patch.object(chat.Sheet,'exec_',pin):
            self.book.edit(key)
        item = self.p.roles.owned_memory(key)
        self.assertTrue(item['pinned'])
        self.assertEqual(item['readers'],[other])
        self.assertEqual(self.p.prefs['epoch'],epoch)
        self.assertNotIn('summary_override',self.p.turns[0])

    def test_forget_with_turn_rolls_back_both_or_removes_both(self):
        key = self.remember()
        t = self.p.turns[0]
        def select(d):
            d.findChild(chat.f.CheckBox).click()
            return 1
        with patch.object(chat.Sheet,'exec_',select):
            with patch.object(self.s,'chat_change',side_effect=ValueError('写入失败')):
                with self.assertRaises(ValueError):
                    self.p.delete_turn(t)
            self.assertEqual(self.p.roles.owned_memory(key)['text'],'喜欢红茶')
            self.assertEqual(len(self.s.vault(self.p.group)),1)
            self.p.delete_turn(t)
        self.assertFalse(self.p.turns or self.book.search() or self.s.vault(self.p.group))

    def test_shared_search_does_not_publish_private_keywords(self):
        key = self.add('想看星空',topic='私人暗号')
        other = self.p.roles.create('星河','')
        self.p.roles.share(key,[other])
        self.p.switch_role(other)
        self.assertFalse(self.book.search('私人暗号'))
        self.assertEqual(len(self.book.search('星空')),1)

    def test_explicit_renewal_and_shared_permission_still_require_confirmation(self):
        key = self.add('不自动发送',pinned=True,topic='晴天')
        other = self.p.roles.create('小雨','')
        self.p.roles.share(key,[other])
        self.p.switch_role(other)
        self.assertFalse(self.book.recommend('阴天'))
        self.assertEqual(len(self.book.recommend('晴天')),1)
        exchange(self.p,'晴天','好',False)
        self.assertNotIn('不自动发送',str(self.s.request))
        self.assertNotIn('memory_refs',self.p.turns[0])


    def test_center_exports_all_filtered_pages_but_never_received_shares(self):
        other = self.p.roles.create('晚晴','')
        self.add('保密',role_id=other,readers=[self.p.roles.current])
        self.add('筛选外')
        for i in range(8):
            self.add(f'茶 {i}')
        self.add('茶 9',role_id=other,readers=[self.p.roles.current])
        center = chat.MemoryCenter(self.p)
        center.query.setText('茶')
        self.assertTrue(hasattr(center,'transfer'),'缺少记忆中心导出入口')
        from chat_memory_io import Review
        def select(d):
            self.assertEqual(len(d.batch.rows),8)
            d.batch.rows[0].action = '跳过'
            return int(d.validate())
        with patch.object(Review,'exec_',select),patch('chat_memory_io.QFileDialog.getSaveFileName',return_value=(str(self.path),'JSON')):
            center.transfer('export')
        records = json.loads(self.path.read_text('utf8'))['items']
        self.assertEqual(len(records),7)
        self.assertTrue(all(r['text'].startswith('茶 ') and r['text']!='茶 9' for r in records))

    def test_export_round_trip_drops_origin_grants_and_local_ids(self):
        key = self.remember()
        other = self.p.roles.create('晚晴','')
        self.p.roles.share(key,[other])
        self.book.pin(key)
        self.book.batch('export').save(self.path)
        data = json.loads(self.path.read_text('utf8'))
        self.assertEqual(set(data),{'format','version','items'})
        self.assertEqual(set(data['items'][0]),{'text','category','topic','pinned','at'})
        self.p.switch_role(other)
        batch = self.book.batch('import',self.path)
        self.assertEqual(batch.rows[0].kind,'新增')
        self.assertEqual(len(self.s.vault('memory')),1)
        batch.apply()
        [(new,m)] = [(k,m) for _,k,m in self.s.vault('memory') if k!=key]
        self.assertNotEqual(new,key)
        self.assertEqual(m['role_id'],other)
        self.assertTrue(m['pinned'])
        self.assertFalse(m['readers'])
        self.assertNotIn('origin',m)
        self.assertEqual(m['source'],'文件导入')
        self.assertEqual(self.book.batch('import',self.path).rows[0].kind,'重复')

    def plan(self,*items):
        data = dict(format='EchoDot.memory',version=1,items=list(items))
        self.path.write_text(json.dumps(data),'utf8')
        return self.book.batch('import',self.path)

    def test_duplicates_topics_and_negation_require_review(self):
        self.add('喜欢 Coffee。')
        self.add('早上跑步',topic='健身')
        batch = self.plan(dict(text=' 喜欢　ＣＯＦＦＥＥ '),dict(text='不喜欢 Coffee'),
                          dict(text='晚上散步',topic='健身'),dict(text='习惯早睡'),dict(text='习惯早睡！'))
        self.assertEqual([r.kind for r in batch.rows],['重复','疑似冲突','疑似冲突','新增','重复'])
        self.assertEqual([r.action for r in batch.rows],['跳过','跳过','跳过','新增','跳过'])
        batch.apply()
        self.assertEqual(len(self.book.search()),3)
        self.assertTrue(self.book.search('习惯早睡'))

    def test_same_content_with_different_settings_is_conflict(self):
        self.add('住在上海',pinned=True)
        batch = self.plan(dict(text='住在上海'),dict(text='住在成都'))
        self.assertEqual([r.kind for r in batch.rows],['疑似冲突','疑似冲突'])
        batch.rows[1].action = '两条都留'
        batch.apply()
        self.assertEqual(len(self.book.search()),2)
        self.assertEqual(len(self.book.search(scope='已固定')),1)

    def test_replace_revokes_readers_and_excludes_source(self):
        key = self.remember()
        other = self.p.roles.create('晚晴','')
        self.p.roles.share(key,[other])
        self.p.set_summary(self.p.turns[0]['id'],'喜欢红茶')
        batch = self.plan(dict(text='不喜欢红茶',category='偏好',pinned=True))
        batch.rows[0].action = '用导入替换'
        batch.apply()
        m = self.p.roles.owned_memory(key)
        self.assertEqual(m['text'],'不喜欢红茶')
        self.assertFalse(m['readers'])
        self.assertTrue(m['pinned'])
        self.assertEqual(self.p.turns[0]['summary_override'],'')
        self.assertTrue(self.p.prefs['epoch'])

    def test_merge_keeps_local_metadata_and_uses_only_reviewed_text(self):
        key = self.add('喝红茶',category='偏好',topic='茶',pinned=True)
        batch = self.plan(dict(text='少喝红茶',topic='茶'))
        row = batch.rows[0]
        row.action = '合并'
        with self.assertRaises(ValueError):
            batch.apply()
        row.merged = '早上偶尔喝红茶'
        batch.apply()
        m = self.p.roles.owned_memory(key)
        self.assertEqual((m['text'],m['category'],m['topic'],m['pinned']),('早上偶尔喝红茶','偏好','茶',True))

    def test_local_scan_limited_to_own_selection_and_removes_only_confirmed_copy(self):
        keys = [self.add('我养了一只猫。'),self.add('我养了一只猫'),self.add('我养了一只猫！')]
        batch = self.book.batch('scan',keys[:2])
        self.assertEqual(len(batch.rows),1)
        row = batch.rows[0]
        self.assertEqual((row.kind,row.action),('重复','跳过'))
        row.action = '移除本条'
        batch.apply()
        self.assertEqual({k for k,_ in self.book.search()},set(keys)-{row.key})

    def test_destructive_actions_cannot_overwrite_same_target_twice(self):
        self.add('早上喝茶',topic='早餐')
        batch = self.plan(dict(text='早上喝粥',topic='早餐'),dict(text='只喝牛奶',topic='早餐'))
        for r in batch.rows:
            r.action = '用导入替换'
        with self.assertRaises(ValueError):
            batch.apply()
        self.assertEqual(self.book.search()[0][1]['text'],'早上喝茶')

    def test_recheck_before_save_or_apply(self):
        key = self.add('喝茶')
        batch = self.plan(dict(text='不喝茶'))
        export = self.book.batch('export')
        self.book.pin(key)
        with self.assertRaises(ValueError):
            export.save(self.path)
        with self.assertRaises(ValueError):
            batch.apply()
        batch = self.plan(dict(text='杭州'))
        self.p.switch_role(self.p.roles.create('晚晴',''))
        with self.assertRaises(ValueError):
            batch.apply()
        self.p.open('',True)
        for mode in ('scan','import','export'):
            with self.assertRaises(ValueError):
                self.book.batch(mode)

    def test_bad_file_or_forged_authority_cannot_write(self):
        for item in [dict(text='x',role_id='outside'),dict(text='x',readers=['a']),dict(text='x',origin={}),
                     dict(text=' '),dict(text='x'*601),dict(text='x',at=True),dict(text='x',pinned='false'),
                     dict(text='x',topic='x'*101),dict(text='x',category='未知'),dict(text='\ud800')]:
            with self.assertRaises(ValueError):
                self.plan(dict(text='有效'),item)
        for content in [b'{',b'\xff',b'[]',b'{"version":2,"format":"EchoDot.memory","items":[{"text":"x"}]}',
                        b'{"version":1,"format":"EchoDot.memory","items":[{"text":"a","text":"b"}]}']:
            self.path.write_bytes(content)
            with self.assertRaises(ValueError):
                self.book.batch('import',self.path)
        self.assertFalse(self.book.search())

    def test_review_choices_survive_paging_and_cancel(self):
        from chat_memory_io import Review
        self.add('今晚喝茶',topic='饮品')
        batch = self.plan(dict(text='今晚喝水',topic='饮品'),*[dict(text=chr(0x5000+i)) for i in range(7)])
        d = Review(batch)
        d.findChild(chat.f.ComboBox,'choice_1').setCurrentIndex(3)
        d.findChild(chat.f.PlainTextEdit,'merge_1').setPlainText('今晚只喝水')
        d.forward.click()
        self.assertTrue(d.back.isEnabled())
        d.back.click()
        self.assertEqual(batch.rows[0].merged,'今晚只喝水')
        self.assertEqual(batch.rows[0].action,'合并')
        with patch('chat_memory_io.confirm',return_value=False):
            self.assertFalse(d.validate())
        self.assertEqual(len(self.book.search()),1)
        d.reject()

    def test_local_merge_removes_only_one_copy_and_rechecks_grants(self):
        other = self.p.roles.create('晚晴','')
        keys = [self.add('我爱喝可可',topic='可可'),self.add('不喝可可',topic='可可')]
        for key in keys:
            self.p.roles.share(key,[other])
        batch = self.book.batch('scan',keys)
        batch.rows[0].action = '合并'
        batch.rows[0].merged = '下午可以喝可可'
        batch.apply()
        self.assertEqual(len(self.book.search()),1)
        self.assertEqual(self.p.roles.owned_memory(keys[0])['text'],'下午可以喝可可')
        self.p.switch_role(other)
        self.assertFalse(self.book.search())

    def test_manual_duplicate_cancel_keeps_editor_and_does_not_write(self):
        self.add('喜欢红茶。',category='偏好')
        exchange(self.p,'喜欢红茶','好的',False)
        with patch.object(chat.Sheet,'exec_',lambda d:int(d.validate())),patch('chat_memory.confirm',return_value=False):
            self.assertFalse(self.book.edit(turn=self.p.turns[-1]))
        self.assertEqual(len(self.book.search()),1)

    def test_reimport_keeps_dormant_and_private_items_out_of_recommendations(self):
        self.add('早年的爱好',at=chat.now()-100*86400000)
        self.book.batch('export').save(self.path)
        other = self.p.roles.create('晚晴','')
        self.p.switch_role(other)
        self.book.batch('import',self.path).apply()
        self.assertFalse(self.book.recommend('早年'))
        self.assertEqual(len(self.book.search(scope='已淡出')),1)

    def test_file_size_and_record_limits(self):
        self.path.write_bytes(b' '*(4*1024*1024+1))
        with self.assertRaisesRegex(ValueError,'4 MiB'):
            self.book.batch('import',self.path)
        with self.assertRaisesRegex(ValueError,'1000'):
            self.plan(*[dict(text='x') for _ in range(1001)])

    def test_same_file_conflict_has_no_local_target(self):
        batch = self.plan(dict(text='我喜欢蓝色'),dict(text='我不喜欢蓝色'))
        self.assertEqual(batch.rows[1].kind,'疑似冲突')
        self.assertNotIn('用导入替换',batch.rows[1].options())
        batch.rows[0].action = '跳过'
        batch.rows[1].action = '两条都留'
        batch.apply()
        self.assertEqual([m['text'] for _,m in self.book.search()],['我不喜欢蓝色'])

    def test_failure_after_replace_rolls_back_context_and_memory(self):
        key = self.remember()
        batch = self.plan(dict(text='不喜欢红茶'),dict(text='住在青岛'))
        batch.rows[0].action = '用导入替换'
        original = self.s.save
        def fail(bucket,k,value):
            if bucket=='memory' and value['text']=='住在青岛':
                raise ValueError('模拟存储失败')
            original(bucket,k,value)
        with patch.object(self.s,'save',side_effect=fail),self.assertRaisesRegex(ValueError,'模拟存储失败'):
            batch.apply()
        self.assertEqual(self.p.roles.owned_memory(key)['text'],'喜欢红茶')
        self.assertNotIn('summary_override',self.p.turns[0])
        self.assertNotIn('summary_override',self.s.vault(self.p.group)[0][2])
        self.assertEqual(self.p.prefs['epoch'],'')


if __name__=='__main__':
    unittest.main(verbosity=2)
