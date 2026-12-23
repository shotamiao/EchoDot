"""Exercise the shared desktop/mobile journal schema without user data."""
import sqlite3
from pathlib import Path
schema=Path('android/res/raw/life.sql').read_text('utf8')
q={s[2:s.index('*/')]:s for s in schema.splitlines() if s.startswith('/*')}
db=sqlite3.connect(':memory:')
def run(name,*args):
    return db.execute(q[name],args).fetchall()
for name in q:
    if name.startswith('init'):run(name)
def add(n,k,title,body,day,parent='',done=0):
    run('save',str(n)*32,k,title,body,day,'','',parent,done,'')
date='2024-04-05'
run('pair','a'*64)
add(1,1,'日记','不上传',date)
add(2,3,'跑步','',date,'',1)
add(3,3,'下周','', '2026-04-06')
add(4,2,'阅读','#ED10:habit',date)
run('studioCheck','5'*32,'4'*32,date)
run('studioCheck','6'*32,'4'*32,date)
assert len(run('studioTicks',date,date))==1
assert len(run('studioDay',date,0))==2
assert len(run('today',date,date,0))==2
assert not run('kind',2,0)
assert not run('search','阅读',0)
assert len(run('studioHabits'))==1
assert run('studioMonth',date,date)==[(date,2,1,1,1,0,0)]
n=run('changeCount')
run('studioPin','7'*32,'记得周日休息')
run('studioConfig','chat','https://example.com/v1/chat/completions','model','sealed')
assert run('changeCount')[0][0]==n[0][0]+1
assert not run('search','周日休息',0)
assert run('studioMemory')==[('7'*32,'记得周日休息')]
assert 'sealed' not in str(run('out')) and len(run('backup'))==6
run('studioEdit','7'*32,'周六休息')
assert run('studioMemory')==[('7'*32,'周六休息')]
run('studioUnpin','7'*32)
assert not run('studioMemory')
run('studioUncheck','4'*32,date)
assert not run('studioTicks',date,date)
run('studioArchive','4'*32)
assert run('studioHabits')[0][3]==1
run('studioRestore','4'*32)
assert run('studioHabits')[0][3]==0
add(7,4,'目标','','')
add(8,5,'步骤','','','7'*32)
add(9,3,'行动','','','8'*32)
assert run('children','7'*32,0)[0][10]==1
print('studio SQL: privacy, aggregation, date edges, check-in, plan tree and sync OK')
