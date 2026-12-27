"""Run the Android profile statements against an isolated SQLite database."""
from pathlib import Path
import sqlite3

q = {s[2:s.index('*/')]:s for s in Path('android/res/raw/life.sql').read_text('utf8').splitlines() if s.startswith('/*')}
db = sqlite3.connect(':memory:')
def run(name, *args):
    return db.execute(q[name], args).fetchall()

run('initStudioKeys')
legacy = ('chat','https://a.invalid/v1/chat/completions','same','encrypted-a')
run('studioConfig', *legacy)
for _ in range(2):
    run('androidProfilesInit')
    run('androidMigrate')
first, = run('androidProfiles')
assert len(first)==8 and first[2:5]==legacy[:3] and first[6]==1
assert 'encrypted-a' not in str(first)
assert run('androidPrivate',first[0])[0] == (*legacy,first[7],1)
run('androidInsert','b','单独使用',*legacy[:3],'encrypted-b','v2')
assert [r[6] for r in run('androidProfiles')]==[1,0]
db.commit()
try:
    with db:
        run('androidUse','b')
        run('androidInsert','c','单独使用',*legacy[:3],'encrypted-c','v3')
except sqlite3.IntegrityError:
    pass
else:
    raise AssertionError('duplicate names must not overwrite existing profiles')
assert run('studioPrivate')==[legacy]
run('androidUse','b')
run('androidUnset',first[0])
run('androidDelete',first[0])
assert run('androidPrivate','b')[0][-1]==1
run('androidUnset','b')
run('androidDelete','b')
run('androidMigrate')
assert run('studioPrivate')==run('androidProfiles')==[]
print('Android profile migration, selection, privacy, rollback and deletion OK')
