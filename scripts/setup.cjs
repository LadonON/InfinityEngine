#!/usr/bin/env node
'use strict';

const { spawnSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');

const repository = 'https://github.com/LadonON/InfinityEngine.git';
const targets = ['codex', 'claude', 'other', 'both'];

function parseOptions(args) {
  const options = { dir: null, target: null, help: false };
  for (let i = 0; i < args.length; i++) {
    const arg = args[i];
    if (arg === '--help' || arg === '-h') {
      options.help = true;
    } else if (arg === '--dir' || arg === '--target') {
      const value = args[++i];
      if (!value || value.startsWith('--')) throw new Error(`Missing value for ${arg}`);
      if (arg === '--dir') options.dir = value;
      else {
        if (!targets.includes(value)) throw new Error(`Target must be one of ${targets.join(', ')}`);
        options.target = value;
      }
    } else {
      throw new Error(`Unknown option: ${arg}`);
    }
  }
  return options;
}

function isWorkspace(dir) {
  try {
    const manifest = JSON.parse(fs.readFileSync(path.join(dir, 'package.json'), 'utf8'));
    return manifest.name === 'infinityengine-setup' && fs.existsSync(path.join(dir, 'mcflow.toml'));
  } catch {
    return false;
  }
}

function run(command, args, options = {}) {
  const result = spawnSync(command, args, { stdio: 'inherit', ...options });
  if (result.error || result.status !== 0) {
    throw new Error(`${command} failed${result.error ? `: ${result.error.message}` : ` (exit ${result.status ?? 'unknown'})`}`);
  }
}

function findPython() {
  let candidates = process.platform === 'win32'
    ? [['py', '-3'], ['python'], ['python3']]
    : [['python3'], ['python']];
  if (process.env.INFINITY_PYTHON) candidates = [[process.env.INFINITY_PYTHON]];
  for (const [command, ...args] of candidates) {
    const probe = spawnSync(command, [...args, '-c', 'import sys; sys.exit(sys.version_info < (3, 12))'],
      { timeout: 10000, windowsHide: true });
    if (!probe.error && probe.status === 0) return [command, ...args];
  }
  throw new Error('Install Python 3.12 or newer and make it available on PATH.');
}

function main(args) {
  const options = parseOptions(args);
  if (options.help) {
    console.log('Usage: infinityengine-setup [--dir PATH] [--target codex|claude|other|both]');
    return;
  }

  const python = findPython();
  run('git', ['--version'], { stdio: 'ignore' });
  const dir = path.resolve(options.dir || (isWorkspace(process.cwd()) ? '.' : 'InfinityEngine'));
  if (fs.existsSync(dir)) {
    if (!isWorkspace(dir)) throw new Error(`${dir} already exists and is not an InfinityEngine workspace.`);
    console.log(`Using existing workspace: ${dir}`);
  } else {
    run('git', ['clone', '--depth', '1', '--', repository, dir]);
  }

  const venv = path.join(dir, '.venv');
  const bin = path.join(venv, process.platform === 'win32' ? 'Scripts' : 'bin');
  const executable = path.join(bin, process.platform === 'win32' ? 'python.exe' : 'python');
  if (!fs.existsSync(venv)) run(python[0], [...python.slice(1), '-m', 'venv', venv]);
  if (!fs.existsSync(executable)) throw new Error(`No Python executable in ${venv}. Check the virtual environment.`);

  const env = {
    ...process.env,
    PATH: `${bin}${path.delimiter}${process.env.PATH || ''}`,
    PYTHONPATH: [path.join(dir, 'modules/core/tools/infinity'), process.env.PYTHONPATH]
      .filter(Boolean).join(path.delimiter),
  };
  const context = { cwd: dir, env };
  run(executable, ['-m', 'pip', 'install', 'Pillow', 'numpy',
    'git+https://github.com/LadonON/mcflow.git@v0.1.0'], context);
  run(path.join(bin, process.platform === 'win32' ? 'mcflow.exe' : 'mcflow'),
    ['tools', 'install', '--dir', bin], context);
  run(executable, ['modules/core/tools/infinity/install.py', '--to', bin,
    '--target', options.target || 'codex'], context);

  console.log(`\nWorkspace ready at ${dir}`);
  console.log(process.platform === 'win32'
    ? 'Activate with: .\\.venv\\Scripts\\Activate.ps1'
    : 'Activate with: source .venv/bin/activate');
  console.log('Run infinity doctor to check Java, ffmpeg and any external 3Dixel installation.');
}

if (require.main === module) {
  try {
    main(process.argv.slice(2));
  } catch (error) {
    console.error(`Setup failed: ${error.message}`);
    process.exitCode = 1;
  }
}

module.exports = { parseOptions, isWorkspace };
