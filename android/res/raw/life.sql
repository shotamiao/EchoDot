-- One named statement per line, shared by both native clients. Keep backup order parent-first.
-- Kinds: inbox, journal, memo, task, goal, milestone, event.
/*initTable*/CREATE TABLE IF NOT EXISTS entries(id TEXT PRIMARY KEY NOT NULL CHECK(length(id)=32 AND id NOT GLOB '*[^0-9a-f]*'),kind INTEGER NOT NULL CHECK(kind IN(0,1,2,3,4,5,6)),title TEXT NOT NULL CHECK(length(trim(title)) BETWEEN 1 AND 96),body TEXT NOT NULL CHECK(length(body)<=8192),day TEXT NOT NULL CHECK(day='' OR (length(day)=10 AND date(day,'+0 days') IS day)),start TEXT NOT NULL,end TEXT NOT NULL,parent TEXT NOT NULL,done INTEGER NOT NULL CHECK(done IN(0,1) AND (kind=3 OR done=0)),alarm TEXT NOT NULL,CHECK((start='' AND end='' AND kind<>6) OR (day<>'' AND length(start)=5 AND strftime('%H:%M',start) IS start AND start<'24:00' AND ((end='' AND kind<>6) OR (length(end)=5 AND strftime('%H:%M',end) IS end AND end>start AND end<'24:00')))),CHECK(alarm='' OR (length(alarm)=16 AND strftime('%Y-%m-%d %H:%M',alarm,'+0 minutes') IS alarm)),CHECK((kind IN (0,1,6) AND day<>'') OR kind NOT IN (0,1,6)))
/*initTree*/CREATE INDEX IF NOT EXISTS tree ON entries(parent,kind)
/*initDay*/CREATE INDEX IF NOT EXISTS days ON entries(day,start)
/*initAlarm*/CREATE INDEX IF NOT EXISTS alarms ON entries(alarm) WHERE alarm<>''
/*initLink*/CREATE TRIGGER IF NOT EXISTS link BEFORE INSERT ON entries WHEN (new.parent='' AND new.kind=5) OR (new.parent<>'' AND (new.id=new.parent OR new.kind NOT IN (3,5) OR NOT EXISTS(SELECT 1 FROM entries WHERE id=new.parent AND kind=CASE new.kind WHEN 3 THEN 5 ELSE 4 END))) OR EXISTS(SELECT 1 FROM entries WHERE parent=new.id AND ((kind=3 AND new.kind<>5) OR (kind=5 AND new.kind<>4))) BEGIN SELECT RAISE(ABORT,'parent'); END
/*initGuard*/CREATE TRIGGER IF NOT EXISTS guard BEFORE DELETE ON entries WHEN EXISTS(SELECT 1 FROM entries WHERE parent=old.id) BEGIN SELECT RAISE(ABORT,'children'); END
/*save*/INSERT OR REPLACE INTO entries VALUES(?,?,?,?,?,?,?,?,?,?)
/*delete*/DELETE FROM entries WHERE id=?
/*toggle*/UPDATE entries SET done=1-done WHERE id=? AND kind=3
/*next*/SELECT min(alarm) FROM entries WHERE done=0 AND alarm<>''
/*fire*/UPDATE entries SET alarm='' WHERE alarm<>'' AND alarm<=? AND done=0
/*one*/SELECT * FROM entries WHERE id=?
/*initSummary*/CREATE VIEW IF NOT EXISTS cards AS SELECT a.id,kind,title,substr(body,1,88) AS brief,day,start,end,parent,done,alarm,(SELECT count(*) FROM entries b WHERE b.kind=3 AND (b.parent=a.id OR b.parent IN (SELECT id FROM entries WHERE parent=a.id AND kind=5))) AS total,(SELECT count(*) FROM entries b WHERE b.kind=3 AND b.done=1 AND (b.parent=a.id OR b.parent IN (SELECT id FROM entries WHERE parent=a.id AND kind=5))) AS finished,a.rowid AS seq FROM entries a
/*week*/SELECT DISTINCT day FROM entries WHERE day BETWEEN ?1 AND ?2
/*today*/SELECT * FROM cards WHERE day=?1 OR (?1=?2 AND kind=3 AND done=0 AND day<?1) ORDER BY done,CASE WHEN day<>'' AND day<?1 THEN 0 WHEN start<>'' THEN 1 WHEN kind=3 THEN 2 ELSE 3 END,start,seq DESC LIMIT 41 OFFSET ?3
/*kind*/SELECT * FROM cards WHERE kind=?1 ORDER BY done,CASE WHEN kind IN (3,6) THEN nullif(day,'') IS NULL ELSE 0 END,CASE WHEN kind IN (3,6) THEN day END,start,seq DESC LIMIT 41 OFFSET ?2
/*children*/SELECT * FROM cards WHERE parent=?1 AND kind IN(3,4,5) AND (parent<>'' OR kind=4) ORDER BY done,seq LIMIT 41 OFFSET ?2
/*search*/SELECT * FROM cards WHERE instr(lower(title),lower(?1))>0 OR id IN (SELECT id FROM entries WHERE instr(lower(body),lower(?1))>0) ORDER BY seq DESC LIMIT 41 OFFSET ?2
/*parents*/SELECT a.id,CASE WHEN a.kind=5 THEN b.title||'  /  ' ELSE '' END||a.title FROM entries a LEFT JOIN entries b ON b.id=a.parent WHERE a.kind=?1 ORDER BY a.id=?2 DESC,a.rowid DESC LIMIT 200
/*count*/SELECT count(*) FROM entries
/*backup*/SELECT hex(id),hex(kind),hex(title),hex(body),hex(day),hex(start),hex(end),hex(parent),hex(done),hex(alarm) FROM entries ORDER BY CASE kind WHEN 4 THEN 0 WHEN 5 THEN 1 ELSE 2 END,rowid
