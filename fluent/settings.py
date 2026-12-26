import json
from pathlib import Path
from urllib.parse import urlsplit
from PyQt5.QtCore import QTimer
from PyQt5.QtWidgets import QFileDialog
from widgets_echo import (I, Page, Sheet, button, check, clear, column, combo,
                          confirm, f, field, icon, label, row, tool)
from life import device_info, device_name, fleet_state

SERVICES = [
 [
  "DeepSeek",
  "https://api.deepseek.com/chat/completions",
  "deepseek-flash",
  "chat"
 ],
 [
  "通义千问",
  "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
  "qwen-plus",
  "chat"
 ],
 [
  "Kimi",
  "https://api.moonshot.cn/v1/chat/completions",
  "kimi-k3.1-pro",
  "chat"
 ],
 [
  "智谱 GLM",
  "https://open.bigmodel.cn/api/paas/v4/chat/completions",
  "glm-5.4",
  "chat"
 ],
 [
  "豆包",
  "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
  "doubao-seed-2-2-turbo-261215",
  "chat"
 ],
 [
  "腾讯混元",
  "https://tokenhub.tencentmaas.com/v1/chat/completions",
  "hy3",
  "chat"
 ],
 [
  "百度文心",
  "https://qianfan.baidubce.com/v2/chat/completions",
  "ernie-4.5-turbo-128k",
  "chat"
 ],
 [
  "硅基流动",
  "https://api.siliconflow.cn/v1/chat/completions",
  "Qwen/Qwen2.5-72B-Instruct",
  "chat"
 ],
 [
  "OpenAI",
  "https://api.openai.com/v1/chat/completions",
  "gpt-4.1-mini",
  "chat"
 ],
 [
  "自定义 · OpenAI 兼容",
  "",
  "",
  "chat"
 ],
 [
  "Anthropic",
  "https://api.anthropic.com/v1/messages",
  "",
  "claude"
 ],
 [
  "Gemini",
  "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
  "",
  "gemini"
 ]
]


def models(raw):
    reply = json.loads(raw)
    values = reply.get('data',reply.get('models',[]))
    names = [str(x.get('id') or x.get('name') or '').removeprefix('models/') for x in values if isinstance(x,dict)]
    return sorted(set(x for x in names if x and len(x)<=120))[:1000]


def profile(owner, old=None):
    key,name,proto,url,model,stream,active = old or ('','','chat','','','1','')
    d = Sheet(owner,'编辑模型连接' if key else '添加模型连接','保存并使用',540)
    index = next((i for i,s in enumerate(SERVICES) if url and s[1]==url),9 if key else 0)
    if proto!='chat':
        index = next(i for i,s in enumerate(SERVICES) if s[3]==proto)
    service = combo([s[0] for s in SERVICES],index)
    nickname = field('为连接起个名字',name,64)
    address = field('完整的 HTTPS 接口地址',url,480)
    secret = field('留空沿用同一地址的密钥' if key else 'API Key','',512,True)
    pick = f.EditableComboBox()
    pick.setPlaceholderText('输入模型 ID 或获取列表')
    pick.setText(model)
    streaming = check('流式显示回复',stream!='0')
    status = label('测试会向此地址发送一条简短请求，可能产生费用。',13,muted=True,wrap=True)
    def preset(i):
        title,endpoint,default,p = SERVICES[i]
        nickname.setText(title)
        address.setText(endpoint)
        secret.clear()
        pick.clear()
        pick.setText(default)
        streaming.setEnabled(p=='chat')
        streaming.setChecked(p=='chat')
    if not old:
        preset(0)
    service.currentIndexChanged.connect(preset)
    address.textEdited.connect(lambda _:secret.clear())
    for text,w in [('服务商',service),('名称',nickname),('接口地址',address),('密钥',secret),('模型',pick)]:
        d.pair(text,w)
    def fields():
        endpoint = address.text().strip()
        p = SERVICES[service.currentIndex()][3]
        if p=='chat' and urlsplit(endpoint).path.rstrip('/') in ('','/v1'):
            endpoint = endpoint.rstrip('/') + '/chat/completions'
        return [p,endpoint,pick.text().strip(),secret.text().strip()]
    def save():
        owner.core.call('profileSave',key,nickname.text().strip(),*fields(),int(streaming.isChecked() and streaming.isEnabled()))
    def request(op):
        args = fields()
        def received(code,data):
            from PyQt5 import sip
            if sip.isdeleted(d) or not d.isVisible():
                return
            for w in controls:
                w.setEnabled(True)
            if code!='ok':
                status.setText('连接失败，请核对密钥、地址和网络。 '+code)
                return
            try:
                if op=='discover':
                    names = models(data)
                    if not names:
                        raise ValueError
                    pick.clear()
                    pick.addItems(names)
                    pick.setText(names[0])
                    status.setText(f'已找到 {len(names)} 个模型。')
                else:
                    obj = json.loads(data)
                    if not any(obj.get(k) for k in ('choices','content','candidates')):
                        raise ValueError
                    status.setText('测试成功，模型已响应。')
            except (ValueError,TypeError,AttributeError):
                status.setText('服务返回了无法识别的结果，请检查接口类型。')
        owner.core.call(op,key,*args,callback=received)
        for w in controls:
            w.setEnabled(False)
        status.setText('正在连接…')
    load = button('获取模型列表',lambda:request('discover'),I.SYNC)
    test = button('测试连接',lambda:request('probe'),I.CONNECT)
    controls = [load,test,service,address,secret,pick,d.yesButton]
    d.add(streaming,row(load,test,None),status)
    d.submit = save
    ok = d.exec_()
    secret.clear()
    if ok:
        owner.refresh()


class Devices(Page):
    def __init__(self,app):
        super().__init__('devices',app)
        self.title('设备',button('刷新',self.reload,I.SYNC))

    def reload(self):
        state = self.core.call('fleet')[0]
        if state[0]=='1' and state[2]=='0':
            self.core.call('fleetRefresh')
        self.refresh()

    def action(self,*args):
        self.core.call(*args)
        self.refresh()

    def join(self):
        d = Sheet(self.app,'加入设备组','连接')
        pw = field('设备组密码','',256,True)
        d.add(label('各端使用相同密码。连接后向 devices.shotamiao.online 同步在线和电量状态。服务仍在预览阶段。',wrap=True),pw)
        d.submit = lambda:self.core.call('fleetJoin',pw.text())
        if d.exec_():
            self.refresh()
        pw.clear()

    def rule(self,key,name,threshold,text):
        d = Sheet(self.app,name+'的低电量提醒')
        number = f.SpinBox()
        number.setRange(0,100)
        number.setSuffix(' %')
        number.setValue(int(threshold))
        msg = field('请及时充电',bytes.fromhex(text).decode() if text!='-' else '',80)
        d.pair('低于',number)
        d.pair('弹窗文案',msg)
        d.add(label('设为 0 可关闭。其他开启接收的设备会在电量低于阈值时提醒。',13,muted=True,wrap=True))
        d.submit = lambda:self.core.call('fleetRule',key,number.value(),msg.text())
        if d.exec_():
            self.refresh()

    def privacy(self,hidden):
        if hidden and not confirm(self.app,'结束隐身？','将恢复已授权的设备状态上报，并取消原有全局隐身设置。','恢复'):
            return
        self.action('privateMode',0 if hidden else 1)

    def refresh(self):
        clear(self.body)
        device = self.core.call('device')[0]
        net,battery,status = device_info(device)
        b = self.panel()
        b.addWidget(row(icon(I.IOT,24),label('这台电脑',17,True),None,label(net),label(battery,18,True),label(status,13,muted=True)))
        history = list(map(int,device[5:]))
        if max(history)>=0:
            b.addWidget(f.HorizontalSeparator())
            b.addWidget(label('近 7 天联网时长',14,True))
            from datetime import date,timedelta
            bars = row()
            for i in reversed(range(7)):
                col,box = column(4)
                n = history[i]
                box.addWidget(label('今天' if not i else (date.today()-timedelta(days=i)).strftime('%m/%d'),12,muted=True))
                bar = f.ProgressBar()
                bar.setMinimumWidth(30)
                bar.setValue(round(max(0,n)*100/max(1,max(history))))
                box.addWidget(bar)
                box.addWidget(label(f'{n//3600}时{n//60%60}分' if n>=0 else '—',12))
                bars.layout().addWidget(col,1)
            b.addWidget(bars)
        joined,receive,busy,status,snapshot,age = self.core.call('fleet')[0]
        active = joined=='1'
        def leave():
            if confirm(self.app,'退出设备组？','本机将停止上报和接收其他设备的提醒。','退出'):
                self.action('fleetLeave')
        hidden = self.core.call('privacy')[0][0]=='1'
        action = button('退出设备组',leave,kind='quiet') if active else button('输入密码加入',self.join,I.ADD,'primary')
        action.setEnabled(busy!='1' and (active or not hidden))
        self.section('设备组',button('结束隐身' if hidden else '隐身 1 小时',lambda:self.privacy(hidden),I.HIDE,'quiet'),action)
        if busy=='1':
            self.body.addWidget(label('正在同步…',muted=True))
            QTimer.singleShot(1200,lambda:self.refresh() if self.isVisible() else None)
            return
        if status:
            self.body.addWidget(label(status,muted=True,wrap=True))
        if not active:
            self.body.addWidget(label('在手机和电脑上使用同一个密码，查看多台设备的电量和在线状态。',muted=True,wrap=True))
            return
        notify = check('在本机接收其他设备的低电量提醒',receive=='1')
        notify.clicked.connect(lambda checked:self.action('fleetNotify',int(checked)))
        self.body.addWidget(notify)
        if snapshot:
            b = self.panel()
            for i,line in enumerate(snapshot.splitlines()[1:]):
                key,kind,own,state,pct,charge,seen,limit,text = line.split()
                name = device_name(kind,key)+('（本机）' if own=='1' else '')
                info = fleet_state(state,pct,int(age))
                if charge=='1' and int(age)<=180:
                    info += '  充电中'
                if i:
                    b.addWidget(f.HorizontalSeparator())
                b.addWidget(row(icon(I.PHONE if kind in ('phone','tablet') else I.IOT),label(name),None,label(info),
                    button('低于 '+limit+'%' if int(limit) else '设置提醒',
                           lambda args=(key,name,limit,text):self.rule(*args),I.RINGER)))


class Settings(Page):
    def __init__(self,app):
        super().__init__('settings',app)
        self.title('设置')

    def toggle_profile(self,key,remove=False):
        if remove and not confirm(self.app,'删除这条连接？','已保存的会话将继续保留。','删除'):
            return
        self.core.call('profileDelete' if remove else 'profileUse',key)
        self.refresh()

    def storage(self,restore):
        dialog = QFileDialog.getOpenFileName if restore else QFileDialog.getSaveFileName
        path,_ = dialog(self.app,'恢复生活记录' if restore else '导出生活记录','','EchoDot (*.edlife)')
        if not path:
            return
        if not restore and Path(path).exists():
            raise ValueError('请选择新文件名，以保留已有文件。')
        secure = self.core.call('local')[0][1]=='1'
        if not confirm(self.app,'替换本机生活记录？' if restore else ('导出加密备份？' if secure else '导出未加密备份？'),
            '将覆盖本机生活记录，无法撤销。' if restore else '备份仅包含生活记录。请将文件保存在安全位置。','恢复' if restore else '导出'):
            return
        result = self.core.lib.backup(path,restore,'')
        if result==2:
            d = Sheet(self.app,'解密备份','恢复')
            key = field('64 位资料库恢复密钥','',64,True)
            d.add(key)
            if not d.exec_():
                return
            result = self.core.lib.backup(path,restore,key.text())
            key.clear()
        if result!=1:
            raise ValueError('无法处理备份，请检查文件和资料库同步状态。')
        self.app.message('已恢复生活记录' if restore else '已导出生活记录')
        self.refresh()

    def recycle(self):
        d = Sheet(self.app,'冲突与回收站','关闭',520)
        d.cancelButton.hide()
        def recover(ticket):
            self.core.call('recover',ticket)
            d.accept()
            self.app.changed()
        items = self.core.call('bin')
        if not items:
            d.add(label('暂无可恢复的副本。',muted=True))
        for ticket,reason,title,at,key in items:
            d.add(row((label(title+'   '+at,wrap=True),1),button('恢复副本',lambda t=ticket:recover(t))))
        d.exec_()

    def refresh(self):
        clear(self.body)
        theme = combo(['跟随系统','浅色','深色'],self.app.theme_index)
        theme.currentIndexChanged.connect(self.app.apply_theme)
        self.panel().addWidget(row(icon(I.PALETTE),label('外观',16,True),None,theme))
        self.section('模型连接',button('添加连接',lambda:profile(self.app),I.ADD,'primary'))
        profiles = self.core.call('profiles')
        if not profiles:
            self.body.addWidget(label('添加模型后即可使用 AI 陪伴和生活助手。密钥由 Windows 加密保存在本机。',muted=True,wrap=True))
        for item in profiles:
            key,name,protocol,url,model,stream,active = item
            info,b = column(3)
            b.addWidget(label(name,15,True,wrap=True))
            b.addWidget(label(model+'   ·   '+str(urlsplit(url).hostname),13,muted=True,wrap=True))
            action = label('使用中',13,True) if active=='1' else button('切换',lambda key=key:self.toggle_profile(key))
            self.panel().addWidget(row((info,1),action,tool(I.EDIT,'编辑连接',lambda v=item:profile(self.app,v)),
                                      tool(I.DELETE,'删除连接',lambda key=key:self.toggle_profile(key,True))))
        self.section('本机数据')
        recording,access,sync = self.core.call('local')[0]
        b = self.panel()
        switch = check('记录本机联网时长', recording=='1')
        switch.clicked.connect(lambda v:self.core.call('recording',int(v)))
        b.addWidget(switch)
        b.addWidget(row(label('生活记录'),None,button('导出',lambda:self.storage(False)),button('恢复',lambda:self.storage(True)),button('冲突与回收站',self.recycle)))
        if access=='1':
            b.addWidget(row(label(sync or '已关联生活资料库'),None,button('立即同步',lambda:self.app.changed(),I.SYNC)))
        self.body.addWidget(label('关闭窗口后驻留系统托盘。右键托盘图标可退出回响。',13,muted=True,wrap=True))
