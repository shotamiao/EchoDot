"""Verify Android assistant SQL against the real life schema and dashboard queries."""
import sqlite3
from pathlib import Path

q = {s[2:s.index('*/')]:s for s in Path('android/res/raw/life.sql').read_text('utf8').splitlines() if s.startswith('/*')}
db = sqlite3.connect(':memory:')
def run(name, *args):
    return db.execute(q[name], args).fetchall()
for name in q:
    if name.startswith('init'):
        run(name)
run('lifeReceipts')
day='2027-04-25'
ticket='a'*32
rows=[(str(i)*32,k,title,'',day,start,end) for i,(k,title,start,end) in enumerate([
    ('3','买牛奶','',''),('0','跑步半小时','',''),('6','开会','09:00','10:00')],1)]
ids=''.join(row[0] for row in rows)
db.commit()
def create(batch):
    with db:
        run('lifeClaim',ticket,ids)
        for row in batch:
            run('lifeInsert',*row)
def must_fail(fn):
    try:
        fn()
    except sqlite3.IntegrityError:
        return
    raise AssertionError('failed to reject invalid action')
must_fail(lambda:create(rows[:-1]+[(*rows[-1][:-1],'08:30')]))
assert not run('lifeStatus',ticket) and not run('today',day,day,'0')
create(rows)
assert run('lifeStatus',ticket)==[('saved',ids)]
assert len(run('today',day,day,'0'))==len(run('studioDay',day,'0'))==3
assert run('homeNext',day,'08:00')[0][1]=='开会'
must_fail(lambda:create(rows))
run('toggle',rows[0][0])
assert str(run('one',rows[0][0])[0][8])=='1'
run('toggle',rows[0][0])
with db:
    for row in rows:
        run('delete',row[0])
    run('lifeRevoke',ticket)
assert run('lifeStatus',ticket)==[('undone',ids)]
assert not run('today',day,day,'0') and not run('studioDay',day,'0')
must_fail(lambda:create(rows))
print('Android life: atomic creation, dashboard/calendar refresh, undo and replay prevention OK')
