import {database, provision} from './server.mjs';
import {transaction} from './lib/database.mjs';

const {
  SQLITE_PATH,
  DUO_ACCOUNT_ID, DUO_ACCOUNT_USERNAME, DUO_ACCOUNT_PASSWORD, DUO_ACCOUNT_NAME, DUO_ACCOUNT_ROLE,
  DUO_DOCTOR_ID, DUO_PATIENT_ID,
  SPORT_ATHLETE_ID, SPORT_COACH_ID, SPORT_GYM_ID,
  SPORT_ALLOW_PLANS, SPORT_ALLOW_REPORTS,
} = process.env;

if (!SQLITE_PATH) throw new Error('Set SQLITE_PATH explicitly after verifying backup and target database');
const db = database(SQLITE_PATH);
try {
  if (DUO_DOCTOR_ID || DUO_PATIENT_ID) {
    if (!DUO_DOCTOR_ID || !DUO_PATIENT_ID) throw new Error('Both DUO_DOCTOR_ID and DUO_PATIENT_ID are required');
    if (db.prepare('SELECT role FROM users WHERE id=?').get(DUO_DOCTOR_ID)?.role !== 'doctor'
      || db.prepare('SELECT role FROM users WHERE id=?').get(DUO_PATIENT_ID)?.role !== 'patient') {
      throw new Error('Invalid rehab assignment');
    }
    transaction(db, () => db.prepare(`INSERT INTO mobile_assignments(doctor_id,patient_id)
      VALUES(?,?) ON CONFLICT(doctor_id,patient_id) DO NOTHING`).run(DUO_DOCTOR_ID, DUO_PATIENT_ID));
    console.log('Rehab assignment recorded');
  } else if (SPORT_ATHLETE_ID || SPORT_COACH_ID || SPORT_GYM_ID) {
    if (!SPORT_ATHLETE_ID || !SPORT_COACH_ID || !SPORT_GYM_ID) {
      throw new Error('SPORT_ATHLETE_ID, SPORT_COACH_ID and SPORT_GYM_ID are all required');
    }
    if (db.prepare('SELECT role FROM users WHERE id=?').get(SPORT_ATHLETE_ID)?.role !== 'athlete'
      || db.prepare('SELECT role FROM users WHERE id=?').get(SPORT_COACH_ID)?.role !== 'coach') {
      throw new Error('Invalid sport grant');
    }
    if (!/^[\p{L}\p{N}][\p{L}\p{N}._:@-]{0,127}$/u.test(SPORT_GYM_ID)) throw new Error('Invalid gym id');
    const plans = /^(1|true|yes)$/iu.test(SPORT_ALLOW_PLANS || 'false') ? 1 : 0;
    const reports = /^(1|true|yes)$/iu.test(SPORT_ALLOW_REPORTS || 'false') ? 1 : 0;
    const timestamp = new Date().toISOString();
    transaction(db, () => db.prepare(`INSERT INTO sport_coach_grants(
      athlete_id,coach_id,gym_id,plans_allowed,reports_allowed,active,version,created_at,updated_at
    ) VALUES(?,?,?,?,?,1,1,?,?) ON CONFLICT(athlete_id,coach_id,gym_id) DO UPDATE SET
      plans_allowed=excluded.plans_allowed,reports_allowed=excluded.reports_allowed,active=1,
      version=sport_coach_grants.version+1,updated_at=excluded.updated_at`).run(
      SPORT_ATHLETE_ID, SPORT_COACH_ID, SPORT_GYM_ID, plans, reports, timestamp, timestamp,
    ));
    console.log('Sport coach grant recorded');
  } else {
    await provision(db, {
      id: DUO_ACCOUNT_ID, username: DUO_ACCOUNT_USERNAME, password: DUO_ACCOUNT_PASSWORD,
      name: DUO_ACCOUNT_NAME, role: DUO_ACCOUNT_ROLE,
    });
    console.log('Account provisioned; password not printed');
  }
} finally {
  db.close();
}
