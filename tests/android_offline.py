"""A01. Exercise the Android SQL resource on a temporary, unpaired desktop SQLite DB."""
from contextlib import closing
from pathlib import Path
import sqlite3
import sys
import tempfile
import unittest
from zipfile import ZipFile


SOURCE = Path(__file__).resolve().parents[1] / "android/res/raw/life.sql"
SCHEMA = SOURCE.read_bytes()
DAY = "2026-12-26"
TASK = ("1" * 32, 3, "去还书", "顺路取书签", DAY, "", "", "", 0, "")
DIARY = ("2" * 32, 1, "冬日散步", "今天看到了雪 ❄️\n晚饭后又走了一圈。", DAY, "", "", "", 0, "")


class OfflineLife(unittest.TestCase):
    def setUp(self):
        self.sql = {}
        for line in SCHEMA.decode("utf-8").splitlines():
            if line.startswith("/*"):
                key, statement = line[2:].split("*/", 1)
                self.sql[key] = statement
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "life-v1.db"

    def open_store(self):
        # Apply the same named initialization statements on every open as LifeStore.
        db = sqlite3.connect(self.path, isolation_level=None)
        try:
            for key, statement in self.sql.items():
                if key.startswith("init"):
                    db.execute(statement)
            return db
        except Exception:
            db.close()
            raise

    def check_local(self, db):
        self.assertEqual(db.execute(self.sql["state"]).fetchone()[0], "")
        self.assertEqual(db.execute(self.sql["out"]).fetchall(), [])
        self.assertIsNone(db.execute(self.sql["next"]).fetchone()[0])

    def test_home_prioritizes_ongoing_then_upcoming_excluding_finished(self):
        with closing(self.open_store()) as db:
            for start,end,title,i in [('16:00','17:00','散步',3),('09:00','10:00','看展',4)]:
                db.execute(self.sql['save'],(str(i)*32,6,title,'',DAY,start,end,'',0,''))
            db.execute(self.sql['save'],TASK)
            self.assertIn('homeNext',self.sql)
            for clock,title in [('09:15','看展'),('10:00','散步'),('17:00',None)]:
                event=db.execute(self.sql['homeNext'],(DAY,clock)).fetchone()
                self.assertEqual(event and event[1],title)
            self.check_local(db)

    def test_focus_and_daily_count(self):
        with closing(self.open_store()) as db:
            for i, date in enumerate(['', DAY, '2026-12-20','2026-12-27'], 3):
                db.execute(self.sql['save'], (str(i)*32,3,'待办'+str(i),'',date,'','','',0,''))
            def get(key,day=DAY):
                return db.execute(self.sql[key],(day,DAY)).fetchone()
            self.assertEqual(get('homeTask')[1],'待办5')
            self.assertEqual(get('homeTotals'),(3,0))
            self.assertEqual(get('homeTask','2026-12-27')[1],'待办6')
            db.execute(self.sql['toggle'],('5'*32,))
            self.assertEqual(get('homeTask')[1],'待办4')
            db.execute(self.sql['toggle'],('4'*32,))
            self.assertEqual(get('homeTotals'),(2,1))
            self.assertEqual(get('homeTask')[1],'待办3')
            self.check_local(db)

    def test_reopen_and_complete(self):
        with closing(self.open_store()) as db:
            for item in (TASK, DIARY):
                db.execute(self.sql["save"], item)
            self.check_local(db)

        with closing(self.open_store()) as db:
            for item in (TASK, DIARY):
                self.assertEqual(db.execute(self.sql["one"], (item[0],)).fetchone(), item)
                rows = db.execute(self.sql["kind"], (str(item[1]), "0"))
                self.assertEqual([row[0] for row in rows], [item[0]])
            for key, args in [("today", (DAY, DAY, "0")), ("studioDay", (DAY, "0"))]:
                rows = db.execute(self.sql[key], args)
                self.assertCountEqual([row[0] for row in rows], [TASK[0], DIARY[0]])
            db.execute(self.sql["toggle"], (TASK[0],))
            self.check_local(db)

        with closing(self.open_store()) as db:
            self.assertEqual(db.execute(self.sql["one"], (TASK[0],)).fetchone()[8], 1)
            self.assertEqual(db.execute(self.sql["one"], (DIARY[0],)).fetchone(), DIARY)
            self.check_local(db)


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "--apk":
        with ZipFile(sys.argv[2]) as apk:
            packaged = apk.read("res/raw/life.sql")
        if packaged != SCHEMA:
            raise SystemExit("APK life.sql does not match current Android sources")
        SCHEMA = packaged
        print("APK resource matches android/res/raw/life.sql")
        del sys.argv[1:]
    unittest.main(verbosity=2)
