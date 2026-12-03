// Only for the dedicated emulator. No production database or persisted test accounts.
import {database, provision, service} from './server.mjs';

if (process.env.DUO_TEST_FIXTURE !== '1' || !process.env.DUO_TEST_PASSWORD) {
  throw new Error('Explicit test fixture opt-in and test password required');
}
const db = database(':memory:');
for (const [id, role] of [
  ['QA-PAT-A', 'patient'], ['QA-PAT-B', 'patient'], ['QA-DOC', 'doctor'], ['QA-ADM', 'admin'],
]) await provision(db, {id, role, name: `QA ${id}`, username: id, password: process.env.DUO_TEST_PASSWORD});
db.prepare(`INSERT INTO mobile_assignments(doctor_id,patient_id) VALUES('QA-DOC','QA-PAT-A')`).run();
const timeline = [{title: 'QA stage', minutes: 1, target: 'QA target', instruction: 'QA clinician instruction'}];
db.prepare(`INSERT INTO prescriptions(
  patient_id,doctor_id,duration_minutes,frequency_per_week,total_sessions,timeline_json,
  source,status,updated_at,version
) VALUES('QA-PAT-A','QA-DOC',1,3,12,?,'doctor_custom','active',?,1)`)
  .run(JSON.stringify(timeline), new Date().toISOString());
db.prepare(`INSERT INTO sessions(
  id,patient_id,session_id,source,mode,duration_seconds,reliability,valid,needs_review,created_at
) VALUES('QA-REPORT','QA-PAT-A','QA-ACQ','bridge','bilateral_biceps',4,88,1,0,?)`)
  .run(new Date().toISOString());
db.prepare(`INSERT INTO session_data(
  session_id,patient_id,frame_count,valid_frame_count,dropped_frame_count,created_at,updated_at
) VALUES('QA-ACQ','QA-PAT-A',71,67,4,?,?)`).run('2026-10-31', '2026-10-31');
service(db).listen(18765, '127.0.0.1', () => console.log(JSON.stringify({
  level: 'info', event: 'fixture.ready', host: '127.0.0.1', port: 18765,
})));
