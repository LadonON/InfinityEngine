const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { test } = require('node:test');
const { parseOptions, isWorkspace } = require('./setup.cjs');

test('accepts a destination and tool target', () => {
  assert.deepEqual(parseOptions(['--dir', 'my server', '--target', 'both']), {
    dir: 'my server', target: 'both', help: false,
  });
});

test('rejects unknown targets and missing values', () => {
  assert.throws(() => parseOptions(['--target', 'unknown']), /Target must/);
  assert.throws(() => parseOptions(['--dir']), /Missing value/);
  assert.throws(() => parseOptions(['--force']), /Unknown option/);
});

test('recognizes only InfinityEngine workspaces', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'infinity-setup-test-'));
  try {
    fs.writeFileSync(path.join(dir, 'package.json'), '{"name":"infinityengine-setup"}');
    assert.equal(isWorkspace(dir), false);
    fs.writeFileSync(path.join(dir, 'mcflow.toml'), '');
    assert.equal(isWorkspace(dir), true);
    fs.writeFileSync(path.join(dir, 'package.json'), '{"name":"another-project"}');
    assert.equal(isWorkspace(dir), false);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
