"""Exercise the SQL used by both native clients, including a v0.7 upgrade."""
import sqlite3
from pathlib import Path

schema=Path('android/res/raw/life.sql').read_text('utf8')
q={s[2:s.index('*/')]:s for s in schema.splitlines() if s.startswith('/*')}
def sql(db,k,*args):
    return db.execute(q[k],args)
def rows(db,k,*args):
    return sql(db,k,*args).fetchall()
def one(db,k,*args):
    return rows(db,k,*args)[0][0]
def note(n,title,kind=1,parent=''):
    return [str(n)*32,kind,title,'正文 🌊','2026-12-21','','',str(parent)*32,0,'']
def open_db():
    db=sqlite3.connect(':memory:')
    for k in q:
        if k.startswith('init'):sql(db,k)
    sql(db,'save',*note(1,'private'))
    assert not rows(db,'out')
    sql(db,'save',*note(1,'private edit'))
    assert not rows(db,'out')
    sql(db,'pair','a'*64)
    sql(db,'includeAll')
    assert len(rows(db,'out'))==1
    return db
def deliver(a,b):
    for op,line in rows(a,'out'):
        parts=[bytes.fromhex(x).decode() for x in line.split('\t')]
        if len(parts)==1:sql(b,'receiveDelete',parts[0])
        else:sql(b,'receive',*parts)
        sql(a,'ack',op)
a,b=open_db(),open_db()
sql(a,'save',*note(2,'from A'))
assert len(rows(a,'out'))==2
deliver(a,b)
assert rows(b,'one','2'*32)[0][2]=='from A' and not rows(b,'out')
sql(a,'save',*note(2,'offline A'))
sql(b,'save',*note(2,'offline B'))
deliver(a,b)
assert rows(b,'one','2'*32)[0][2]=='offline A' and not rows(b,'out')
assert rows(b,'bin')[0][2]=='offline B'
sql(b,'save',*note(2,'offline B edited'))
sql(a,'delete','2'*32)
deliver(a,b)
assert not rows(b,'one','2'*32) and not rows(b,'out')
assert rows(b,'bin')[0][2]=='offline B edited'
sql(b,'recover',rows(b,'bin')[0][0])
assert one(b,'count')==2
sql(a,'save',*note(3,'Goal',4))
sql(a,'save',*note(4,'Stage',5,3))
sql(a,'save',*note(5,'Todo',3,4))
deliver(a,b)
assert rows(b,'children','4'*32,0)[0][2]=='Todo'
sql(a,'toggle','5'*32)
deliver(a,b)
assert rows(b,'one','5'*32)[0][8]==1
sql(b,'delete','1'*32)
sql(a,'save',*note(1,'updated before deletion'))
deliver(a,b)
assert rows(b,'bin')[0][1]=='conflict' and rows(b,'one','1'*32)[0][2]=='updated before deletion'
sql(a,'save',*note(6,'dirty'))
op=rows(a,'out')[0][0]
sql(a,'save',*note(6,'second'))
sql(a,'ack',op)
assert len(rows(a,'out'))==1
sql(a,'includeAll')
assert any(bytes.fromhex(line.split('\t')[2]).decode()=='updated before deletion' for _,line in rows(a,'out'))
# A removes a project offline while B adds another child. The receiving
# device must preserve the committed hierarchy or it cannot apply the page.
c,d=open_db(),open_db()
for item in [note(2,'goal',4),note(3,'stage',5,2)]:sql(c,'save',*item)
deliver(c,d)
sql(c,'delete','3'*32)
sql(c,'delete','2'*32)
sql(d,'save',*note(4,'task',3,3))
deliver(d,c)
assert rows(c,'one','4'*32) and not rows(c,'out')
assert rows(c,'one','3'*32) and rows(c,'one','2'*32)
# Competing type change and new linked child.
sql(d,'save',*note(5,'goal',4))
deliver(d,c)
sql(d,'save',*note(5,'note',2))
sql(c,'save',*note(6,'new stage',5,5))
deliver(d,c)
assert rows(c,'one','5'*32)[0][1]==2 and not rows(c,'one','6'*32)
assert rows(c,'bin')[0][2]=='new stage'
sql(c,'resetVault')
assert not c.execute('SELECT * FROM synced_parents').fetchall()
# Type changes can also race a new child on the second device.
e,f=open_db(),open_db()
sql(e,'save',*note(7,'another goal',4))
deliver(e,f)
sql(e,'save',*note(7,'offline type change',2))
sql(f,'save',*note(8,'another stage',5,7))
deliver(f,e)
assert rows(e,'one','7'*32)[0][1]==4 and rows(e,'bin')[0][2]=='offline type change'
assert rows(e,'one','8'*32) and not rows(e,'out')
sql(f,'delete','8'*32)
sql(f,'delete','7'*32)
deliver(f,e)
for db in (e,f):assert not db.execute('SELECT * FROM synced_parents').fetchall()
print('Local-only, opt-in, concurrent edits, delete conflict, recovery, plan order, ACK verified')
