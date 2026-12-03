import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
import {database} from './lib/database.mjs';
import {loadConfig} from './lib/config.mjs';
import {provision} from './lib/auth.mjs';
import {createService, service} from './lib/service.mjs';

export {database, provision, createService, service};

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  const config = loadConfig(process.env);
  const db = database(config.sqlitePath);
  const server = createService(db, {config});
  const shutdown = signal => {
    console.log(JSON.stringify({
      timestamp: new Date().toISOString(), level: 'info', event: 'service.shutdown', signal,
    }));
    server.close(error => {
      try { db.close(); }
      finally { process.exitCode = error ? 1 : 0; }
    });
    setTimeout(() => process.exit(1), 10_000).unref();
  };
  process.once('SIGINT', () => shutdown('SIGINT'));
  process.once('SIGTERM', () => shutdown('SIGTERM'));
  server.listen(config.port, config.host, () => console.log(JSON.stringify({
    timestamp: new Date().toISOString(), level: 'info', event: 'service.ready',
    host: config.host, port: config.port, database: 'configured',
    agentModel: config.deepseek.model,
  })));
}
