import test from 'node:test';
import assert from 'node:assert/strict';
import {loadConfig, publicConfig} from './lib/config.mjs';

test('configuration defaults to a private local DeepSeek endpoint', () => {
  const config = loadConfig({}, {requireDatabase: false});
  assert.equal(config.deepseek.baseUrl, 'http://127.0.0.1:11434/v1');
  assert.equal(config.deepseek.apiMode, 'ollama');
  assert.equal(config.bodyLimitBytes, 512 * 1024);
  assert.equal(JSON.stringify(publicConfig(config)).includes('apiKey'), false);
  assert.equal(JSON.stringify(publicConfig(config)).includes('11434'), false);
});

test('DeepSeek API mode is explicit and validated', () => {
  assert.equal(loadConfig({DEEPSEEK_API_MODE: 'openai'}, {requireDatabase: false}).deepseek.apiMode, 'openai');
  assert.throws(() => loadConfig({DEEPSEEK_API_MODE: 'unknown'}, {requireDatabase: false}),
    /DEEPSEEK_API_MODE/u);
});

test('DeepSeek thinking opt-out is explicit, validated and safe to expose', () => {
  const options = {requireDatabase: false};
  assert.equal(loadConfig({}, options).deepseek.disableThinking, false);
  const config = loadConfig({DEEPSEEK_DISABLE_THINKING: 'true', DEEPSEEK_API_KEY: 'test-only-not-a-real-key'}, options);
  assert.equal(config.deepseek.disableThinking, true);
  assert.equal(loadConfig({DEEPSEEK_DISABLE_THINKING: 'false'}, options).deepseek.disableThinking, false);
  assert.equal(publicConfig(config).deepseek.disableThinking, true);
  assert.equal(JSON.stringify(publicConfig(config)).includes('test-only-not-a-real-key'), false);
  assert.throws(() => loadConfig({DEEPSEEK_DISABLE_THINKING: 'maybe'}, options), /DEEPSEEK_DISABLE_THINKING/u);
});

test('remote DeepSeek endpoints require explicit opt-in', () => {
  assert.throws(() => loadConfig({DEEPSEEK_BASE_URL: 'https://example.org/v1'}, {requireDatabase: false}),
    /local_or_private_host_required/u);
  const config = loadConfig({
    DEEPSEEK_BASE_URL: 'https://example.org/v1', DEEPSEEK_ALLOW_REMOTE: 'true',
  }, {requireDatabase: false});
  assert.equal(config.deepseek.allowRemote, true);
});

test('metadata and deceptive hostname forms are not accepted as local', () => {
  for (const base of ['http://169.254.169.254/v1', 'http://fcevil.example/v1']) {
    assert.throws(() => loadConfig({DEEPSEEK_BASE_URL: base}, {requireDatabase: false}),
      /local_or_private_host_required/u);
  }
});

test('USB local demo is disabled by default and accepts only a valid configured user id', () => {
  assert.equal(loadConfig({}, {requireDatabase: false}).localDemoUserId, null);
  const config = loadConfig({SPORT_LOCAL_DEMO_USER_ID: 'ATH-LOCAL-DEMO'}, {requireDatabase: false});
  assert.equal(config.localDemoUserId, 'ATH-LOCAL-DEMO');
  assert.equal(publicConfig(config).localDemoEnabled, true);
  assert.throws(() => loadConfig({SPORT_LOCAL_DEMO_USER_ID: '../bad'}, {requireDatabase: false}),
    /SPORT_LOCAL_DEMO_USER_ID/u);
});
