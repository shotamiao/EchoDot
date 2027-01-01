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
/*next*/SELECT min(alarm) FROM entries WHERE done=0 AND alarm<>'' AND (SELECT primaryAlarm FROM sync_state)=1
/*fire*/UPDATE entries SET alarm='' WHERE (SELECT primaryAlarm FROM sync_state)=1 AND alarm<>'' AND alarm<=? AND done=0
/*one*/SELECT * FROM entries WHERE id=?
/*initSummary*/CREATE VIEW IF NOT EXISTS cards AS SELECT a.id,kind,title,substr(body,1,88) AS brief,day,start,end,parent,done,alarm,(SELECT count(*) FROM entries b WHERE b.kind=3 AND (b.parent=a.id OR b.parent IN (SELECT id FROM entries WHERE parent=a.id AND kind=5))) AS total,(SELECT count(*) FROM entries b WHERE b.kind=3 AND b.done=1 AND (b.parent=a.id OR b.parent IN (SELECT id FROM entries WHERE parent=a.id AND kind=5))) AS finished,a.rowid AS seq FROM entries a
/*week*/SELECT DISTINCT day FROM studio_cards WHERE day BETWEEN ?1 AND ?2
/*homeNext*/SELECT id,title,start,end FROM studio_cards WHERE day=?1 AND kind=6 AND end>?2 ORDER BY start,end,seq LIMIT 1
/*homeTask*/SELECT id,title,day,start FROM studio_cards WHERE kind=3 AND done=0 AND (day=?1 OR (?1=?2 AND day<?1)) ORDER BY day='',day,start='',start,seq DESC LIMIT 1
/*homeTotals*/SELECT count(*),coalesce(sum(done),0) FROM studio_cards WHERE kind=3 AND (day=?1 OR (?1=?2 AND day<?1 AND done=0))
-- Private Android presentation metadata. No note text, assistant context or device data.
/*androidDetails*/CREATE TABLE IF NOT EXISTS android_details(id TEXT PRIMARY KEY,source TEXT NOT NULL DEFAULT '',pos INTEGER NOT NULL DEFAULT 0,due TEXT NOT NULL DEFAULT '',pinned INTEGER NOT NULL DEFAULT 0,mood TEXT NOT NULL DEFAULT '')
/*androidDetail*/SELECT source,pos,due,pinned,mood FROM android_details WHERE id=?
/*androidAnnotated*/SELECT 1 FROM android_details WHERE id=? AND (source<>'' OR due<>'' OR pinned<>0 OR mood<>'')
/*studioGoals*/SELECT g.id,g.title,count(*),sum(t.done) FROM entries g JOIN entries m ON m.parent=g.id AND m.kind=5 JOIN entries t ON t.parent=m.id AND t.kind=3 WHERE g.kind=4 AND t.day BETWEEN ? AND ? GROUP BY g.id,g.title ORDER BY sum(t.done) DESC,count(*) DESC,g.title,g.id LIMIT 41 OFFSET ?
/*androidDetailSave*/INSERT OR REPLACE INTO android_details(id,source,pos,due,pinned,mood) VALUES(?,?,?,?,?,?)
/*androidTasks*/SELECT c.* FROM studio_cards c LEFT JOIN android_details d ON c.id=d.id WHERE c.kind=3 AND CASE ?1 WHEN 'today' THEN c.day=?2 AND c.done=0 WHEN 'upcoming' THEN c.day>?2 AND c.done=0 WHEN 'unscheduled' THEN c.day='' AND c.done=0 WHEN 'late' THEN c.done=0 AND coalesce(nullif(d.due,''),nullif(c.day,''))<?2 WHEN 'done' THEN c.done=1 ELSE 1 END ORDER BY c.done,c.day='',c.day,c.start='',c.start,c.seq DESC LIMIT 41 OFFSET ?3
/*androidNotes*/SELECT c.* FROM studio_cards c LEFT JOIN android_details d ON c.id=d.id WHERE c.kind=?1 AND (?2='all' OR (?2='pinned' AND d.pinned=1) OR (?2='mood' AND d.mood<>'')) ORDER BY coalesce(d.pinned,0) DESC,c.seq DESC LIMIT 41 OFFSET ?3
/*today*/SELECT * FROM studio_cards WHERE day=?1 OR (?1=?2 AND kind=3 AND done=0 AND day<?1) ORDER BY done,CASE WHEN day<>'' AND day<?1 THEN 0 WHEN start<>'' THEN 1 WHEN kind=3 THEN 2 ELSE 3 END,start,seq DESC LIMIT 41 OFFSET ?3
/*kind*/SELECT * FROM studio_cards WHERE kind=?1 ORDER BY done,CASE WHEN kind IN (3,6) THEN nullif(day,'') IS NULL ELSE 0 END,CASE WHEN kind IN (3,6) THEN day END,start,seq DESC LIMIT 41 OFFSET ?2
/*children*/SELECT * FROM cards WHERE parent=?1 AND kind IN(3,4,5) AND (parent<>'' OR kind=4) ORDER BY done,seq LIMIT 41 OFFSET ?2
/*globalSearch*/SELECT c.id,c.kind,c.title,e.body,c.day,c.start FROM studio_cards c JOIN entries e ON e.id=c.id WHERE (?2='-1' OR c.kind=CAST(?2 AS INTEGER)) AND (?3='' OR c.day BETWEEN ?3 AND ?4) AND (?1='' OR instr(lower(c.title),lower(?1))>0 OR instr(lower(e.body),lower(?1))>0) ORDER BY c.seq DESC LIMIT ?5
/*search*/SELECT * FROM studio_cards WHERE instr(lower(title),lower(?1))>0 OR id IN (SELECT id FROM entries WHERE instr(lower(body),lower(?1))>0) ORDER BY seq DESC LIMIT 41 OFFSET ?2
/*parents*/SELECT a.id,CASE WHEN a.kind=5 THEN b.title||'  /  ' ELSE '' END||a.title FROM entries a LEFT JOIN entries b ON b.id=a.parent WHERE a.kind=?1 ORDER BY a.id=?2 DESC,a.rowid DESC LIMIT 200
/*count*/SELECT count(*) FROM entries
/*backup*/SELECT hex(id),hex(kind),hex(title),hex(body),hex(day),hex(start),hex(end),hex(parent),hex(done),hex(alarm) FROM entries ORDER BY CASE kind WHEN 4 THEN 0 WHEN 5 THEN 1 ELSE 2 END,rowid
-- Life v0.8. Atomic journal shared by Windows and Android. The public server never opens this database.
/*initState*/CREATE TABLE IF NOT EXISTS sync_state(vault TEXT NOT NULL,seq INTEGER NOT NULL,applying INTEGER NOT NULL,primaryAlarm INTEGER NOT NULL)
/*initInitial*/INSERT INTO sync_state SELECT '',0,0,1 WHERE NOT EXISTS(SELECT 1 FROM sync_state)
/*initChanges*/CREATE TABLE IF NOT EXISTS changes(num INTEGER PRIMARY KEY,op TEXT UNIQUE DEFAULT (lower(hex(randomblob(16)))),id,kind,title,body,day,start,end,parent,done,alarm)
/*initChangesById*/CREATE INDEX IF NOT EXISTS change_id ON changes(id)
/*initBin*/CREATE TABLE IF NOT EXISTS recycle(ticket INTEGER PRIMARY KEY AUTOINCREMENT,reason TEXT NOT NULL,added TEXT DEFAULT CURRENT_TIMESTAMP,id,kind,title,body,day,start,end,parent,done,alarm)
/*initOnSave*/CREATE TRIGGER IF NOT EXISTS send_save AFTER INSERT ON entries WHEN (SELECT vault<>'' AND applying=0 FROM sync_state) BEGIN INSERT INTO changes(id,kind,title,body,day,start,end,parent,done,alarm) VALUES(new.id,new.kind,new.title,new.body,new.day,new.start,new.end,new.parent,new.done,new.alarm); END
/*initOnToggle*/CREATE TRIGGER IF NOT EXISTS send_toggle AFTER UPDATE OF done ON entries WHEN (SELECT vault<>'' AND applying=0 FROM sync_state) BEGIN INSERT INTO changes(id,kind,title,body,day,start,end,parent,done,alarm) VALUES(new.id,new.kind,new.title,new.body,new.day,new.start,new.end,new.parent,new.done,new.alarm); END
/*initOnDelete*/CREATE TRIGGER IF NOT EXISTS send_delete AFTER DELETE ON entries WHEN (SELECT applying=0 FROM sync_state) BEGIN INSERT INTO recycle(reason,id,kind,title,body,day,start,end,parent,done,alarm) VALUES('deleted',old.id,old.kind,old.title,old.body,old.day,old.start,old.end,old.parent,old.done,old.alarm); INSERT INTO changes(id) SELECT old.id WHERE (SELECT vault<>'' FROM sync_state); END
/*state*/SELECT vault,seq,primaryAlarm,(SELECT count(*) FROM changes),(SELECT count(*) FROM recycle WHERE reason='conflict') FROM sync_state
/*pair*/UPDATE sync_state SET vault=?,primaryAlarm=0 WHERE vault=''
/*alarmRole*/UPDATE sync_state SET primaryAlarm=?
/*includeAll*/INSERT INTO changes(id,kind,title,body,day,start,end,parent,done,alarm) SELECT * FROM entries WHERE NOT EXISTS(SELECT 1 FROM changes WHERE changes.id=entries.id) ORDER BY CASE kind WHEN 4 THEN 0 WHEN 5 THEN 1 ELSE 2 END,rowid
/*out*/SELECT op,CASE WHEN kind IS NULL THEN hex(id) ELSE hex(id)||char(9)||hex(kind)||char(9)||hex(title)||char(9)||hex(body)||char(9)||hex(day)||char(9)||hex(start)||char(9)||hex(end)||char(9)||hex(parent)||char(9)||hex(done)||char(9)||hex(alarm) END FROM changes ORDER BY num LIMIT 8
-- Retain only the last accepted goals and milestones to reconnect incoming
-- children after an offline parent deletion or type change. Drop on unpair.
/*initBase*/CREATE TABLE IF NOT EXISTS synced_parents(id TEXT PRIMARY KEY,kind INTEGER,title,body,day,start,end,parent,done,alarm)
/*initBaseClear*/CREATE TRIGGER IF NOT EXISTS clear_parents AFTER UPDATE OF vault ON sync_state WHEN new.vault='' BEGIN DELETE FROM synced_parents; END
/*initAckView*/CREATE VIEW IF NOT EXISTS sync_ack AS SELECT op FROM changes
/*initAck*/CREATE TRIGGER IF NOT EXISTS accept_op INSTEAD OF INSERT ON sync_ack BEGIN DELETE FROM synced_parents WHERE id=(SELECT id FROM changes WHERE op=new.op); INSERT INTO synced_parents SELECT id,kind,title,body,day,start,end,parent,done,alarm FROM changes WHERE op=new.op AND kind IN (4,5); DELETE FROM changes WHERE op=new.op; END
/*ack*/INSERT INTO sync_ack VALUES(?)
/*ours*/SELECT count(*) FROM changes WHERE op=?
/*advance*/UPDATE sync_state SET seq=?
/*resetQueue*/DELETE FROM changes
/*resetVault*/UPDATE sync_state SET vault='',seq=0,primaryAlarm=1,applying=0
/*mute*/UPDATE sync_state SET applying=1
/*unmute*/UPDATE sync_state SET applying=0
/*initRemoved*/CREATE VIEW IF NOT EXISTS sync_removed AS SELECT id FROM entries
/*initDrop*/CREATE TABLE IF NOT EXISTS drop_ids(id TEXT PRIMARY KEY)
/*initReceiveDelete*/CREATE TRIGGER IF NOT EXISTS apply_removal INSTEAD OF INSERT ON sync_removed BEGIN UPDATE sync_state SET applying=1; INSERT INTO drop_ids SELECT new.id; INSERT INTO drop_ids SELECT id FROM entries WHERE parent=new.id; INSERT OR IGNORE INTO drop_ids SELECT id FROM entries WHERE parent IN (SELECT id FROM entries WHERE parent=new.id); INSERT INTO recycle(reason,id,kind,title,body,day,start,end,parent,done,alarm) SELECT CASE WHEN e.id<>new.id OR EXISTS(SELECT 1 FROM changes WHERE id=e.id) THEN 'conflict' ELSE 'deleted' END,e.* FROM entries e WHERE e.id IN (SELECT id FROM drop_ids); DELETE FROM synced_parents WHERE id IN (SELECT id FROM drop_ids); DELETE FROM changes WHERE id IN (SELECT id FROM drop_ids); DELETE FROM entries WHERE kind=3 AND id IN (SELECT id FROM drop_ids); DELETE FROM entries WHERE kind=5 AND id IN (SELECT id FROM drop_ids); DELETE FROM entries WHERE id=new.id; DELETE FROM drop_ids; UPDATE sync_state SET applying=0; END
/*receiveDelete*/INSERT INTO sync_removed VALUES(?)
/*initFixIds*/CREATE TABLE IF NOT EXISTS fix_ids(id TEXT PRIMARY KEY)
/*initFixView*/CREATE VIEW IF NOT EXISTS sync_fix AS SELECT id FROM synced_parents
/*initFix*/CREATE TRIGGER IF NOT EXISTS fix_ancestors INSTEAD OF INSERT ON sync_fix BEGIN INSERT INTO fix_ids SELECT p.id FROM synced_parents p WHERE p.id=new.id AND NOT EXISTS(SELECT 1 FROM entries e WHERE e.id=p.id AND e.kind=p.kind); INSERT OR IGNORE INTO fix_ids SELECT p.parent FROM synced_parents p JOIN fix_ids f ON f.id=p.id WHERE p.kind=5 AND NOT EXISTS(SELECT 1 FROM entries WHERE id=p.parent AND kind=4); INSERT INTO recycle(reason,id,kind,title,body,day,start,end,parent,done,alarm) SELECT 'conflict',e.* FROM entries e JOIN fix_ids f ON f.id=e.id; UPDATE recycle SET reason='conflict' WHERE ticket IN (SELECT max(r.ticket) FROM recycle r JOIN fix_ids f ON r.id=f.id GROUP BY r.id); INSERT INTO sync_removed SELECT e.id FROM entries e JOIN fix_ids f ON e.parent=f.id; UPDATE sync_state SET applying=1; DELETE FROM changes WHERE id IN (SELECT id FROM fix_ids); INSERT OR REPLACE INTO entries SELECT p.* FROM synced_parents p JOIN fix_ids f ON p.id=f.id ORDER BY p.kind; DELETE FROM fix_ids; END
/*initInbox*/CREATE VIEW IF NOT EXISTS sync_input AS SELECT * FROM entries
/*initReceive*/CREATE TRIGGER IF NOT EXISTS apply_entry INSTEAD OF INSERT ON sync_input BEGIN INSERT INTO sync_removed SELECT id FROM entries WHERE parent=new.id AND ((kind=3 AND new.kind<>5) OR (kind=5 AND new.kind<>4)); UPDATE sync_state SET applying=1; INSERT INTO sync_fix SELECT new.parent WHERE new.parent<>''; UPDATE sync_state SET applying=1; DELETE FROM synced_parents WHERE id=new.id; INSERT INTO synced_parents SELECT new.id,new.kind,new.title,new.body,new.day,new.start,new.end,new.parent,new.done,new.alarm WHERE new.kind IN (4,5); INSERT INTO recycle(reason,id,kind,title,body,day,start,end,parent,done,alarm) SELECT 'conflict',e.* FROM entries e WHERE e.id=new.id AND EXISTS(SELECT 1 FROM changes WHERE id=e.id) AND NOT (e.kind=new.kind AND e.title=new.title AND e.body=new.body AND e.day=new.day AND e.start=new.start AND e.end=new.end AND e.parent=new.parent AND e.done=new.done AND e.alarm=new.alarm); UPDATE recycle SET reason='conflict' WHERE ticket=(SELECT max(ticket) FROM recycle WHERE id=new.id) AND EXISTS(SELECT 1 FROM changes WHERE id=new.id AND kind IS NULL); DELETE FROM changes WHERE id=new.id; INSERT OR REPLACE INTO entries VALUES(new.id,new.kind,new.title,new.body,new.day,new.start,new.end,new.parent,new.done,new.alarm); UPDATE sync_state SET applying=0; END
/*receive*/INSERT INTO sync_input VALUES(?,?,?,?,?,?,?,?,?,?)
/*bin*/SELECT ticket,reason,title,added,id FROM recycle ORDER BY ticket DESC LIMIT 60
/*compare*/SELECT a.title,a.body,a.day,a.start,a.end,a.alarm,a.done,b.title,b.body,b.day,b.start,b.end,b.alarm,b.done FROM recycle a LEFT JOIN entries b ON b.id=a.id WHERE ticket=?
/*initRecoverView*/CREATE VIEW IF NOT EXISTS recover_entry AS SELECT ticket FROM recycle
/*initRecover*/CREATE TRIGGER IF NOT EXISTS recover_copy INSTEAD OF INSERT ON recover_entry BEGIN INSERT INTO entries SELECT lower(hex(randomblob(16))),CASE WHEN kind=5 AND NOT EXISTS(SELECT 1 FROM entries WHERE id=r.parent AND kind=4) THEN 4 ELSE kind END,title,body,day,start,end,CASE WHEN EXISTS(SELECT 1 FROM entries WHERE id=r.parent AND kind=CASE r.kind WHEN 3 THEN 5 ELSE 4 END) THEN parent ELSE '' END,done,alarm FROM recycle r WHERE ticket=new.ticket; DELETE FROM recycle WHERE ticket=new.ticket; END
/*recover*/INSERT INTO recover_entry VALUES(?)
/*purge*/DELETE FROM recycle WHERE ticket=?
/*initCredential*/CREATE TABLE IF NOT EXISTS life_secret(slot INTEGER PRIMARY KEY CHECK(slot=1),wrapped TEXT NOT NULL)
/*remember*/INSERT OR REPLACE INTO life_secret VALUES(1,?)
/*forget*/DELETE FROM life_secret
/*credential*/SELECT wrapped FROM life_secret
/*linked*/SELECT count(*) FROM life_secret
/*changeCount*/SELECT count(*) FROM changes
/*lastTicket*/SELECT max(ticket) FROM recycle
/*initSpace*/CREATE TABLE IF NOT EXISTS space_device(slot INTEGER PRIMARY KEY CHECK(slot=1),sealed TEXT NOT NULL)
/*spacePut*/INSERT OR REPLACE INTO space_device VALUES(1,?)
/*spaceGet*/SELECT sealed FROM space_device
/*spaceOut*/DELETE FROM space_device
-- v0.10. Habit definitions and dated marks travel in regular encrypted memo envelopes.
-- Only explicit memories are synced. Provider configuration never enters entries, backup or changes.
/*initStudioKeys*/CREATE TABLE IF NOT EXISTS studio_keys(slot INTEGER PRIMARY KEY CHECK(slot=1),provider TEXT NOT NULL,endpoint TEXT NOT NULL,model TEXT NOT NULL,sealed TEXT NOT NULL)
/*initStudioCards*/CREATE VIEW IF NOT EXISTS studio_cards AS SELECT * FROM cards WHERE NOT (kind=2 AND (substr(brief,1,13)='#ED10:memory'||char(10) OR brief IN ('#ED10:habit','#ED10:archive') OR (length(brief)=44 AND substr(brief,1,12)='#ED10:check:')))
/*studioMonth*/SELECT day,count(*),sum(kind=1),sum(kind=3),sum(kind=3 AND done=1),sum(kind=6),sum(kind=2) FROM studio_cards WHERE day BETWEEN ? AND ? GROUP BY day ORDER BY day
/*studioDay*/SELECT id,kind,title,brief,start,end,done FROM studio_cards WHERE day=? ORDER BY start='',start,seq DESC LIMIT 31 OFFSET ?
/*studioNotes*/SELECT id,kind,title,day FROM studio_cards WHERE (?1='' OR instr(lower(title),lower(?1))>0) ORDER BY seq DESC LIMIT 41 OFFSET ?2
/*studioEntry*/SELECT title,body,kind,day FROM entries WHERE id=?
/*studioHabits*/SELECT id,title,day,body='#ED10:archive' FROM entries WHERE kind=2 AND body IN ('#ED10:habit','#ED10:archive') ORDER BY rowid
/*studioTicks*/SELECT DISTINCT substr(body,13),day FROM entries WHERE kind=2 AND length(body)=44 AND substr(body,1,12)='#ED10:check:' AND day BETWEEN ? AND ? ORDER BY day
/*studioCheck*/INSERT INTO entries SELECT ?1,2,title,'#ED10:check:'||id,?3,'','','',0,'' FROM entries WHERE id=?2 AND kind=2 AND body='#ED10:habit' AND ?3 BETWEEN day AND date('now','localtime') AND NOT EXISTS(SELECT 1 FROM entries WHERE kind=2 AND body='#ED10:check:'||?2 AND day=?3)
/*studioUncheck*/DELETE FROM entries WHERE kind=2 AND body='#ED10:check:'||?1 AND day=?2
/*studioArchive*/INSERT OR REPLACE INTO entries SELECT id,2,title,'#ED10:archive',day,'','','',0,'' FROM entries WHERE kind=2 AND id=? AND body='#ED10:habit'
/*studioRestore*/INSERT OR REPLACE INTO entries SELECT id,2,title,'#ED10:habit',day,'','','',0,'' FROM entries WHERE kind=2 AND id=? AND body='#ED10:archive'
/*studioInsert*/INSERT INTO entries VALUES(?,?,?,?,?,'','',?,0,'')
-- Keep only the ticket and entry IDs here. The reviewed values stay in ChatVault.
/*lifeReceipts*/CREATE TABLE IF NOT EXISTS assistant_batches(ticket TEXT PRIMARY KEY,ids TEXT NOT NULL,created TEXT DEFAULT CURRENT_TIMESTAMP,undone TEXT)
/*lifeClaim*/INSERT INTO assistant_batches(ticket,ids) VALUES(?,?)
/*lifeStatus*/SELECT CASE WHEN undone IS NULL THEN 'saved' ELSE 'undone' END,ids FROM assistant_batches WHERE ticket=?
/*lifeInsert*/INSERT INTO entries VALUES(?,?,?,?,?,?,?,'',0,'')
/*lifeRevoke*/UPDATE assistant_batches SET undone=CURRENT_TIMESTAMP WHERE ticket=? AND undone IS NULL
/*studioPin*/INSERT INTO entries VALUES(?,2,'小铃记忆','#ED10:memory'||char(10)||?,'','','','',0,'')
/*studioEdit*/INSERT OR REPLACE INTO entries SELECT id,2,'小铃记忆','#ED10:memory'||char(10)||?2,'','','','',0,'' FROM entries WHERE id=?1 AND kind=2 AND substr(body,1,13)='#ED10:memory'||char(10)
/*studioUnpin*/DELETE FROM entries WHERE kind=2 AND id=? AND substr(body,1,13)='#ED10:memory'||char(10)
/*studioClear*/DELETE FROM entries WHERE kind=2 AND substr(body,1,13)='#ED10:memory'||char(10)
/*studioMemory*/SELECT id,substr(body,14) FROM entries WHERE kind=2 AND substr(body,1,13)='#ED10:memory'||char(10) ORDER BY rowid DESC
/*studioConfig*/INSERT OR REPLACE INTO studio_keys VALUES(1,?,?,?,?)
/*studioPublic*/SELECT provider,endpoint,model,sealed<>'' FROM studio_keys
/*studioPrivate*/SELECT provider,endpoint,model,sealed FROM studio_keys
/*studioForget*/DELETE FROM studio_keys
-- Android only. Keep the active ciphertext compatible with the original single-connection reader.
/*androidProfilesInit*/CREATE TABLE IF NOT EXISTS android_profiles(id TEXT PRIMARY KEY,name TEXT NOT NULL UNIQUE COLLATE NOCASE,provider TEXT NOT NULL,endpoint TEXT NOT NULL,model TEXT NOT NULL,sealed TEXT NOT NULL UNIQUE,revision TEXT NOT NULL)
/*androidMigrate*/INSERT INTO android_profiles SELECT lower(hex(randomblob(16))),'原有连接 · '||lower(hex(randomblob(3))),provider,endpoint,model,sealed,lower(hex(randomblob(16))) FROM studio_keys k WHERE sealed<>'' AND NOT EXISTS(SELECT 1 FROM android_profiles p WHERE p.sealed=k.sealed)
/*androidProfiles*/SELECT id,name,provider,endpoint,model,'',EXISTS(SELECT 1 FROM studio_keys k WHERE k.sealed=p.sealed),revision FROM android_profiles p ORDER BY rowid
/*androidPrivate*/SELECT provider,endpoint,model,sealed,revision,EXISTS(SELECT 1 FROM studio_keys k WHERE k.sealed=p.sealed) FROM android_profiles p WHERE id=?
/*androidInsert*/INSERT INTO android_profiles VALUES(?,?,?,?,?,?,?)
/*androidUse*/INSERT OR REPLACE INTO studio_keys SELECT 1,provider,endpoint,model,sealed FROM android_profiles WHERE id=?
/*androidUnset*/DELETE FROM studio_keys WHERE sealed=(SELECT sealed FROM android_profiles WHERE id=?)
/*androidDelete*/DELETE FROM android_profiles WHERE id=?

-- Android-only metadata. No fields are added to the shared ED1 wire format.
/*mobileInitPlanner*/CREATE VIEW IF NOT EXISTS planner_cards AS SELECT * FROM studio_cards WHERE kind>=3
/*plannerWeek*/SELECT DISTINCT day FROM planner_cards WHERE day BETWEEN ?1 AND ?2
/*plannerToday*/SELECT * FROM planner_cards WHERE day=?1 OR (?1=?2 AND kind=3 AND done=0 AND day<?1) ORDER BY done,CASE WHEN day<>'' AND day<?1 THEN 0 WHEN start<>'' THEN 1 WHEN kind=3 THEN 2 ELSE 3 END,start,seq DESC LIMIT 41 OFFSET ?3
/*plannerGlobalSearch*/SELECT c.id,c.kind,c.title,e.body,c.day,c.start FROM planner_cards c JOIN entries e ON e.id=c.id WHERE (?2='-1' OR c.kind=CAST(?2 AS INTEGER)) AND (?3='' OR c.day BETWEEN ?3 AND ?4) AND (?1='' OR instr(lower(c.title),lower(?1))>0 OR instr(lower(e.body),lower(?1))>0) ORDER BY c.seq DESC LIMIT ?5
/*mobileInitVersion*/CREATE TABLE IF NOT EXISTS mobile_revision(slot INTEGER PRIMARY KEY,revision INTEGER NOT NULL)
/*mobileInitSeed*/INSERT OR IGNORE INTO mobile_revision VALUES(1,0)
/*mobileInitAdded*/CREATE TRIGGER IF NOT EXISTS mobile_added AFTER INSERT ON entries BEGIN UPDATE mobile_revision SET revision=revision+1; END
/*mobileInitChanged*/CREATE TRIGGER IF NOT EXISTS mobile_changed AFTER UPDATE ON entries BEGIN UPDATE mobile_revision SET revision=revision+1; END
/*mobileInitRemoved*/CREATE TRIGGER IF NOT EXISTS mobile_removed AFTER DELETE ON entries BEGIN UPDATE mobile_revision SET revision=revision+1; END
/*mobileRevision*/SELECT revision FROM mobile_revision WHERE slot=1
/*mobileIncoming*/SELECT * FROM entries ORDER BY CASE kind WHEN 4 THEN 0 WHEN 5 THEN 1 ELSE 2 END,rowid
/*mobilePrivateRows*/SELECT id,parent,kind FROM entries WHERE id IN (SELECT id FROM entry_privacy)
/*mobilePreview*/SELECT kind,count(*) FROM studio_cards GROUP BY kind ORDER BY kind
/*mobileInitPrivacy*/CREATE TABLE IF NOT EXISTS entry_privacy(id TEXT PRIMARY KEY,flags INTEGER NOT NULL CHECK(flags BETWEEN 1 AND 3))
/*mobileInitLinks*/CREATE TABLE IF NOT EXISTS mobile_links(source TEXT NOT NULL,id TEXT NOT NULL,PRIMARY KEY(source,id))
/*mobileInitTargets*/CREATE INDEX IF NOT EXISTS mobile_targets ON mobile_links(id)
/*mobileLink*/INSERT OR IGNORE INTO mobile_links VALUES(?,?)
/*mobileOrigins*/SELECT flags FROM entry_privacy JOIN mobile_links ON source=entry_privacy.id WHERE mobile_links.id=?
/*mobileCopyLinks*/INSERT OR IGNORE INTO mobile_links SELECT source,? FROM mobile_links WHERE id=?
/*mobileInitSources*/CREATE INDEX IF NOT EXISTS derived_tasks ON android_details(source) WHERE source<>''
/*mobileInitBlock*/CREATE TRIGGER IF NOT EXISTS block_private AFTER INSERT ON changes WHEN EXISTS(SELECT 1 FROM entry_privacy WHERE id=new.id) BEGIN DELETE FROM changes WHERE num=new.num; END
/*mobileInitProtect*/CREATE TRIGGER IF NOT EXISTS cancel_private AFTER INSERT ON entry_privacy BEGIN DELETE FROM changes WHERE id=new.id; END
/*mobileInitReadable*/CREATE VIEW IF NOT EXISTS readable_entries AS SELECT rowid AS rowid,* FROM entries WHERE id NOT IN (SELECT id FROM entry_privacy)
/*mobileInitCards*/CREATE VIEW IF NOT EXISTS readable_cards AS SELECT * FROM studio_cards WHERE id NOT IN (SELECT id FROM entry_privacy)
/*mobileBlockedParent*/SELECT 1 FROM synced_parents WHERE id=? AND parent IN (SELECT id FROM entry_privacy)
/*mobileFlags*/SELECT flags FROM entry_privacy WHERE id=?
/*mobilePrivate*/INSERT OR REPLACE INTO entry_privacy VALUES(?,?)
/*mobilePublic*/DELETE FROM entry_privacy WHERE id=?
/*mobileDerived*/SELECT id FROM entries WHERE parent=?1 UNION SELECT id FROM android_details WHERE source=?1 UNION SELECT id FROM mobile_links WHERE source=?1
/*mobileChildren*/SELECT 1 FROM entry_privacy WHERE id IN (SELECT id FROM entries WHERE parent=?1 OR parent IN (SELECT id FROM entries WHERE parent=?1)) LIMIT 1
/*mobileCount*/SELECT count(*) FROM readable_entries
/*mobileRecover*/SELECT id,kind,title,body,day,start,end,parent,done,alarm FROM recycle WHERE ticket=?
-- Local delivery states: 0 snoozed, 1 waiting for delivery, 2 delivered, 3 dismissed, 4 inbox only.
/*mobileInitNotices*/CREATE TABLE IF NOT EXISTS mobile_notices(id TEXT PRIMARY KEY,at TEXT NOT NULL,state INTEGER NOT NULL,day TEXT NOT NULL DEFAULT '',start TEXT NOT NULL DEFAULT '',alarm TEXT NOT NULL DEFAULT '')
/*mobileInitMute*/CREATE TABLE IF NOT EXISTS mobile_silent(id TEXT PRIMARY KEY)
/*mobileInitRemove*/CREATE TRIGGER IF NOT EXISTS remove_notice AFTER DELETE ON entries BEGIN DELETE FROM mobile_notices WHERE id=old.id; DELETE FROM mobile_silent WHERE id=old.id; END
/*mobileInitEdit*/CREATE TRIGGER IF NOT EXISTS revise_notice AFTER INSERT ON entries BEGIN DELETE FROM mobile_notices WHERE id=new.id AND (new.done=1 OR day<>new.day OR start<>new.start OR alarm<>new.alarm); END
/*mobileInitDone*/CREATE TRIGGER IF NOT EXISTS finish_notice AFTER UPDATE OF done ON entries WHEN new.done=1 BEGIN DELETE FROM mobile_notices WHERE id=new.id; END
/*mobileInitFuture*/CREATE VIEW IF NOT EXISTS mobile_future AS SELECT e.id,e.alarm AS at FROM entries e WHERE done=0 AND alarm<>'' AND NOT EXISTS(SELECT 1 FROM mobile_notices n WHERE n.id=e.id) AND ((SELECT primaryAlarm FROM sync_state)=1 OR id IN (SELECT id FROM entry_privacy)) UNION ALL SELECT id,at FROM mobile_notices WHERE state=0
/*mobileNext*/SELECT min(at) FROM mobile_future
/*mobileArrive*/INSERT OR IGNORE INTO mobile_notices SELECT e.id,e.alarm,1,e.day,e.start,e.alarm FROM entries e JOIN mobile_future f ON f.id=e.id WHERE f.at<=?
/*mobileWake*/UPDATE mobile_notices SET state=1 WHERE state=0 AND at<=?
/*mobilePending*/SELECT count(*) FROM mobile_notices WHERE state=1 AND id NOT IN (SELECT id FROM mobile_silent)
/*mobileQuietItems*/UPDATE mobile_notices SET state=4 WHERE state=1 AND id IN (SELECT id FROM mobile_silent)
/*mobileRemoveGroup*/DELETE FROM mobile_notices WHERE id LIKE 'fleet:%'
/*mobileSent*/UPDATE mobile_notices SET state=2 WHERE state=1
/*mobileBadge*/SELECT count(*) FROM mobile_notices WHERE state IN (1,2,4)
/*mobileList*/SELECT a.id,a.at,e.kind,e.title,s.id IS NOT NULL,p.flags FROM (SELECT id,at,0 AS future FROM mobile_notices WHERE state IN (1,2,4) UNION ALL SELECT id,at,1 FROM mobile_future) a LEFT JOIN entries e ON e.id=a.id LEFT JOIN mobile_silent s ON s.id=a.id LEFT JOIN entry_privacy p ON p.id=a.id WHERE future=CAST(?1 AS INTEGER) ORDER BY CASE WHEN future=0 THEN a.at END DESC,a.at,a.id LIMIT 41 OFFSET ?2
/*mobileSnooze*/UPDATE mobile_notices SET state=0,at=? WHERE id=? AND state IN (1,2,4)
/*mobileDismiss*/UPDATE mobile_notices SET state=3 WHERE id=?
/*mobileComplete*/UPDATE entries SET done=1 WHERE id=? AND kind=3 AND done=0
/*mobileQuietDevices*/UPDATE mobile_notices SET state=4 WHERE state=1 AND (id LIKE 'fleet:%' OR id='charge')
/*mobileMute*/INSERT OR IGNORE INTO mobile_silent VALUES(?)
/*mobileUnmute*/DELETE FROM mobile_silent WHERE id=?
/*mobileExtra*/INSERT OR REPLACE INTO mobile_notices(id,at,state,day) VALUES(?,?,?,?)
/*mobileExtraDay*/SELECT day FROM mobile_notices WHERE id=?
/*mobileRemove*/DELETE FROM mobile_notices WHERE id=?
/*mobileSecondary*/DELETE FROM mobile_notices WHERE id IN (SELECT id FROM readable_entries) AND state IN (0,1,2,4)
/*mobileClear*/UPDATE mobile_notices SET state=3 WHERE state IN (1,2,4)
/*mobileVisible*/SELECT count(*) FROM mobile_notices WHERE state=2 AND id NOT IN (SELECT id FROM mobile_silent)
-- Android local files. Content is chunked so SQLite never has to fit a large file into one CursorWindow.
/*mobileInitAssets*/CREATE TABLE IF NOT EXISTS mobile_assets(id TEXT PRIMARY KEY,owner TEXT NOT NULL,label TEXT NOT NULL,mime TEXT NOT NULL,size INTEGER NOT NULL,digest TEXT NOT NULL,linked INTEGER NOT NULL DEFAULT 1)
/*mobileInitAssetIndex*/CREATE INDEX IF NOT EXISTS mobile_asset_owner ON mobile_assets(owner,linked)
/*mobileInitParts*/CREATE TABLE IF NOT EXISTS mobile_parts(file TEXT NOT NULL,seq INTEGER NOT NULL,data BLOB NOT NULL,PRIMARY KEY(file,seq))
/*mobileInitFileRemove*/CREATE TRIGGER IF NOT EXISTS remove_parts AFTER DELETE ON mobile_assets BEGIN DELETE FROM mobile_parts WHERE file=old.id; UPDATE mobile_revision SET revision=revision+1; END
/*mobileInitFileInsert*/CREATE TRIGGER IF NOT EXISTS add_file AFTER INSERT ON mobile_assets BEGIN UPDATE mobile_revision SET revision=revision+1; END
/*mobileInitFileEdit*/CREATE TRIGGER IF NOT EXISTS reassign_file AFTER UPDATE ON mobile_assets BEGIN UPDATE mobile_revision SET revision=revision+1; END
/*mobileInitFileDetach*/CREATE TRIGGER IF NOT EXISTS unbind_file AFTER INSERT ON recycle WHEN new.reason IN ('deleted','conflict') BEGIN UPDATE mobile_assets SET linked=-new.ticket WHERE owner=new.id AND linked=1; END
/*mobileAddFile*/INSERT INTO mobile_assets(id,owner,label,mime,size,digest) VALUES(?,?,?,?,?,?)
/*mobileAddPart*/INSERT INTO mobile_parts VALUES(?,?,?)
/*mobileInitFileKind*/CREATE TRIGGER IF NOT EXISTS check_file_type AFTER INSERT ON entries WHEN EXISTS(SELECT 1 FROM mobile_assets f WHERE f.owner=new.id AND f.linked=1) AND NOT EXISTS(SELECT 1 FROM studio_cards WHERE id=new.id) BEGIN UPDATE mobile_assets SET linked=0 WHERE owner=new.id AND linked=1; END
/*mobileFileParts*/SELECT data FROM mobile_parts WHERE file=? ORDER BY seq
/*mobileFiles*/SELECT id,label,mime,size,digest,owner,linked FROM mobile_assets WHERE owner=? AND linked=1 ORDER BY rowid
/*mobileFile*/SELECT id,label,mime,size,digest,owner,linked FROM mobile_assets WHERE id=?
/*mobileFileCount*/SELECT count(*) FROM mobile_assets WHERE owner=? AND linked=1
/*mobileStorage*/SELECT count(*),coalesce(sum(CASE WHEN mime LIKE 'image/%' THEN size ELSE 0 END),0),coalesce(sum(CASE WHEN mime NOT LIKE 'image/%' THEN size ELSE 0 END),0),coalesce(sum(linked<>1),0) FROM mobile_assets
/*mobileFileList*/SELECT f.id,f.label,f.mime,f.size,f.digest,f.owner,f.linked,e.title FROM mobile_assets f LEFT JOIN entries e ON e.id=f.owner AND f.linked=1 WHERE (?1='' OR f.owner=?1 AND f.linked=1) AND (?2='all' OR ?2='detached' AND f.linked<>1 OR ?2='images' AND f.mime LIKE 'image/%' OR ?2='other' AND f.mime NOT LIKE 'image/%') ORDER BY f.rowid DESC LIMIT 31 OFFSET ?3
/*mobileFileCycle*/WITH RECURSIVE edges(a,b) AS (SELECT source,id FROM mobile_links UNION SELECT source,id FROM android_details WHERE source<>'' UNION SELECT parent,id FROM entries WHERE parent<>''), paths(id) AS (SELECT ?1 UNION SELECT b FROM edges JOIN paths ON edges.a=paths.id) SELECT 1 FROM paths WHERE id=?2 LIMIT 1
/*mobileFileTargets*/SELECT id,kind,title,day FROM studio_cards WHERE (?1='' OR instr(lower(title),lower(?1))>0) ORDER BY seq DESC LIMIT 31 OFFSET ?2
/*mobileUnlink*/UPDATE mobile_assets SET linked=0 WHERE id=?
/*mobileDetachMissing*/UPDATE mobile_assets SET linked=0 WHERE linked=1 AND NOT EXISTS(SELECT 1 FROM saved_owners o JOIN entries e ON e.id=o.id WHERE o.id=mobile_assets.owner AND e.title=o.title AND e.body=o.body AND e.kind=o.kind)
/*mobileReattach*/UPDATE mobile_assets SET owner=?,linked=1 WHERE id=? AND linked<>1
/*mobileRecoverFiles*/UPDATE mobile_assets SET owner=?1,linked=1 WHERE owner=?2 AND linked=-?3
/*mobileRemoveFile*/DELETE FROM mobile_assets WHERE id=?
-- Ordinary exchange is separate from ED1 restore. No memory or technical rows enter this view.
/*mobileInitRecordLookup*/CREATE INDEX IF NOT EXISTS mobile_record_lookup ON entries(kind,day,lower(trim(title)))
/*mobileInitEditDetails*/CREATE TRIGGER IF NOT EXISTS record_details_update AFTER INSERT ON android_details BEGIN UPDATE mobile_revision SET revision=revision+1; END
/*mobileInitProtectRevision*/CREATE TRIGGER IF NOT EXISTS record_permissions_update AFTER INSERT ON entry_privacy BEGIN UPDATE mobile_revision SET revision=revision+1; END
/*mobileInitRevealRevision*/CREATE TRIGGER IF NOT EXISTS record_permissions_remove AFTER DELETE ON entry_privacy BEGIN UPDATE mobile_revision SET revision=revision+1; END
/*mobileInitUndo*/CREATE TABLE IF NOT EXISTS mobile_import_receipt(id TEXT PRIMARY KEY,hash TEXT NOT NULL,stamp TEXT NOT NULL)
/*mobileImportReceipt*/SELECT count(*),max(stamp) FROM mobile_import_receipt
/*mobileImported*/SELECT r.id,r.hash,r.stamp FROM mobile_import_receipt r LEFT JOIN entries e ON r.id=e.id ORDER BY CASE e.kind WHEN 3 THEN 0 WHEN 5 THEN 1 ELSE 2 END
/*mobileRememberImport*/INSERT INTO mobile_import_receipt VALUES(?,?,?)
/*mobileForgetImport*/DELETE FROM mobile_import_receipt
/*mobileNewDescendants*/SELECT 1 FROM entries WHERE parent=?1 AND id NOT IN (SELECT id FROM mobile_import_receipt) UNION ALL SELECT 1 FROM mobile_links WHERE source=?1 AND id NOT IN (SELECT id FROM mobile_import_receipt) UNION ALL SELECT 1 FROM android_details WHERE source=?1 AND id NOT IN (SELECT id FROM mobile_import_receipt) LIMIT 1
/*mobileAllowedEntry*/SELECT 1 FROM readable_cards WHERE id=?
/*mobilePlainEntry*/SELECT 1 FROM studio_cards WHERE id=?
/*mobileCandidates*/SELECT e.id,e.kind,e.day,p.flags,(SELECT count(*) FROM mobile_assets f WHERE f.owner=e.id AND f.linked=1) FROM studio_cards e LEFT JOIN entry_privacy p ON p.id=e.id ORDER BY CASE e.kind WHEN 4 THEN 0 WHEN 5 THEN 1 ELSE 2 END,e.seq
/*mobileCompare*/SELECT e.id,p.flags FROM entries e JOIN studio_cards c ON c.id=e.id LEFT JOIN entry_privacy p ON p.id=e.id WHERE e.kind=? AND e.day=? AND lower(trim(e.title))=lower(trim(?)) LIMIT 101
/*mobileInsertOnly*/INSERT INTO entries VALUES(?,?,?,?,?,?,?,?,?,?)
-- Android task planning stays out of ED1, model prompts and public device feeds.
/*mobileInitPlans*/CREATE TABLE IF NOT EXISTS mobile_plans(task TEXT PRIMARY KEY,priority INTEGER NOT NULL CHECK(priority BETWEEN 0 AND 3),waiting INTEGER NOT NULL CHECK(waiting IN (0,1)),follow TEXT NOT NULL,estimate INTEGER NOT NULL CHECK(estimate BETWEEN 0 AND 1440))
/*mobileInitSteps*/CREATE TABLE IF NOT EXISTS mobile_steps(task TEXT NOT NULL,seq INTEGER NOT NULL,title TEXT NOT NULL,done INTEGER NOT NULL CHECK(done IN(0,1)),PRIMARY KEY(task,seq))
/*mobileInitDeps*/CREATE TABLE IF NOT EXISTS mobile_dependencies(task TEXT NOT NULL,needs TEXT NOT NULL,PRIMARY KEY(task,needs),CHECK(task<>needs))
/*mobileInitNeeds*/CREATE INDEX IF NOT EXISTS mobile_required ON mobile_dependencies(needs,task)
/*mobileInitWork*/CREATE TABLE IF NOT EXISTS mobile_work(session TEXT PRIMARY KEY,task TEXT NOT NULL,spent INTEGER NOT NULL CHECK(spent>=0),finished INTEGER NOT NULL)
/*mobileInitWorkIndex*/CREATE INDEX IF NOT EXISTS mobile_work_by_task ON mobile_work(task,finished)
/*mobileInitPlanBin*/CREATE TRIGGER IF NOT EXISTS store_plan_version AFTER INSERT ON recycle WHEN new.kind=3 AND new.reason IN ('deleted','conflict','task-details') BEGIN UPDATE mobile_plans SET task='bin:'||new.ticket WHERE task=new.id; UPDATE mobile_steps SET task='bin:'||new.ticket WHERE task=new.id; UPDATE mobile_dependencies SET task='bin:'||new.ticket WHERE task=new.id; UPDATE mobile_dependencies SET needs='bin:'||new.ticket WHERE needs=new.id; UPDATE mobile_work SET task='bin:'||new.ticket WHERE task=new.id; END
/*mobileInitPlanPurge*/CREATE TRIGGER IF NOT EXISTS purge_plan_version AFTER DELETE ON recycle WHEN old.kind=3 BEGIN DELETE FROM mobile_plans WHERE task='bin:'||old.ticket; DELETE FROM mobile_steps WHERE task='bin:'||old.ticket; DELETE FROM mobile_dependencies WHERE task='bin:'||old.ticket; DELETE FROM mobile_work WHERE task='bin:'||old.ticket; END
/*mobilePlan*/SELECT priority,waiting,follow,estimate FROM mobile_plans WHERE task=?
/*mobileSetPlan*/INSERT OR REPLACE INTO mobile_plans(task,priority,waiting,follow,estimate) VALUES(?,?,?,?,?)
/*mobileClearPlan*/DELETE FROM mobile_plans WHERE task=?
/*mobileSteps*/SELECT title,done FROM mobile_steps WHERE task=? ORDER BY seq
/*mobileAddStep*/INSERT INTO mobile_steps VALUES(?,?,?,?)
/*mobileClearSteps*/DELETE FROM mobile_steps WHERE task=?
/*mobileRequirements*/SELECT d.needs,e.title,e.done FROM mobile_dependencies d LEFT JOIN entries e ON e.id=d.needs AND e.kind=3 WHERE d.task=? ORDER BY d.rowid
/*mobileNextTasks*/SELECT e.id,e.title,e.done FROM mobile_dependencies d JOIN entries e ON d.task=e.id AND e.kind=3 WHERE d.needs=? ORDER BY e.done,e.rowid DESC LIMIT 41
/*mobileNeed*/INSERT INTO mobile_dependencies VALUES(?,?)
/*mobileClearNeeds*/DELETE FROM mobile_dependencies WHERE task=?
/*mobileWouldCycle*/WITH RECURSIVE path(id) AS (SELECT ?1 UNION SELECT needs FROM mobile_dependencies d JOIN path p ON p.id=d.task) SELECT 1 FROM path WHERE id=?2 LIMIT 1
/*mobileEligibleTask*/SELECT id,title,day,done FROM entries WHERE kind=3 AND id<>?1 AND (?2='' OR instr(lower(title),lower(?2))>0) ORDER BY done,day='',day,rowid DESC LIMIT 31 OFFSET ?3
/*mobileHasTaskPlan*/SELECT 1 FROM mobile_plans WHERE task=?1 UNION ALL SELECT 1 FROM mobile_steps WHERE task=?1 UNION ALL SELECT 1 FROM mobile_dependencies WHERE task=?1 OR needs=?1 UNION ALL SELECT 1 FROM mobile_work WHERE task=?1 LIMIT 1
/*mobileHasTask*/SELECT 1 FROM entries WHERE id=? AND kind=3
/*mobilePlanRestore*/UPDATE mobile_plans SET task=? WHERE task=?
/*mobileStepsRestore*/UPDATE mobile_steps SET task=? WHERE task=?
/*mobileNeedsRestore*/UPDATE mobile_dependencies SET task=? WHERE task=?
/*mobileNextRestore*/UPDATE mobile_dependencies SET needs=? WHERE needs=?
/*mobileWorkRestore*/UPDATE mobile_work SET task=? WHERE task=?
/*mobileAddWork*/INSERT OR IGNORE INTO mobile_work(session,task,spent,finished) VALUES(?,?,?,?)
/*mobileTotalWork*/SELECT coalesce(sum(spent),0) FROM mobile_work WHERE task=?
/*mobileTouch*/UPDATE mobile_revision SET revision=revision+1 WHERE slot=1
/*mobileInitTaskSummary*/CREATE VIEW IF NOT EXISTS mobile_task_summary AS SELECT e.id,coalesce(p.priority,0) AS priority,coalesce(p.waiting,0) AS waiting,coalesce(p.follow,'') AS follow,coalesce(p.estimate,0) AS estimate,coalesce(d.due,'') AS due,(SELECT count(*) FROM mobile_steps s WHERE s.task=e.id) AS steps,(SELECT count(*) FROM mobile_steps s WHERE s.task=e.id AND s.done=1) AS completed,(SELECT count(*) FROM mobile_dependencies r WHERE r.task=e.id AND NOT EXISTS(SELECT 1 FROM entries n WHERE n.id=r.needs AND n.kind=3 AND n.done=1)) AS blockers FROM entries e LEFT JOIN mobile_plans p ON p.task=e.id LEFT JOIN android_details d ON d.id=e.id WHERE e.kind=3
/*mobileTaskSummary*/SELECT priority,waiting,follow,estimate,due,steps,completed,blockers FROM mobile_task_summary WHERE id=?
/*mobileTaskPage*/SELECT c.* FROM studio_cards c JOIN mobile_task_summary t ON t.id=c.id WHERE c.kind=3 AND CASE ?1 WHEN 'today' THEN c.done=0 AND (c.day=?2 OR t.due=?2 OR t.waiting=1 AND t.follow<>'' AND t.follow<=?2) WHEN 'upcoming' THEN c.day>?2 AND c.done=0 WHEN 'unscheduled' THEN c.day='' AND c.done=0 WHEN 'late' THEN c.done=0 AND coalesce(nullif(t.due,''),nullif(c.day,''))<?2 WHEN 'done' THEN c.done=1 WHEN 'high' THEN c.done=0 AND t.priority=3 WHEN 'ready' THEN c.done=0 AND t.waiting=0 AND t.blockers=0 WHEN 'waiting' THEN c.done=0 AND t.waiting=1 WHEN 'blocked' THEN c.done=0 AND t.blockers>0 WHEN 'follow' THEN c.done=0 AND t.waiting=1 AND t.follow<>'' AND t.follow<=?2 ELSE 1 END ORDER BY c.done,CASE WHEN t.waiting=1 AND t.follow<>'' AND t.follow<=?2 THEN 0 WHEN t.waiting=1 OR t.blockers>0 THEN 2 ELSE 1 END,t.priority DESC,coalesce(nullif(t.due,''),nullif(c.day,'')) IS NULL,coalesce(nullif(t.due,''),nullif(c.day,'')),c.start='',c.start,c.seq DESC LIMIT 41 OFFSET ?3
/*mobileCalendar*/SELECT DISTINCT day FROM studio_cards WHERE day BETWEEN ?1 AND ?2 AND (?3='1' OR kind>=3) UNION SELECT t.follow FROM mobile_task_summary t JOIN entries e ON e.id=t.id WHERE e.done=0 AND t.waiting=1 AND t.follow BETWEEN ?1 AND ?2 UNION SELECT t.due FROM mobile_task_summary t JOIN entries e ON e.id=t.id WHERE e.done=0 AND t.due BETWEEN ?1 AND ?2
/*mobileAgenda*/SELECT c.* FROM studio_cards c LEFT JOIN mobile_task_summary t ON c.id=t.id WHERE (?4='1' OR c.kind>=3) AND (c.day=?1 OR (c.kind=3 AND c.done=0 AND (t.due=?1 OR t.waiting=1 AND t.follow=?1 OR ?1=?2 AND (c.day<?1 OR (t.due<>'' AND t.due<?1) OR (t.waiting=1 AND t.follow<>'' AND t.follow<?1))))) ORDER BY c.done,CASE WHEN t.waiting=1 AND t.follow<>'' AND t.follow<=?1 THEN 0 WHEN t.due<>'' AND t.due<=?1 THEN 1 WHEN c.start<>'' THEN 2 WHEN c.kind=3 AND c.day='' THEN 5 WHEN c.kind=3 THEN 3 ELSE 4 END,c.start,t.priority DESC,c.seq DESC LIMIT 41 OFFSET ?3
/*mobileTaskTotals*/SELECT count(*),coalesce(sum(e.done),0) FROM entries e JOIN mobile_task_summary t ON e.id=t.id WHERE e.day=?1 OR (e.done=0 AND (t.due=?1 OR t.waiting=1 AND t.follow=?1 OR ?1=?2 AND (e.day<?1 OR (t.due<>'' AND t.due<?1) OR (t.waiting=1 AND t.follow<>'' AND t.follow<?1))))
/*mobileNextTask*/SELECT e.id,e.title,e.day,e.start,t.waiting,t.follow,t.priority,t.due FROM entries e JOIN mobile_task_summary t ON t.id=e.id WHERE e.done=0 AND (t.waiting=1 AND t.follow<>'' AND (t.follow=?1 OR ?1=?2 AND t.follow<?1) OR (t.waiting=0 AND t.blockers=0 AND (e.day=?1 OR t.due=?1 OR ?1=?2 AND (e.day<?1 OR (t.due<>'' AND t.due<?1))))) ORDER BY t.waiting DESC,e.day='' AND t.due='',t.priority DESC,coalesce(nullif(t.due,''),nullif(e.day,'')),e.start='',e.start,e.rowid DESC LIMIT 1
/*mobileMilestones*/SELECT m.id,m.title,g.title FROM entries m JOIN entries g ON g.id=m.parent AND g.kind=4 WHERE m.kind=5 ORDER BY g.title,m.title,m.id
/*mobileKeepTask*/INSERT INTO recycle(reason,id,kind,title,body,day,start,end,parent,done,alarm) SELECT 'task-details',e.* FROM entries e WHERE e.id=? AND e.kind IN(3,6)
/*mobilePlanVersion*/SELECT id FROM entries e WHERE kind=3 AND (EXISTS(SELECT 1 FROM mobile_plans p WHERE p.task=e.id) OR EXISTS(SELECT 1 FROM mobile_steps s WHERE s.task=e.id) OR EXISTS(SELECT 1 FROM mobile_dependencies d WHERE d.task=e.id OR d.needs=e.id) OR EXISTS(SELECT 1 FROM mobile_work w WHERE w.task=e.id))
/*mobileTaskNotice*/SELECT id,at,state,day,start,alarm FROM mobile_notices WHERE id=?
/*mobileRestoreNotice*/INSERT OR REPLACE INTO mobile_notices(id,at,state,day,start,alarm) VALUES(?,?,?,?,?,?)
/*mobileClearDetail*/DELETE FROM android_details WHERE id=?
-- Android calendar. Keep the same IDs as the editor and Today. Deadlines do not reserve a time interval.
/*mobilePlanMarks*/SELECT date,kind,count(*) FROM (SELECT day AS date,kind FROM entries WHERE kind IN(3,6) AND day BETWEEN ?1 AND ?2 UNION ALL SELECT t.due,7 FROM mobile_task_summary t JOIN entries e ON e.id=t.id WHERE e.done=0 AND t.due BETWEEN ?1 AND ?2 AND e.day<>t.due UNION ALL SELECT t.follow,8 FROM mobile_task_summary t JOIN entries e ON e.id=t.id WHERE e.done=0 AND t.waiting=1 AND t.follow BETWEEN ?1 AND ?2 AND e.day<>t.follow AND t.follow<>t.due) GROUP BY date,kind ORDER BY date
/*mobileDayEntries*/SELECT e.*,coalesce(p.due,''),coalesce(p.waiting,0),coalesce(p.follow,''),coalesce(p.estimate,0),coalesce((SELECT sum(w.spent) FROM mobile_work w WHERE w.task=e.id),0),coalesce(p.blockers,0),coalesce(p.priority,0) FROM entries e LEFT JOIN mobile_task_summary p ON e.id=p.id WHERE e.kind IN (3,6) AND (e.day=?1 OR e.done=0 AND (p.due=?1 OR p.waiting=1 AND p.follow=?1)) ORDER BY e.done,CASE WHEN e.day=?1 AND e.start<>'' THEN 0 ELSE 1 END,e.start,e.end,p.priority DESC,e.rowid
/*mobileConflicts*/SELECT id,start,end,title FROM entries WHERE id<>?1 AND day=?2 AND kind IN (3,6) AND done=0 AND start<>'' AND end<>'' AND start<?4 AND end>?3 ORDER BY start,end
/*mobileUnscheduled*/SELECT e.id,e.title,s.estimate,s.due FROM entries e JOIN mobile_task_summary s ON s.id=e.id WHERE e.kind=3 AND e.done=0 AND e.day='' AND s.waiting=0 AND s.blockers=0 ORDER BY s.priority DESC,s.due='',s.due,e.rowid DESC LIMIT 31 OFFSET ?
-- Finite repeat groups link normal task/event rows. Only the links are Android-specific.
/*mobileInitSeries*/CREATE TABLE IF NOT EXISTS mobile_series(id TEXT PRIMARY KEY,group_id TEXT NOT NULL,pos INTEGER NOT NULL,rule INTEGER NOT NULL CHECK(rule BETWEEN 0 AND 3),UNIQUE(group_id,pos))
/*mobileInitSeriesBin*/CREATE TRIGGER IF NOT EXISTS store_series_version AFTER INSERT ON recycle WHEN new.reason IN ('deleted','conflict','task-details') BEGIN UPDATE mobile_series SET id='bin:'||new.ticket WHERE id=new.id; END
/*mobileInitSeriesPurge*/CREATE TRIGGER IF NOT EXISTS purge_series_version AFTER DELETE ON recycle BEGIN DELETE FROM mobile_series WHERE id='bin:'||old.ticket; END
/*mobileSeriesRestore*/UPDATE mobile_series SET id=? WHERE id=?
/*mobileSeries*/SELECT group_id,pos,rule FROM mobile_series WHERE id=?
/*mobileAddMember*/INSERT INTO mobile_series VALUES(?,?,?,?)
/*mobileEndSeries*/DELETE FROM mobile_series WHERE group_id=?
/*mobileMembers*/SELECT e.* FROM mobile_series s JOIN entries e ON s.id=e.id WHERE s.group_id=?1 AND s.pos>=CAST(?2 AS INTEGER) AND e.kind IN(3,6) AND e.day<>'' ORDER BY s.pos
/*mobileSkip*/UPDATE recycle SET reason='skipped' WHERE ticket=(SELECT max(ticket) FROM recycle WHERE id=?) AND reason='deleted'
/*mobileInitBinDetail*/CREATE TABLE IF NOT EXISTS mobile_bin_detail(ticket INTEGER PRIMARY KEY,source TEXT,pos INTEGER,due TEXT,pinned INTEGER,mood TEXT)
/*mobileInitKeepDetail*/CREATE TRIGGER IF NOT EXISTS save_bin_detail AFTER INSERT ON recycle BEGIN INSERT INTO mobile_bin_detail SELECT new.ticket,d.source,d.pos,d.due,d.pinned,d.mood FROM (SELECT new.id AS original) r LEFT JOIN android_details d ON d.id=r.original; END
/*mobileInitPurgeDetail*/CREATE TRIGGER IF NOT EXISTS purge_bin_detail AFTER DELETE ON recycle BEGIN DELETE FROM mobile_bin_detail WHERE ticket=old.ticket; END
/*mobileRecoverDetail*/SELECT source,pos,due,pinned,mood FROM mobile_bin_detail WHERE ticket=?
/*mobileLeaveSeries*/DELETE FROM mobile_series WHERE id=?
-- Tags and personal writing templates are private Android data.
/*mobileInitTags*/CREATE TABLE IF NOT EXISTS mobile_tags(owner TEXT NOT NULL,tag TEXT NOT NULL COLLATE NOCASE,PRIMARY KEY(owner,tag))
/*mobileInitTagIndex*/CREATE INDEX IF NOT EXISTS mobile_tag_filter ON mobile_tags(tag,owner)
/*mobileInitTagBin*/CREATE TRIGGER IF NOT EXISTS store_tag_version AFTER INSERT ON recycle WHEN new.reason IN ('deleted','conflict','task-details') BEGIN UPDATE mobile_tags SET owner='bin:'||new.ticket WHERE owner=new.id; END
/*mobileInitTagPurge*/CREATE TRIGGER IF NOT EXISTS purge_tag_version AFTER DELETE ON recycle BEGIN DELETE FROM mobile_tags WHERE owner='bin:'||old.ticket; END
/*mobileTags*/SELECT tag FROM mobile_tags WHERE owner=? ORDER BY rowid
/*mobileTagsRestore*/UPDATE mobile_tags SET owner=? WHERE owner=?
/*mobileTagDelete*/DELETE FROM mobile_tags WHERE owner=?
/*mobileTagAdd*/INSERT INTO mobile_tags(owner,tag) VALUES(?,?)
/*mobileAllTags*/SELECT t.tag,count(*) FROM mobile_tags t JOIN studio_cards c ON c.id=t.owner AND c.kind<3 GROUP BY t.tag ORDER BY count(*) DESC,t.tag LIMIT 120
/*mobileNotePage*/SELECT c.* FROM studio_cards c LEFT JOIN android_details d ON c.id=d.id WHERE c.kind=?1 AND (?2='all' OR (?2='pinned' AND d.pinned=1) OR (?2='mood' AND d.mood<>'') OR (?2='tag' AND EXISTS(SELECT 1 FROM mobile_tags t WHERE t.owner=c.id AND t.tag=?4))) ORDER BY coalesce(d.pinned,0) DESC,c.seq DESC LIMIT 41 OFFSET ?3
/*mobileNoteSearch*/SELECT c.id,c.kind,c.title,e.body,c.day,c.start FROM studio_cards c JOIN entries e ON e.id=c.id WHERE (?2='-1' OR c.kind=CAST(?2 AS INTEGER)) AND (?3='' OR c.day BETWEEN ?3 AND ?4) AND (?1='' OR instr(lower(c.title),lower(?1))>0 OR instr(lower(e.body),lower(?1))>0 OR c.kind<3 AND EXISTS (SELECT 1 FROM mobile_tags t WHERE t.owner=c.id AND instr('#'||lower(t.tag),lower(?1))>0)) ORDER BY c.seq DESC LIMIT ?5
/*mobileInitTemplates*/CREATE TABLE IF NOT EXISTS mobile_templates(id TEXT PRIMARY KEY,title TEXT NOT NULL,body TEXT NOT NULL)
/*mobileTemplates*/SELECT id,title FROM mobile_templates ORDER BY rowid DESC
/*mobileTemplate*/SELECT title,body FROM mobile_templates WHERE id=?
/*mobileSetTemplate*/INSERT OR REPLACE INTO mobile_templates VALUES(?,?,?)
/*mobileRemoveTemplate*/DELETE FROM mobile_templates WHERE id=?
/*mobileInitMoods*/CREATE TABLE IF NOT EXISTS mobile_moods(day TEXT PRIMARY KEY,score INTEGER NOT NULL CHECK(score BETWEEN 1 AND 5),reasons TEXT NOT NULL,note TEXT NOT NULL,entry TEXT NOT NULL DEFAULT '')
/*mobileInitMoodLink*/CREATE INDEX IF NOT EXISTS mobile_mood_link ON mobile_moods(entry)
/*mobileMood*/SELECT score,reasons,note,entry FROM mobile_moods WHERE day=?
/*mobileMoodDays*/SELECT day,score,reasons FROM mobile_moods WHERE day BETWEEN ? AND ? ORDER BY day
/*mobileMoodLetters*/SELECT e.id,e.title,coalesce(d.mood,'') FROM entries e LEFT JOIN android_details d ON d.id=e.id WHERE e.kind=1 AND e.day=? ORDER BY e.rowid DESC LIMIT 31 OFFSET ?
/*mobileMoodSave*/INSERT OR REPLACE INTO mobile_moods(day,score,reasons,note,entry) VALUES(?,?,?,?,?)
/*mobileMoodDelete*/DELETE FROM mobile_moods WHERE day=?
/*mobileMoodRestore*/UPDATE mobile_moods SET entry=? WHERE entry=?
/*mobileInitReviews*/CREATE TABLE IF NOT EXISTS mobile_reviews(grain TEXT NOT NULL,day TEXT NOT NULL,body TEXT NOT NULL,finished INTEGER NOT NULL CHECK(finished IN (0,1)),PRIMARY KEY(grain,day))
/*mobileReview*/SELECT body,finished FROM mobile_reviews WHERE grain=? AND day=?
/*mobileReviewSave*/INSERT OR REPLACE INTO mobile_reviews(grain,day,body,finished) VALUES(?,?,?,?)
/*mobileReviewDelete*/DELETE FROM mobile_reviews WHERE grain=? AND day=?
/*mobileReviewIndex*/SELECT grain,day,substr(body,1,74),finished FROM mobile_reviews WHERE (?1='all' OR finished=0) ORDER BY day DESC,grain LIMIT 31 OFFSET ?2
/*mobileInitMoments*/CREATE TABLE IF NOT EXISTS mobile_moments(id TEXT PRIMARY KEY,achieved TEXT NOT NULL DEFAULT '',hidden INTEGER NOT NULL DEFAULT 0 CHECK(hidden IN (0,1)))
/*mobileInitMemoryDays*/CREATE TABLE IF NOT EXISTS mobile_memory_days(role TEXT NOT NULL,id TEXT NOT NULL,day TEXT NOT NULL,hidden INTEGER NOT NULL DEFAULT 0 CHECK(hidden IN (0,1)),PRIMARY KEY(role,id))
/*mobileInitMoodBin*/CREATE TRIGGER IF NOT EXISTS store_review_version AFTER INSERT ON recycle WHEN new.reason IN ('deleted','conflict','task-details') BEGIN UPDATE mobile_moods SET entry='bin:'||new.ticket WHERE entry=new.id; UPDATE mobile_moments SET id='bin:'||new.ticket WHERE id=new.id; UPDATE mobile_memory_days SET id='bin:'||new.ticket WHERE id=new.id AND role='00000000000000000000000000000000'; END
/*mobileInitMoodPurge*/CREATE TRIGGER IF NOT EXISTS purge_review_version AFTER DELETE ON recycle BEGIN UPDATE mobile_moods SET entry='' WHERE entry='bin:'||old.ticket; DELETE FROM mobile_moments WHERE id='bin:'||old.ticket; DELETE FROM mobile_memory_days WHERE id='bin:'||old.ticket AND role='00000000000000000000000000000000'; END
/*mobileReviewRestore*/UPDATE mobile_moments SET id=? WHERE id=?
/*mobileMemoryRestore*/UPDATE mobile_memory_days SET id=? WHERE id=? AND role='00000000000000000000000000000000'
/*mobileHasNoteInfo*/SELECT 1 FROM mobile_tags WHERE owner=?1 UNION ALL SELECT 1 FROM mobile_moods WHERE entry=?1 UNION ALL SELECT 1 FROM mobile_moments WHERE id=?1 UNION ALL SELECT 1 FROM mobile_archived_goals WHERE id=?1 LIMIT 1
/*mobileReviewVersion*/SELECT entry FROM mobile_moods WHERE entry<>'' UNION SELECT id FROM mobile_moments UNION SELECT id FROM mobile_memory_days WHERE role='00000000000000000000000000000000'
/*mobileMoment*/SELECT achieved,hidden FROM mobile_moments WHERE id=?
/*mobileMomentSave*/INSERT OR REPLACE INTO mobile_moments(id,achieved,hidden) VALUES(?,?,?)
/*mobileMomentClear*/DELETE FROM mobile_moments WHERE id=?
/*mobileMemoryDays*/SELECT id,day,hidden FROM mobile_memory_days WHERE role=?
/*mobileMemoryDate*/INSERT OR REPLACE INTO mobile_memory_days(role,id,day,hidden) VALUES(?,?,?,?)
/*mobileMemoryUnmark*/DELETE FROM mobile_memory_days WHERE role=? AND id=?
/*mobileReviewGoals*/SELECT c.id,c.title,c.total,c.finished,coalesce(m.achieved,''),coalesce(a.day,'') FROM studio_cards c LEFT JOIN mobile_moments m ON m.id=c.id LEFT JOIN mobile_archived_goals a ON a.id=c.id WHERE c.kind=4 AND ((?1='1' AND a.id IS NOT NULL) OR (?1='0' AND a.id IS NULL)) ORDER BY c.seq DESC LIMIT 31 OFFSET ?2
/*mobileReviewGoal*/SELECT total,finished FROM studio_cards WHERE id=? AND kind=4
/*mobileReviewGoalOf*/SELECT CASE WHEN p.kind=4 THEN p.id ELSE p.parent END FROM entries e JOIN entries p ON p.id=e.parent WHERE e.id=? AND e.kind=3 AND p.kind IN(4,5)
/*mobileReviewDays*/SELECT * FROM (SELECT coalesce(nullif(m.achieved,''),c.day) AS d,c.kind AS k,c.id AS id,c.title AS title,c.brief AS brief,c.done AS done,c.total AS total,c.finished AS finished,c.start AS clock FROM studio_cards c LEFT JOIN mobile_moments m ON c.kind=4 AND m.id=c.id WHERE coalesce(nullif(m.achieved,''),c.day) BETWEEN ?1 AND ?2 UNION ALL SELECT DISTINCT e.day,7,h.id,h.title,'',1,0,0,'' FROM entries e JOIN entries h ON h.id=substr(e.body,13) WHERE e.kind=2 AND length(e.body)=44 AND substr(e.body,1,12)='#ED10:check:' AND h.kind=2 AND h.body IN ('#ED10:habit','#ED10:archive') AND e.day BETWEEN ?1 AND ?2 UNION ALL SELECT s.day,7,h.id,h.title,'',0,0,0,'' FROM mobile_habit_skips s JOIN entries h ON h.id=s.habit WHERE h.kind=2 AND h.body IN ('#ED10:habit','#ED10:archive') AND s.day BETWEEN ?1 AND ?2 AND NOT EXISTS(SELECT 1 FROM entries e WHERE e.kind=2 AND e.day=s.day AND e.body='#ED10:check:'||s.habit) UNION ALL SELECT day,8,'',score,reasons,0,0,0,'' FROM mobile_moods WHERE day BETWEEN ?1 AND ?2) WHERE instr(?3,CAST(k AS TEXT))>0 ORDER BY d DESC,clock DESC,k,title,id LIMIT 31 OFFSET ?4
/*mobileMoments*/SELECT c.id,c.kind,c.title,c.brief,coalesce(nullif(m.achieved,''),c.day) AS d,CASE WHEN ?3='1' THEN (SELECT count(*) FROM mobile_assets f WHERE f.owner=c.id AND f.linked=1 AND f.mime LIKE 'image/%') ELSE 0 END AS photos,coalesce(m.hidden,0) AS hidden FROM studio_cards c LEFT JOIN mobile_moments m ON m.id=c.id WHERE ((?4='0' AND coalesce(m.hidden,0)=0 AND substr(coalesce(nullif(m.achieved,''),c.day),6)=?1 AND coalesce(nullif(m.achieved,''),c.day)<?2) OR (?4='1' AND m.hidden=1)) AND (?4='1' OR c.kind=1 OR (c.kind=4 AND m.achieved<>'') OR (?3='1' AND EXISTS(SELECT 1 FROM mobile_assets f WHERE f.owner=c.id AND f.linked=1 AND f.mime LIKE 'image/%'))) ORDER BY d DESC,c.seq DESC LIMIT 31 OFFSET ?5
/*mobileMemoryMark*/SELECT id,day,hidden FROM mobile_memory_days WHERE role=? AND id=?
/*mobileInitHabitRules*/CREATE TABLE IF NOT EXISTS mobile_habit_rules(habit TEXT NOT NULL,since TEXT NOT NULL,mask INTEGER NOT NULL CHECK(mask BETWEEN 1 AND 127),interval_days INTEGER NOT NULL CHECK(interval_days BETWEEN 1 AND 365),anchor TEXT NOT NULL,paused INTEGER NOT NULL CHECK(paused IN(0,1,2)),PRIMARY KEY(habit,since))
/*mobileInitHabitSkips*/CREATE TABLE IF NOT EXISTS mobile_habit_skips(habit TEXT NOT NULL,day TEXT NOT NULL,PRIMARY KEY(habit,day))
/*mobileInitHabitSkipDate*/CREATE INDEX IF NOT EXISTS mobile_habit_skips_day ON mobile_habit_skips(day,habit)
/*mobileInitArchivedGoals*/CREATE TABLE IF NOT EXISTS mobile_archived_goals(id TEXT PRIMARY KEY,day TEXT NOT NULL)
/*mobileInitHabitsBin*/CREATE TRIGGER IF NOT EXISTS store_habit_version AFTER INSERT ON recycle WHEN new.reason IN ('deleted','conflict','task-details') BEGIN UPDATE mobile_habit_rules SET habit='bin:'||new.ticket WHERE habit=new.id; UPDATE mobile_habit_skips SET habit='bin:'||new.ticket WHERE habit=new.id; UPDATE mobile_archived_goals SET id='bin:'||new.ticket WHERE id=new.id; END
/*mobileInitHabitsPurge*/CREATE TRIGGER IF NOT EXISTS purge_habit_version AFTER DELETE ON recycle BEGIN DELETE FROM mobile_habit_rules WHERE habit='bin:'||old.ticket; DELETE FROM mobile_habit_skips WHERE habit='bin:'||old.ticket; DELETE FROM mobile_archived_goals WHERE id='bin:'||old.ticket; END
/*mobileHabitVersion*/SELECT habit FROM mobile_habit_rules UNION SELECT habit FROM mobile_habit_skips UNION SELECT id FROM mobile_archived_goals
/*mobileHabitRuleRestore*/UPDATE mobile_habit_rules SET habit=? WHERE habit=?
/*mobileHabitSkipRestore*/UPDATE mobile_habit_skips SET habit=? WHERE habit=?
/*mobileGoalRestore*/UPDATE mobile_archived_goals SET id=? WHERE id=?
/*mobileHabits*/SELECT id,title,day,body='#ED10:archive' FROM entries WHERE kind=2 AND body IN ('#ED10:habit','#ED10:archive') ORDER BY rowid
/*mobileHabitTicks*/SELECT DISTINCT substr(body,13),day FROM entries WHERE kind=2 AND length(body)=44 AND substr(body,1,12)='#ED10:check:' AND day BETWEEN ? AND ? ORDER BY day
/*mobileHabitRules*/SELECT habit,since,mask,interval_days,anchor,paused FROM mobile_habit_rules WHERE habit NOT LIKE 'bin:%' ORDER BY since
/*mobileHabitSkips*/SELECT habit,day FROM mobile_habit_skips WHERE day BETWEEN ? AND ?
/*mobileHabitRuleSave*/INSERT OR REPLACE INTO mobile_habit_rules(habit,since,mask,interval_days,anchor,paused) VALUES(?,?,?,?,?,?)
/*mobileHabitSkip*/INSERT OR IGNORE INTO mobile_habit_skips(habit,day) VALUES(?,?)
/*mobileHabitClear*/DELETE FROM mobile_habit_skips WHERE habit=? AND day=?
/*mobileGoalArchive*/INSERT OR REPLACE INTO mobile_archived_goals(id,day) VALUES(?,?)
/*mobileGoalUnarchive*/DELETE FROM mobile_archived_goals WHERE id=?
/*mobileGoalArchived*/SELECT day FROM mobile_archived_goals WHERE id=?
/*mobileGoalList*/SELECT * FROM cards WHERE parent=?1 AND kind IN(3,4,5) AND (parent<>'' OR (kind=4 AND id NOT IN (SELECT id FROM mobile_archived_goals))) ORDER BY done,seq LIMIT 41 OFFSET ?2
/*mobileGoalNext*/SELECT id,title,day FROM entries WHERE kind=3 AND done=0 AND (parent=?1 OR parent IN (SELECT id FROM entries WHERE kind=5 AND parent=?1)) ORDER BY (day=''),day,rowid LIMIT 6
/*mobileHabitSummary*/SELECT count(*),coalesce(sum(done),0),coalesce(sum(CASE WHEN done=0 THEN skipped ELSE 0 END),0) FROM (SELECT h.id,EXISTS(SELECT 1 FROM entries t WHERE t.kind=2 AND length(t.body)=44 AND substr(t.body,1,12)='#ED10:check:' AND t.body='#ED10:check:'||h.id AND t.day=?1) AS done,EXISTS(SELECT 1 FROM mobile_habit_skips s WHERE s.habit=h.id AND s.day=?1) AS skipped,CASE WHEN r.habit IS NULL OR (r.paused=0 AND (r.mask & (1 << CAST(?2 AS INTEGER)))!=0 AND CAST(julianday(?1)-julianday(r.anchor) AS INTEGER)%r.interval_days=0) THEN 1 ELSE 0 END AS planned FROM entries h LEFT JOIN mobile_habit_rules r ON r.habit=h.id AND r.since=(SELECT max(since) FROM mobile_habit_rules z WHERE z.habit=h.id AND z.since<=?1) WHERE h.kind=2 AND h.body='#ED10:habit' AND h.day<=?1) WHERE done=1 OR skipped=1 OR planned=1
/*mobileInitHabitCheckIndex*/CREATE INDEX IF NOT EXISTS mobile_habit_marks ON entries(day,body) WHERE kind=2 AND length(body)=44 AND substr(body,1,12)='#ED10:check:'
/*mobileInitHabitTransition*/CREATE TRIGGER IF NOT EXISTS respect_habit_archive AFTER INSERT ON entries WHEN new.kind=2 AND new.body IN ('#ED10:habit','#ED10:archive') BEGIN INSERT OR REPLACE INTO mobile_habit_rules(habit,since,mask,interval_days,anchor,paused) SELECT new.id,date('now','localtime'),coalesce(r.mask,127),coalesce(r.interval_days,1),coalesce(r.anchor,new.day),CASE WHEN new.body='#ED10:archive' THEN 2 ELSE 0 END FROM (SELECT 1) seed LEFT JOIN mobile_habit_rules r ON r.habit=new.id AND r.since=(SELECT max(since) FROM mobile_habit_rules WHERE habit=new.id AND since<=date('now','localtime')) WHERE (new.body='#ED10:archive' AND coalesce(r.paused,0)<>2) OR (new.body='#ED10:habit' AND r.paused=2); END
/*mobileGoalTasks*/SELECT id,title,day,done FROM entries WHERE kind=3 AND (parent=?1 OR parent IN (SELECT id FROM entries WHERE kind=5 AND parent=?1)) ORDER BY done,(day=''),day,rowid LIMIT 31 OFFSET ?2
/*mobileInitCare*/CREATE TABLE IF NOT EXISTS mobile_care(role TEXT PRIMARY KEY,level INTEGER NOT NULL CHECK(level BETWEEN 0 AND 2),gap INTEGER NOT NULL,quota INTEGER NOT NULL,sleep TEXT NOT NULL,wake TEXT NOT NULL,pause TEXT NOT NULL,daily TEXT NOT NULL,last TEXT NOT NULL DEFAULT '',used INTEGER NOT NULL DEFAULT 0,seen TEXT NOT NULL DEFAULT '')
/*mobileInitFollow*/CREATE TABLE IF NOT EXISTS mobile_follow(id TEXT PRIMARY KEY,role TEXT NOT NULL,session TEXT NOT NULL,turn TEXT NOT NULL,event TEXT NOT NULL,due TEXT NOT NULL,shown INTEGER NOT NULL DEFAULT 0)
/*mobileInitFollowEvent*/CREATE UNIQUE INDEX IF NOT EXISTS care_event ON mobile_follow(role,event) WHERE event<>''
/*mobileInitFollowTurn*/CREATE UNIQUE INDEX IF NOT EXISTS care_turn ON mobile_follow(role,turn) WHERE turn<>''
/*mobileInitFollowRemove*/CREATE TRIGGER IF NOT EXISTS forget_checkin AFTER DELETE ON mobile_follow BEGIN DELETE FROM mobile_notices WHERE id=old.id; END
/*mobileInitFollowDismiss*/CREATE TRIGGER IF NOT EXISTS dismiss_checkin AFTER UPDATE OF state ON mobile_notices WHEN new.id LIKE 'checkin:%' AND new.state=3 BEGIN DELETE FROM mobile_follow WHERE id=new.id; END
/*mobileInitFollowRemoved*/CREATE TRIGGER IF NOT EXISTS remove_checkin_entry AFTER INSERT ON recycle WHEN new.kind=6 AND new.reason IN ('deleted','conflict') BEGIN DELETE FROM mobile_follow WHERE event=new.id; END
/*mobileInitFollowPrivacy*/CREATE TRIGGER IF NOT EXISTS block_checkin AFTER INSERT ON entry_privacy BEGIN DELETE FROM mobile_follow WHERE event=new.id; END
/*mobileCareRoles*/SELECT role,level,gap,quota,sleep,wake,pause,daily,last,used,seen FROM mobile_care WHERE level>0
/*mobileCareConfig*/SELECT level,gap,quota,sleep,wake,pause,daily,last,used,seen FROM mobile_care WHERE role=?
/*mobileCareSave*/INSERT OR REPLACE INTO mobile_care(role,level,gap,quota,sleep,wake,pause,daily,last,used,seen) VALUES(?,?,?,?,?,?,?,?,?,?,?)
/*mobileCareCount*/UPDATE mobile_care SET last=?,used=? WHERE role=?
/*mobileCareSeen*/UPDATE mobile_care SET seen=? WHERE role=?
/*mobileCareRemove*/DELETE FROM mobile_follow WHERE id=? AND role=?
/*mobileCareDailyOff*/UPDATE mobile_care SET level=1 WHERE role=? AND level=2
/*mobileCareDisable*/UPDATE mobile_care SET level=0 WHERE role=?
/*mobileCareReset*/DELETE FROM mobile_follow WHERE role=?
/*mobileCareUnlink*/DELETE FROM mobile_follow WHERE role=? AND event<>''
/*mobileCareForgetEvents*/DELETE FROM mobile_follow WHERE event<>''
/*mobileCareClearShown*/DELETE FROM mobile_follow WHERE role=?1 AND shown=1 AND (session=?2 OR session='') AND id=?3
/*mobileCareFind*/SELECT id,role,session,turn,event,due,shown FROM mobile_follow WHERE id=?
/*mobileCareDailyDrop*/DELETE FROM mobile_follow WHERE role=? AND session='' AND event='' AND turn=''
/*mobileCareDue*/SELECT id,role,session,turn,event,due,shown FROM mobile_follow WHERE role=? ORDER BY due,id
/*mobileCarePut*/INSERT INTO mobile_follow(id,role,session,turn,event,due) VALUES(?,?,?,?,?,?)
/*mobileCareShow*/UPDATE mobile_follow SET shown=1 WHERE id=?
/*mobileCareMove*/UPDATE mobile_follow SET due=?,shown=0 WHERE id=?
/*mobileCareScheduled*/SELECT f.id,f.role,f.session,f.turn,f.event,f.due,f.shown,CASE WHEN e.id IS NOT NULL THEN strftime('%Y-%m-%d %H:%M',e.day||' '||e.end,'+5 minutes') ELSE '' END FROM mobile_follow f LEFT JOIN readable_entries e ON e.id=f.event AND e.kind=6 WHERE f.role=? ORDER BY f.due,f.id
/*mobileCareEvent*/SELECT strftime('%Y-%m-%d %H:%M',day||' '||end,'+5 minutes') FROM readable_entries WHERE id=? AND kind=6
/*mobileCareEvents*/SELECT id,title,day,start,end,strftime('%Y-%m-%d %H:%M',day||' '||end,'+5 minutes') FROM readable_entries WHERE kind=6 AND day||' '||end>=?1 ORDER BY day,start,id LIMIT 31 OFFSET ?2
/*mobileCareOne*/SELECT id FROM mobile_follow WHERE role=?1 AND ((?2<>'' AND turn=?2) OR (?3<>'' AND event=?3)) LIMIT 1
/*mobileCareVisible*/SELECT id,session,turn,event,due FROM mobile_follow WHERE shown=1 AND role=?1 AND (session=?2 OR session='') ORDER BY (id=?3) DESC,due DESC LIMIT 1
/*mobileCareClearNotices*/DELETE FROM mobile_notices WHERE id LIKE 'checkin:%' AND id NOT IN (SELECT id FROM mobile_follow WHERE shown=1)
/*mobileCareSource*/SELECT e.title,e.day,e.start,e.end,e.body FROM mobile_follow f JOIN readable_entries e ON e.id=f.event AND e.kind=6 WHERE f.id=?1 AND f.role=?2 AND e.id=?3
/*mobileInitMemoryDetails*/CREATE TABLE IF NOT EXISTS mobile_memory_detail(id TEXT PRIMARY KEY,meta TEXT NOT NULL)
/*mobileInitMemoryReplaced*/CREATE TRIGGER IF NOT EXISTS replace_memory_detail BEFORE INSERT ON entries WHEN EXISTS(SELECT 1 FROM mobile_memory_detail WHERE id=new.id) AND NOT EXISTS(SELECT 1 FROM entries WHERE id=new.id AND kind=new.kind AND body=new.body) BEGIN DELETE FROM mobile_memory_detail WHERE id=new.id; END
/*mobileInitMemoryRemoved*/CREATE TRIGGER IF NOT EXISTS remove_memory_detail AFTER DELETE ON entries WHEN old.kind=2 BEGIN DELETE FROM mobile_memory_detail WHERE id=old.id; END
/*mobileInitMemoryHide*/CREATE TRIGGER IF NOT EXISTS hide_memory_detail AFTER INSERT ON entry_privacy BEGIN DELETE FROM mobile_memory_detail WHERE id=new.id; END
/*mobileMemoryList*/SELECT e.id,substr(e.body,14),coalesce(m.meta,'{}') FROM readable_entries e LEFT JOIN mobile_memory_detail m ON m.id=e.id WHERE e.kind=2 AND substr(e.body,1,13)='#ED10:memory'||char(10) ORDER BY e.rowid DESC
/*mobileMemorySet*/INSERT OR REPLACE INTO mobile_memory_detail(id,meta) VALUES(?,?)
/*mobileMemoryForgetMeta*/DELETE FROM mobile_memory_detail WHERE id=?
/*mobileInitModelStars*/CREATE TABLE IF NOT EXISTS mobile_model_stars(profile TEXT NOT NULL,model TEXT NOT NULL,PRIMARY KEY(profile,model))
/*mobileInitModelPrice*/CREATE TABLE IF NOT EXISTS mobile_model_price(profile TEXT NOT NULL,model TEXT NOT NULL,inRate TEXT NOT NULL,outRate TEXT NOT NULL,version TEXT NOT NULL,PRIMARY KEY(profile,model))
/*mobileInitModelLimit*/CREATE TABLE IF NOT EXISTS mobile_model_limit(role TEXT PRIMARY KEY,dayCalls INTEGER NOT NULL,monthCalls INTEGER NOT NULL,dayMoney INTEGER NOT NULL,monthMoney INTEGER NOT NULL,version TEXT NOT NULL)
/*mobileInitModelMeter*/CREATE TABLE IF NOT EXISTS mobile_model_meter(role TEXT NOT NULL,day TEXT NOT NULL,profile TEXT NOT NULL,model TEXT NOT NULL,marker TEXT NOT NULL,attempts INTEGER NOT NULL DEFAULT 0,input INTEGER NOT NULL DEFAULT 0,output INTEGER NOT NULL DEFAULT 0,reported INTEGER NOT NULL DEFAULT 0,priced INTEGER NOT NULL DEFAULT 0,micros INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(role,day,profile,model))
/*mobileModelStars*/SELECT profile,model FROM mobile_model_stars ORDER BY rowid DESC
/*mobileModelStar*/INSERT OR IGNORE INTO mobile_model_stars VALUES(?,?)
/*mobileModelUnstar*/DELETE FROM mobile_model_stars WHERE profile=? AND model=?
/*mobileModelClearStars*/DELETE FROM mobile_model_stars WHERE profile=?
/*mobileModelPrice*/SELECT inRate,outRate,version FROM mobile_model_price WHERE profile=? AND model=?
/*mobileModelUpdatePrice*/INSERT OR REPLACE INTO mobile_model_price VALUES(?,?,?,?,?)
/*mobileModelRemovePrice*/DELETE FROM mobile_model_price WHERE profile=? AND model=?
/*mobileModelClearPrice*/DELETE FROM mobile_model_price WHERE profile=?
/*mobileModelLimit*/SELECT dayCalls,monthCalls,dayMoney,monthMoney,version FROM mobile_model_limit WHERE role=?
/*mobileModelCap*/INSERT OR REPLACE INTO mobile_model_limit VALUES(?,?,?,?,?,?)
/*mobileModelStart*/INSERT OR IGNORE INTO mobile_model_meter(role,day,profile,model,marker) VALUES(?,?,?,?,?)
/*mobileModelMarker*/SELECT marker FROM mobile_model_meter WHERE role=? AND day=? AND profile=? AND model=?
/*mobileModelCount*/UPDATE mobile_model_meter SET attempts=attempts+1 WHERE role=? AND day=? AND profile=? AND model=?
/*mobileModelFinish*/UPDATE mobile_model_meter SET reported=reported+1,input=input+?,output=output+?,priced=priced+?,micros=micros+? WHERE role=? AND day=? AND profile=? AND model=? AND marker=?
/*mobileModelUsed*/SELECT coalesce(sum(attempts),0),coalesce(sum(input),0),coalesce(sum(output),0),coalesce(sum(reported),0),coalesce(sum(priced),0),coalesce(sum(micros),0) FROM mobile_model_meter WHERE role=? AND day>=? AND day<=?
/*mobileModelSplit*/SELECT model,sum(attempts),sum(input),sum(output),sum(reported),sum(priced),sum(micros) FROM mobile_model_meter WHERE role=? AND day>=? AND day<=? GROUP BY model ORDER BY sum(attempts) DESC,model
/*mobileModelWipe*/DELETE FROM mobile_model_meter WHERE role=?
/*mobileModelPrune*/DELETE FROM mobile_model_meter WHERE day<?
/*mobileInitStudyTerms*/CREATE TABLE IF NOT EXISTS mobile_terms(id TEXT PRIMARY KEY,name TEXT NOT NULL,monday TEXT NOT NULL,weeks INTEGER NOT NULL CHECK(weeks BETWEEN 1 AND 52),archived INTEGER NOT NULL DEFAULT 0)
/*mobileInitStudyCourses*/CREATE TABLE IF NOT EXISTS mobile_courses(id TEXT PRIMARY KEY,term TEXT NOT NULL,name TEXT NOT NULL,room TEXT NOT NULL,teacher TEXT NOT NULL)
/*mobileInitStudyLinks*/CREATE TABLE IF NOT EXISTS mobile_classes(entry TEXT PRIMARY KEY,course TEXT NOT NULL,style INTEGER NOT NULL,week INTEGER NOT NULL,original TEXT NOT NULL,since TEXT NOT NULL,until TEXT NOT NULL)
/*mobileInitStudyByCourse*/CREATE INDEX IF NOT EXISTS class_index ON mobile_classes(course,style,week)
/*mobileInitStudyBin*/CREATE TRIGGER IF NOT EXISTS store_class_link AFTER INSERT ON recycle WHEN new.kind IN (3,6) AND new.reason IN ('deleted','conflict','task-details') BEGIN UPDATE mobile_classes SET entry='bin:'||new.ticket WHERE entry=new.id; END
/*mobileInitStudyPurge*/CREATE TRIGGER IF NOT EXISTS purge_class_link AFTER DELETE ON recycle WHEN old.kind IN (3,6) BEGIN DELETE FROM mobile_classes WHERE entry='bin:'||old.ticket; END
/*mobileClassRestore*/UPDATE mobile_classes SET entry=? WHERE entry=?
/*mobileClassVersion*/SELECT entry FROM mobile_classes WHERE entry NOT LIKE 'bin:%'
/*mobileStudyTerms*/SELECT id,name,monday,weeks,archived FROM mobile_terms ORDER BY archived,monday DESC,rowid DESC
/*mobileStudyTerm*/SELECT id,name,monday,weeks,archived FROM mobile_terms WHERE id=?
/*mobileStudyNewTerm*/INSERT INTO mobile_terms(id,name,monday,weeks) VALUES(?,?,?,?)
/*mobileStudyArchive*/UPDATE mobile_terms SET archived=? WHERE id=?
/*mobileStudyCourses*/SELECT id,term,name,room,teacher FROM mobile_courses WHERE term=? ORDER BY name,id
/*mobileStudyCourse*/SELECT id,term,name,room,teacher FROM mobile_courses WHERE id=?
/*mobileStudyNewCourse*/INSERT INTO mobile_courses VALUES(?,?,?,?,?)
/*mobileStudyLink*/INSERT INTO mobile_classes VALUES(?,?,?,?,?,?,?)
/*mobileStudySlot*/SELECT course,style,week,original,since,until FROM mobile_classes WHERE entry=?
/*mobileStudyItems*/SELECT e.*,l.course,l.style,l.week,l.original,l.since,l.until,coalesce(d.due,'') FROM mobile_classes l JOIN mobile_courses c ON c.id=l.course JOIN entries e ON e.id=l.entry LEFT JOIN android_details d ON d.id=e.id WHERE c.term=? AND ((l.style IN (0,2) AND e.kind=6) OR (l.style=1 AND e.kind=3)) ORDER BY e.day,e.start,e.end,e.title,e.id
/*mobileStudySame*/SELECT e.id FROM mobile_classes l JOIN entries e ON e.id=l.entry WHERE l.course=?1 AND l.style=0 AND e.id<>?2 AND ((e.day=?3 AND e.start=?4 AND e.end=?5) OR (l.original=?3 AND l.since=?4 AND l.until=?5)) LIMIT 1
/*mobileStudyLinked*/SELECT 1 FROM mobile_classes l JOIN mobile_courses c ON c.id=l.course WHERE c.term=? LIMIT 1
/*mobileStudyRemoveCourses*/DELETE FROM mobile_courses WHERE term=?
/*mobileStudyRemoveTerm*/DELETE FROM mobile_terms WHERE id=?
/*mobileStudyMatch*/SELECT id FROM mobile_courses WHERE term=? AND name=? AND room=? AND teacher=? LIMIT 1
/*mobileStudyAvailable*/SELECT e.*,coalesce(d.due,'') FROM entries e LEFT JOIN android_details d ON d.id=e.id WHERE e.kind=?1 AND NOT EXISTS(SELECT 1 FROM mobile_classes l WHERE l.entry=e.id) AND (?2='' OR instr(lower(e.title),lower(?2))>0) ORDER BY e.done,CASE WHEN e.day>=?3 THEN 0 WHEN e.day='' THEN 1 ELSE 2 END,abs(julianday(e.day)-julianday(?3)),e.start,e.title,e.id LIMIT 31 OFFSET ?4
/*mobileStudyUnlink*/DELETE FROM mobile_classes WHERE entry=?
/*mobileStudyDuplicate*/SELECT 1 FROM mobile_classes l JOIN entries e ON e.id=l.entry WHERE l.course=? AND l.style=? AND e.title=? AND e.day=? AND e.start=? AND e.end=? LIMIT 1
/*mobileInitCash*/CREATE TABLE IF NOT EXISTS mobile_cash(id TEXT PRIMARY KEY,day TEXT NOT NULL CHECK(length(day)=10 AND date(day,'+0 days') IS day),kind INTEGER NOT NULL CHECK(kind IN (0,1)),cents INTEGER NOT NULL CHECK(typeof(cents)='integer' AND cents BETWEEN 1 AND 999999999999),category TEXT NOT NULL CHECK(length(trim(category)) BETWEEN 1 AND 24),note TEXT NOT NULL CHECK(length(note)<=160),removed INTEGER NOT NULL DEFAULT 0 CHECK(removed IN (0,1)))
/*mobileInitCashByDay*/CREATE INDEX IF NOT EXISTS cash_by_day ON mobile_cash(removed,day,kind,category)
/*mobileInitCashLimit*/CREATE TABLE IF NOT EXISTS mobile_limits(month TEXT NOT NULL,category TEXT NOT NULL,cents INTEGER NOT NULL CHECK(cents BETWEEN 1 AND 999999999999),threshold INTEGER NOT NULL CHECK(threshold BETWEEN 1 AND 100),PRIMARY KEY(month,category))
/*mobileCashRow*/SELECT id,day,kind,cents,category,note,removed FROM mobile_cash WHERE id=?
/*mobileCashNew*/INSERT INTO mobile_cash(id,day,kind,cents,category,note) VALUES(?,?,?,?,?,?)
/*mobileCashUpdate*/UPDATE mobile_cash SET day=?,kind=?,cents=?,category=?,note=? WHERE id=?
/*mobileCashTrash*/UPDATE mobile_cash SET removed=? WHERE id=?
/*mobileCashErase*/DELETE FROM mobile_cash WHERE id=? AND removed=1
/*mobileCashRows*/SELECT id,day,kind,cents,category,note,removed FROM mobile_cash WHERE removed=?1 AND (?1='1' OR day BETWEEN ?2 AND ?3) AND (?4='' OR kind=?4) AND (?5='' OR category=?5) AND (?6='' OR instr(lower(note),lower(?6))>0 OR instr(lower(category),lower(?6))>0) ORDER BY day DESC,rowid DESC LIMIT 31 OFFSET ?7
/*mobileCashGroups*/SELECT kind,category,sum(cents),count(*) FROM mobile_cash WHERE removed=0 AND day BETWEEN ? AND ? GROUP BY kind,category ORDER BY kind,sum(cents) DESC,category
/*mobileCashCategories*/SELECT category FROM mobile_cash WHERE removed=0 AND kind=? GROUP BY category ORDER BY max(day) DESC,count(*) DESC,category LIMIT 80
/*mobileCashLimits*/SELECT category,cents,threshold FROM mobile_limits WHERE month=? ORDER BY category
/*mobileCashLimit*/SELECT category,cents,threshold FROM mobile_limits WHERE month=? AND category=?
/*mobileCashSetLimit*/INSERT OR REPLACE INTO mobile_limits(month,category,cents,threshold) VALUES(?,?,?,?)
/*mobileCashDropLimit*/DELETE FROM mobile_limits WHERE month=? AND category=?
