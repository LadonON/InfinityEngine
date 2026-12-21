#!/usr/bin/env node
'use strict';

const { spawnSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

function findPython() {
  const candidates = process.env.INFINITY_PYTHON
    ? [[process.env.INFINITY_PYTHON]]
    : process.platform === 'win32' ? [['py', '-3'], ['python'], ['python3']] : [['python3'], ['python']];
  for (const [command, ...args] of candidates) {
    const probe = spawnSync(command, [...args, '-c', 'import sys; sys.exit(sys.version_info < (3, 12))'],
      { timeout: 10000, windowsHide: true });
    if (probe.status === 0) return [command, ...args];
  }
  throw new Error('Install Python 3.12 or newer and add it to PATH.');
}

function run(command, args) {
  const result = spawnSync(command, args, { stdio: 'inherit' });
  if (result.error) throw result.error;
  if (result.status !== 0) process.exitCode = result.status ?? 1;
  return result.status === 0;
}

function main(args) {
  const [python, ...pythonArgs] = findPython();
  const script = path.join(__dirname, 'setup.py');
  if (args.includes('--help') || args.includes('-h')) {
    run(python, [...pythonArgs, script, ...args]);
    return;
  }

  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'infinityengine-setup-'));
  try {
    console.log('Preparing the InfinityEngine setup wizard…');
    if (!run(python, [...pythonArgs, '-m', 'venv', temp])) return;
    const wizard = process.platform === 'win32'
      ? path.join(temp, 'Scripts', 'python.exe')
      : path.join(temp, 'bin', 'python');
    if (!run(wizard, ['-m', 'pip', 'install', '--disable-pip-version-check', '--quiet', 'rich>=14,<16'])) return;
    run(wizard, [script, ...args]);
  } finally {
    fs.rmSync(temp, { recursive: true, force: true });
  }
}

try {
  main(process.argv.slice(2));
} catch (error) {
  console.error(`Setup failed: ${error.message}`);
  process.exitCode = 1;
}
