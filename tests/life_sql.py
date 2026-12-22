import sqlite3, tempfile
from pathlib import Path

sql = {s[2:s.index('*/')]:s for s in Path('android/res/raw/life.sql').read_text('utf8').splitlines() if s.startswith('/*')}
def opened(name):
    db = sqlite3.connect(name)
    for key in sql:
        if key.startswith('init'):
            db.execute(sql[key])
    return db
def rejected(db, key, args):
    try:
        db.execute(sql[key], args)
    except sqlite3.IntegrityError:
        return
    raise AssertionError(key)

with tempfile.TemporaryDirectory() as root:
    file = str(Path(root)/'local.db')
    db = opened(file)
    def add(n, kind, parent='', day='', alarm=''):
        return [str(n)*32,kind,"旅行 %'_","海边 🌊\n第二行",day,'','',str(parent)*32,0,alarm]
    note = add(1,0,day='2026-08-15')
    goal = add(2,4)
    stage = add(3,5,2)
    task = add(4,3,3,'2026-08-14','2026-08-13 09:00')
    for row in [note,goal,stage,task,add(5,3),add(6,3,day='2026-08-17')]:
        db.execute(sql['save'],row)
    db.commit()
    db.close()
    db = opened(file)
    rejected(db,'save',add(7,5,3))
    rejected(db,'save',add(7,1,day='2025-02-29'))
    rejected(db,'save',add(7,6,day='2026-08-15'))
    rejected(db,'save',add(7,3,alarm='2026-08-14 25:00'))
    event = add(7,6,day='2026-08-15')
    event[5:7] = ['14:00','13:59']
    rejected(db,'save',event)
    rejected(db,'save',add(8,3,2))
    rejected(db,'save',add(9,3,7))
    rejected(db,'delete',[goal[0]])
    rejected(db,'save',add(2,0))
    assert db.execute(sql['next']).fetchone()[0] == task[9]
    def ids(key,*args):
        return {r[0][0] for r in db.execute(sql[key],args)}
    assert ids('today','2026-08-15','2026-08-15',0)==set('145')
    assert {r[0] for r in db.execute(sql['week'],('2026-08-14','2026-08-16'))}=={'2026-08-14','2026-08-15'}
    assert ids('today','2026-08-17','2026-08-15',0)==set('6')
    assert ids('children',goal[0],0)==set('3')
    assert ids('search',"%'_",0)==set('123456')
    assert ids('search','🌊',0)==set('123456')
    db.execute(sql['toggle'],[task[0]])
    assert ids('today','2026-08-15','2026-08-15',0)==set('15')
    assert db.execute(sql['next']).fetchone()[0] is None
    db.execute(sql['toggle'],[task[0]])
    assert db.execute(sql['next']).fetchone()[0]==task[9]
    rows = list(db.execute(sql['backup']))
    target = opened(':memory:')
    with target:
        for r in rows:
            target.execute(sql['save'],[bytes.fromhex(a).decode() for a in r])
    assert list(target.execute(sql['backup']))==rows
    try:
        with target:
            target.execute('DELETE FROM entries WHERE kind=3')
            target.execute(sql['save'],add(9,3,7))
    except sqlite3.IntegrityError:
        pass
    assert list(target.execute(sql['backup']))==rows
    for n in range(50):
        item = add(7,2)
        item[0] = '%032x' % n
        db.execute(sql['save'],item)
    page = list(db.execute(sql['kind'],['2','0']))
    rest = list(db.execute(sql['kind'],['2','40']))
    assert len(page)==41 and len(rest)==10 and page[40][0]==rest[0][0]
    db.close()
    target.close()
