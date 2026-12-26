"""No personal files, network requests, registry writes or live model keys."""
import tempfile
import unittest
from core import Core, uid, today, parse_plan, encode
from chat import Stream, answer, payload
from settings import models


class HistoryTests(unittest.TestCase):
    def test_search_all_pages(self):
        from chat_history import search_pages
        group = uid()
        turns = [dict(id=uid(),title='读书计划',text=f'散步{i}',reply='天气不错') for i in range(35)]
        turns[2].update(text='藏在开头的 Café',reply='推荐读小王子',starred=True)
        class Store:
            def vault_pages(self, bucket):
                rows = [(group,t['id'],t) for t in reversed(turns)]
                if bucket == 'history':
                    rows = rows[:1]
                for i in range(0,len(rows),8):
                    yield rows[i:i+8]
        def hits(q,stars=False):
            return [r for page in search_pages(Store(),q,stars) for r in page]
        self.assertEqual(len(hits('')),1)
        self.assertEqual(len(hits('读书计划')),1)
        self.assertEqual(hits('  CAFÉ ')[0].rank,32)
        self.assertEqual(hits('小王子')[0].key,turns[2]['id'])
        self.assertEqual(len(hits('天气不错')),34)
        self.assertEqual(hits('不会命中'),[])
        self.assertEqual(len(hits('',True)),1)
        self.assertEqual(hits('天气',True),[])

    def test_message_text(self):
        from chat_history import transcript, quoted
        turn = dict(text='我的问题',reply='第一行\n第二行',epoch='secret',plan={'rows':['隐私']})
        self.assertEqual(quoted(turn['reply']),'> 第一行\n> 第二行\n\n')
        result = transcript([turn],'小铃')
        for s in ['我的问题','第一行\n第二行','小铃']:
            self.assertIn(s,result)
        for s in ['secret','隐私']:
            self.assertNotIn(s,result)


class ChatModeTests(unittest.TestCase):
    def test_one_turn_advice(self):
        from chat import message_mode
        for selected in (0, 2):
            for text in ['现在帮我想想办法', '小铃，能给我点建议吗？', '我该怎么办？']:
                with self.subTest(selected=selected, text=text):
                    self.assertEqual(message_mode(selected,text),3)
        self.assertEqual(message_mode(2, '他说要帮我想想办法'),2)
        self.assertEqual(message_mode(2, '现在不用帮我想想办法'),2)
        self.assertEqual(message_mode(3, '只想吐槽，别给建议'),2)
        self.assertEqual(message_mode(3, '明天提醒我开会'),3)
        self.assertEqual(message_mode(1, '给我点建议'),1)

    def test_context_after_interruption(self):
        from chat import recent_messages
        good = dict(epoch='current',text='今天面试',reply='感觉怎么样？')
        failed = dict(good,status='已停止',reply='中断的部分')
        previous = recent_messages([good,failed], 'current')
        self.assertEqual([m['content'] for m in previous], ['今天面试','感觉怎么样？'])
        for barrier in [dict(used=1),dict(epoch='old'),dict(assistant=True)]:
            self.assertEqual(recent_messages([good,dict(failed,**barrier)],'current'),[])
        self.assertEqual(len(recent_messages([good]*6,'current')),8)

    def test_listen_before_task_keywords(self):
        from chat import message_mode
        for text in ['我只想吐槽，老板又让我新建表格。','今天听我说就好了，别提醒我开会',
                     '别给建议，只想倾诉。', '只听我说，明天要记一下。']:
            with self.subTest(text=text):
                self.assertEqual(message_mode(0,text),2)

    def test_mentions_are_not_requests(self):
        from chat import message_mode
        for text in ['老板让我新建表格','他提醒我开会','不要帮我记下这些','我自己记一下',
                     '别提醒我了','今天好烦啊','他说要帮我想想办法','记录片真好看',
                     '新建的表格又丢了','安排得太满了','明天提醒我这件事的是同事']:
            with self.subTest(text=text):
                self.assertEqual(message_mode(0,text),0)
        self.assertEqual(message_mode(0,'> 帮我记下打球\n\n上次说的是这件事'),0)

    def test_planning_and_explicit_modes(self):
        from chat import message_mode
        for text in ['明天早上提醒我喝水','帮我记下晚餐','请帮我安排一下明天的会议',
                     '新建一个待办：洗衣服','记一下今天的灵感','提醒我明天交报告',
                     '小铃帮我记一下今天散步了','麻烦帮我记一条日记','明天八点半提醒我去学校']:
            with self.subTest(text=text):
                self.assertEqual(message_mode(0,text),1)
        self.assertEqual(message_mode(1,'明天下午开会'),1)
        self.assertEqual(message_mode(2,'帮我记下这件事'),2)


class CoreTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.c = Core(True,lambda *_:0)

    @classmethod
    def tearDownClass(cls):
        cls.c.lib.endEcho()

    def test_life(self):
        r = [uid(),'3','买菜','测试',today(),'','','','0','']
        self.c.call('newItem',*r)
        self.assertEqual(self.c.cards('3',today(),'买菜','0')[0][0],r[0])
        done = r.copy()
        done[8] = '1'
        self.c.call('editItem',*r,*done)
        with self.assertRaises(ValueError):
            self.c.call('removeItem',*r)
        self.c.call('removeItem',*done)
        ticket = self.c.call('bin')[0][0]
        self.c.call('recover',ticket)
        self.assertTrue(self.c.cards('3',today(),'买菜','1'))

    def test_habits(self):
        key = uid()
        self.c.call('habit',key,'散步')
        self.c.call('check',uid(),key,today())
        self.assertIn([key,today()],self.c.call('ticks',today(),today()))
        self.c.call('uncheck',key,today())
        self.c.call('archive',key)
        self.assertEqual(self.c.call('habits')[0][3],'1')
        self.c.call('restore',key)
        self.assertEqual(self.c.call('habits')[0][3],'0')
        self.assertFalse(self.c.cards('012','*','散步'))

    def test_review(self):
        group = uid()
        raw = encode(dict(items=[
            dict(kind='note',title='散步半小时'),
            dict(kind='event',title='散步',day=today(),start='09:00',end='10:00'),
            dict(kind='task',title='浇花',day=today())]))
        reply,plan = parse_plan(raw)
        turn = dict(id=uid(),reply=reply,plan=plan,text='测试')
        self.c.save(group,turn['id'],turn)
        rows = plan['rows']
        self.assertFalse(self.c.call('record',rows[0][0]))
        self.c.commit(group,turn,rows)
        self.assertEqual(self.c.vault(group)[0][2]['plan']['state'],'saved')
        for row in rows:
            self.assertEqual(self.c.call('record',row[0])[0],row)
        with self.assertRaises(ValueError):
            self.c.commit(group,turn,rows)
        self.c.commit(group,turn,rows,True)
        self.assertFalse(self.c.call('record',rows[0][0]))
        self.assertEqual(self.c.vault(group)[0][2]['plan']['state'],'undone')
        with self.assertRaises(ValueError):
            self.c.commit(group,turn,rows,True)

    def test_atomic(self):
        rows = [[uid(),'3',title,'',today(),'','','','0',''] for title in ['甲','乙']]
        t = {'id':uid()}
        self.c.commit('',t,rows)
        changed = rows[1].copy()
        changed[2] = '丙'
        self.c.call('editItem',*rows[1],*changed)
        with self.assertRaises(ValueError):
            self.c.commit('',t,rows,True)
        self.assertEqual(self.c.call('record',rows[0][0])[0],rows[0])
        with self.assertRaises(ValueError):
            parse_plan('{"items":[{"kind":"task","id":"abc","title":"test"}]}')

    def test_profiles(self):
        for i in range(2):
            self.c.call('profileSave','',f'配置{i}','chat','https://example.invalid/v1/chat/completions','test','fixture-only','0')
        a,b = self.c.call('profiles')
        self.assertEqual(b[6],'1')
        self.c.call('profileUse',a[0])
        self.assertEqual(self.c.call('profiles')[0][6],'1')
        with self.assertRaises(ValueError):
            self.c.call('profileSave',a[0],a[1],'chat','https://another.invalid/v1/chat/completions','test','','0')
        self.c.call('profileDelete',b[0])
        self.assertEqual(len(self.c.call('profiles')),1)

    def test_vault(self):
        for i in range(10):
            self.c.save('memory',uid(),dict(text=str(i)))
        items = self.c.vault('memory')
        self.assertEqual(len(items),10)
        self.assertEqual(items[0][2]['text'],'9')
        self.c.call('vaultDrop','memory',items[0][1])
        self.assertEqual(len(self.c.vault('memory')),9)

    def test_chat_changes(self):
        group = uid()
        a,b = [dict(id=uid(),title='旧开头',text=text,reply='好') for text in ['旧开头','第二轮']]
        for t in (a,b):
            self.c.save(group,t['id'],t)
        self.c.chat_change(group,a,dict(a,starred=True))
        self.assertEqual([k for _,k,_ in self.c.vault(group)],[b['id'],a['id']])
        self.assertTrue(self.c.vault(group)[1][2]['starred'])
        self.c.chat_change(group,a,dict(a,text='新开头'))
        self.assertEqual(self.c.vault(group)[0][2]['title'],'新开头')
        from unittest.mock import patch
        original = self.c.call
        def fail(op,*args):
            if op=='chatUpdate' and args[1]==b['id']:
                raise ValueError('模拟同步标题失败')
            return original(op,*args)
        with patch.object(self.c,'call',side_effect=fail),self.assertRaises(ValueError):
            self.c.chat_change(group,a,None)
        self.assertEqual(len(self.c.vault(group)),2)
        self.c.chat_change(group,a,None)
        self.assertEqual(self.c.vault(group)[0][2]['title'],'第二轮')
        with self.assertRaises(ValueError):
            self.c.chat_change(group,a,dict(a,starred=True))
        self.assertEqual(len(self.c.vault(group)),1)
        self.c.chat_change(group,b,None)
        self.assertFalse(self.c.vault(group))

    def test_backup(self):
        row = [uid(),'1','日记','正文',today(),'','','','0','']
        self.c.call('newItem',*row)
        with tempfile.TemporaryDirectory() as folder:
            path = folder+'/temp.edlife'
            self.assertEqual(self.c.lib.backup(path,0,''),1)
            self.c.call('removeItem',*row)
            self.assertEqual(self.c.lib.backup(path,1,''),1)
            self.assertEqual(self.c.call('record',row[0])[0],row)

    def test_replies(self):
        self.assertEqual(models('{"data":[{"id":"a"},{"id":"b"}]}'),['a','b'])
        profile = ['','','chat','','model','1','1']
        self.assertEqual(payload(profile,'s',[],'u',True)['messages'][-1]['content'],'u')
        self.assertEqual(answer('chat','{"choices":[{"message":{"content":"OK"}}]}'),'OK')
        stream = Stream()
        for b in 'data: {"choices":[{"delta":{"content":"中文"}}]}\r\n\ndata: [DONE]\n'.encode():
            stream.feed(bytes([b]))
        self.assertTrue(stream.complete)
        self.assertEqual(stream.text,'中文')


if __name__=='__main__':
    unittest.main(verbosity=2)
