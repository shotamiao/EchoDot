import json
from pathlib import Path
from PyQt5.QtTest import QTest
from core import today, uid, encode, parse_plan
from PyQt5.QtCore import Qt, QTimer
from widgets_echo import f


def verify(w):
    output = Path.cwd()/'qa-echo'
    output.mkdir(exist_ok=True)
    for k,title,start,end,done in [
        ('3','整理工作室的照片','','','0'),('3','取回干洗的外套','17:30','','0'),
        ('3','给阳台的薄荷浇水','','','1'),('6','项目讨论','10:00','11:00','0'),
        ('6','河边慢跑','18:30','19:10','0'),('1','冬日午后，阳光落在窗台上','','','0')]:
        w.core.call('newItem',uid(),k,title,'',today(),start,end,'',done,'')
    w.show()
    assert w.stackedWidget.currentWidget() is w.pages['today']
    assert list(w.pages)[:2]==['today','chat'], '今天、陪伴须为两个首要入口'
    from life import split_capture,next_event
    from unittest.mock import patch
    from widgets_echo import Sheet
    assert split_capture(' 牛奶\r\n 苹果 \r茶 ')==['牛奶','苹果','茶']
    assert split_capture('第一段\n\n第二段')==['第一段 第二段']
    cards=w.core.cards('6',today())
    assert next_event(cards,'10:15')[2]=='项目讨论'
    assert next_event(cards,'11:00')[2]=='河边慢跑'
    assert next_event(cards,'19:10') is None
    home,chat=w.pages['today'],w.pages['chat']
    home.capture.setPlainText('给兰花换盆\n周末看展')
    with patch.object(Sheet,'exec_',return_value=0):
        home.submit_capture()
    assert not w.core.cards('3',today(),'兰花') and home.capture.toPlainText()
    with patch.object(Sheet,'exec_',lambda d:int(d.validate())):
        home.submit_capture()
    assert len(w.core.cards('3',today(),'兰花'))==1 and not home.capture.toPlainText()
    home.undo_capture()
    assert not w.core.cards('3',today(),'兰花')
    home.capture.setPlainText('留在首页的草稿')
    home.resume_chat.click()
    QTest.qWait(350)
    assert w.stackedWidget.currentWidget() is chat and not chat.job
    chat.input.setPlainText('尚未发送')
    w.back()
    QTest.qWait(350)
    assert w.stackedWidget.currentWidget() is home and home.capture.toPlainText()=='留在首页的草稿'
    home.capture.clear()
    home.resume_chat.click()
    QTest.qWait(350)
    assert chat.input.toPlainText()=='尚未发送' and not chat.turns
    chat.input.clear()
    from chat import now
    sample_group=uid()
    for i,(text,reply) in enumerate([
        ('我种的薄荷今天终于冒出新叶子了！','等了这么久，终于有动静啦。最先冒出来的那片叶子有多大？'),
        ('还没指甲盖大，卷成了一个小筒。','小小的薄荷卷。等它舒展开了，你打算泡茶，还是先留着闻闻香味？')]):
        item=dict(id=uid(),title='窗台上的薄荷',at=now()-(2-i)*60000,text=text,reply=reply,epoch='')
        w.core.save(sample_group,item['id'],item)
    chat.open(sample_group)
    QTest.qWait(250)
    w.quick_capture()
    QTest.qWait(350)
    assert home.resume_chat.text()=='继续聊天'
    assert w.grab().scaledToWidth(1120,Qt.SmoothTransformation).save(str(output/'today-resume.png'))
    home.resume_chat.click()
    QTest.qWait(350)
    assert chat.group==sample_group and len(chat.turns)==2
    assert w.grab().scaledToWidth(1120,Qt.SmoothTransformation).save(str(output/'chat-resume.png'))
    with patch.object(f.RoundMenu,'exec',lambda menu,pos:menu.deleteLater()):
        chat.show_sessions()
        chat.options()
    chat.open('')
    w.core.call('vaultDrop',sample_group)
    for key in w.pages:
        w.go(key)
        w.refresh()
        QTest.qWait(350)
        assert w.grab().scaledToWidth(1120,Qt.SmoothTransformation).save(str(output/(key+'.png')))
    from PyQt5.QtWidgets import QLabel
    from settings import profile
    from life import editor
    def inspect(name, launch, accept=False, check=None):
        def close():
            dlg = next((d for d in w.findChildren(f.MessageBoxBase) if d.isVisible()),None)
            assert dlg and dlg.isVisible(), name
            if check:
                check(dlg)
            assert dlg.grab().scaledToWidth(1120,Qt.SmoothTransformation).save(str(output/(name+'.png')))
            if accept:
                dlg.yesButton.click()
            else:
                dlg.reject()
        QTimer.singleShot(340,close)
        launch()
    inspect('profile',lambda:profile(w))
    w.go('today')
    QTest.qWait(350)
    inspect('editor',lambda:editor(w,'6'))
    w.apply_theme(2)
    w.resize(754,610)
    w.refresh()
    QTest.qWait(480)
    assert w.grab().scaledToWidth(754,Qt.SmoothTransformation).save(str(output/'compact.png'))
    assert home.resume_chat.isVisibleTo(home) and home.resume_chat.mapTo(w,home.resume_chat.rect().center()).y()<w.height()
    w.go('chat')
    QTest.qWait(400)
    assert w.grab().scaledToWidth(754,Qt.SmoothTransformation).save(str(output/'chat-compact.png'))
    assert chat.send_btn.isVisible() and chat.input.isVisible()
    assert chat.send_btn.mapTo(w,chat.send_btn.rect().topRight()).x()<w.width()
    def fit(d):
        assert d.widget.width()<=w.width() and d.widget.height()<=w.height()
        assert d.scroller.horizontalScrollBar().maximum()==0
        assert d.scroller.geometry().bottom()<d.widget.height()
    inspect('memory',chat.preferences,check=fit)
    inspect('memory-center',chat.memory_center,check=fit)
    from chat_memory_io import Review
    book = w.pages['chat'].book
    sample = uid()
    w.core.save('memory',sample,dict(text='晚饭后喜欢喝红茶',category='偏好',topic='红茶',pinned=True,at=now(),source='手动添加'))
    demo = output/'sample-memory.json'
    demo.write_text(json.dumps(dict(format='EchoDot.memory',version=1,items=[
        dict(text='晚上不再喝红茶',category='偏好',topic='红茶'),
        dict(text='周六上午去花市',category='约定与未来事项'),
        dict(text='晚饭后喜欢喝红茶。',category='偏好',topic='红茶',pinned=True)
    ])),encoding='utf8')
    def check_preview(d):
        assert [r.kind for r in d.batch.rows]==['疑似冲突','新增','重复']
        assert d.yesButton.isVisible() and d.widget.height()<=w.height()
        assert d.scroller.geometry().bottom()<d.buttonGroup.geometry().top()
    inspect('memory-import',lambda:Review(book.batch('import',demo)).exec_(),check=check_preview)
    inspect('memory-export',lambda:Review(book.batch('export')).exec_())
    duplicate = uid()
    w.core.save('memory',duplicate,dict(text='晚上不再喝红茶',category='偏好',topic='红茶'))
    inspect('memory-scan',lambda:Review(book.batch('scan')).exec_())
    other = chat.roles.create('小雨','喜欢旅行。')
    inspect('roles',chat.manage_roles,check=fit)
    inspect('memory-list',chat.memory_center,check=fit)
    w.core.call('vaultDrop','memory',duplicate)
    w.core.call('vaultDrop','memory',sample)
    inspect('new-role',w.pages['chat'].new_role)
    inspect('care',w.pages['chat'].care.settings)
    w.go('devices')
    QTest.qWait(400)
    inspect('rule',lambda:w.pages['devices'].rule('1','测试设备','20','-'))
    w.resize(1080,760)
    w.apply_theme(1)
    w.go('chat')
    QTest.qWait(450)
    chat = w.pages['chat']
    inspect('role-list',chat.manage_roles,check=fit)
    def settings(d):
        d.findChild(f.SegmentedWidget).items['memory'].click()
        QTest.qWait(210)
        fit(d)
    inspect('companion-settings',chat.preferences,check=settings)
    w.core.call('vaultDrop','prefs',other)
    chat.roles.records.pop(other)
    # Exercise the real history sheet and locate a reply outside the latest 24 turns.
    from chat_history import History
    group = uid()
    for i in range(27):
        item = dict(id=uid(),title='周末去哪里散步',at=now()-3600000*(27-i),
                    text='周末去哪里散步' if i==0 else f'散步随记 {i}',
                    reply='慢慢走，路过河边的时候可以停下来听听风。' if i in (1,25) else '我在听。',
                    starred=i==1,epoch='')
        w.core.save(group,item['id'],item)
    chat.open(group)
    assert len(chat.turns)==24
    assert chat.recent_sessions()[0][0]==group
    QTest.qWait(250)
    chat.scroll.verticalScrollBar().setValue(135)
    chat.input.setPlainText('保留阅读位置')
    w.go('today')
    QTest.qWait(250)
    home.resume_chat.click()
    QTest.qWait(300)
    assert chat.input.toPlainText()=='保留阅读位置' and chat.scroll.verticalScrollBar().value()==135
    def check_drafts(d):
        d.drafts_only.click()
        d.query.setText('阅读位置')
        QTest.qWait(320)
        assert d.count==1
        fit(d)
        assert any(b.isVisible() and b.text()=='继续写' for b in d.findChildren(f.PushButton))
    inspect('draft-history',chat.history,check=check_drafts)
    chat.input.clear()
    chat.bottom()
    assert w.grab().scaledToWidth(1080,Qt.SmoothTransformation).save(str(output/'chat-active.png'))
    def search():
        d = next(d for d in w.findChildren(History) if d.isVisible())
        assert d.count==1
        fit(d)
        assert d.grab().scaledToWidth(1080,Qt.SmoothTransformation).save(str(output/'history-list.png'))
        d.query.setText('河边')
        QTest.qWait(350)
        assert d.count==2
        assert d.grab().scaledToWidth(1080,Qt.SmoothTransformation).save(str(output/'history.png'))
        d.stars.click()
        QTest.qWait(200)
        assert d.count==1
        next(b for b in d.findChildren(f.PushButton) if b.isVisible() and b.text()=='定位').click()
    QTimer.singleShot(450,search)
    chat.history()
    QTest.qWait(500)
    assert chat.target and '河边' in chat.target.text() and len(chat.turns)==27
    assert 0<=chat.target.mapTo(chat.scroll.viewport(),chat.target.rect().topLeft()).y()<chat.scroll.viewport().height()
    assert w.grab().scaledToWidth(1080,Qt.SmoothTransformation).save(str(output/'located.png'))
    inspect('edit-message',lambda:chat.edit_turn(chat.turns[1]))
    assert chat.turns[1]['text']=='散步随记 1'
    chat.star(chat.turns[1])
    assert not w.core.vault(group)[-2][2]['starred']
    inspect('delete-message',lambda:chat.delete_turn(chat.turns[1]),True)
    assert len(w.core.vault(group))==26
    chat.open('',True)
    assert not chat.recent_sessions()
    # Inspect real request previews, always cancel before any model call.
    def preview(name, text, expected):
        chat.input.setPlainText(text)
        def check_request(dlg):
            body = json.loads(dlg.findChild(f.PlainTextEdit).toPlainText())
            assert body['messages'][-1]['content'] == text
            instruction = body['messages'][0]['content']
            assert ('仅返回 JSON' in instruction) == (expected == 'plan'), name
            assert ('只倾听' in instruction) == (expected == 'listen'), name
            assert ('给一两条可选的建议' in instruction) == (expected == 'advice'), name
        inspect(name, chat.send, check=check_request)
        assert chat.input.toPlainText() == text and not chat.turns and not chat.job
        chat.input.clear()
    chat.profile = ['test','本机测试','chat','https://example.invalid','fixture','0','1']
    preview('vent','我只想吐槽，老板又让我新建表格。','listen')
    preview('intent','帮我记下明天下午要开会','plan')
    chat.mode.setCurrentIndex(2)
    preview('listen','同事又提醒我交表了','listen')
    preview('advice','现在帮我想想办法','advice')
    assert chat.mode.currentIndex() == 2
    chat.mode.setCurrentIndex(3)
    preview('manual-advice','明天面试有点紧张','advice')
    chat.open('',True)
    assert chat.mode.currentIndex() == 0
    title = '取回修好的相机'
    reply,plan = parse_plan(encode({'items':[dict(kind='task',title=title,day=today())]}))
    turn = dict(id=uid(),title='界面测试',text='帮我记一下今天要取回修好的相机',reply=reply,assistant=True,plan=plan)
    chat.turns.append(turn)
    chat.refresh()
    QTest.qWait(320)
    assert w.grab().scaledToWidth(1080,Qt.SmoothTransformation).save(str(output/'assistant.png'))
    inspect('review',lambda:chat.review(turn,False))
    assert not w.core.cards('3',today(),title)
    inspect('confirm',lambda:chat.review(turn,False),True)
    for undo in (False,True):
        if undo:
            w.go('chat')
            QTest.qWait(360)
            inspect('undo',lambda:chat.review(turn,True),True)
        w.go('today')
        QTest.qWait(400)
        assert bool(w.core.cards('3',today(),title))== (not undo)
        visible = [x.text() for x in w.pages['today'].findChildren(QLabel) if x.isVisible()]
        assert (title in visible)== (not undo)
    (output/'verified.txt').write_text(','.join(w.pages)+',profile,editor,compact,memory,memory-center,memory-import,memory-export,memory-scan,roles,new-role,care,rule,history,locate,star,edit,delete,vent,intent,listen,advice,manual-advice,cancel,confirm,refresh,undo')
