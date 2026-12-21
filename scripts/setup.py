"""Set up an InfinityEngine development workspace from the packaged sources."""

import argparse
import json
import os
import re
import shlex
import shutil
import subprocess
import sys
import tomllib
from pathlib import Path

SOURCE = Path(__file__).resolve().parents[1]
INSTALL = Path("modules/core/tools/infinity/install.py")
MCFLOW = "https://github.com/LadonON/mcflow/archive/refs/tags/v0.1.0.zip"
AGENTS = {"codex": "Codex", "claude": "Claude Code", "other": "Other / local CLI", "both": "Codex and Claude Code"}


def is_workspace(path):
    return (path / "mcflow.toml").is_file() and (path / INSTALL).is_file()


def select_project(args, ask):
    current = Path.cwd()
    root = args.dir.resolve() if args.dir else current if is_workspace(current) else None
    existing = is_workspace(root) if root else False
    default_name = "InfinityEngine"
    if existing:
        config = tomllib.loads((root / "mcflow.toml").read_text(encoding="utf-8"))
        default_name = config["project"]["name"]
    elif root:
        default_name = root.name

    name = args.name if args.name is not None else ask("Project name", default=default_name)
    if not name.strip() or any(ord(char) < 32 or ord(char) == 127 for char in name):
        raise ValueError("Enter a project name without control characters.")
    if root is None:
        if (re.search(r'[<>:"/\\|?*]', name) or name.endswith((" ", "."))
                or re.fullmatch(r"(?i:CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])", name.partition(".")[0])):
            raise ValueError("Use a valid folder name or pass --dir to choose a separate folder.")
        root = current / name
    if os.path.lexists(root) and not is_workspace(root):
        raise ValueError(f"{root} already exists. Choose a new folder or an InfinityEngine workspace.")
    return root, name


def copy_workspace(root, name):
    if (SOURCE / ".git").exists() or not is_workspace(SOURCE):
        raise ValueError("The setup archive is missing the workspace. Use the npx command in README.md.")
    root.mkdir(parents=True)
    try:
        shutil.copytree(
            SOURCE, root, dirs_exist_ok=True,
            ignore=shutil.ignore_patterns(".git", ".venv", ".mcflow", "node_modules", "__pycache__", ".gradle", "build"),
        )
        # npm renames .gitignore when it extracts a package with no .npmignore.
        npm_ignore = root / ".npmignore"
        git_ignore = root / ".gitignore"
        if not git_ignore.exists() and npm_ignore.is_file():
            shutil.copyfile(npm_ignore, git_ignore)
            npm_ignore.unlink()
        set_project_name(root, name)
    except (OSError, ValueError, KeyboardInterrupt):
        shutil.rmtree(root, ignore_errors=True)
        raise


def set_project_name(root, name):
    config = root / "mcflow.toml"
    original = config.read_text(encoding="utf-8")
    if tomllib.loads(original)["project"]["name"] == name:
        return
    updated, count = re.subn(
        r"(?m)(^\[project\][^\S\n]*\n(?:[^\[\n][^\n]*\n|\n)*?^[ \t]*name[ \t]*=[ \t]*)[^\n]+",
        lambda match: match[1] + json.dumps(name, ensure_ascii=False), original, count=1,
    )
    if not count or tomllib.loads(updated)["project"]["name"] != name:
        raise ValueError(f"Could not update the project name in {config}.")
    config.write_text(updated, encoding="utf-8")


def install_tools(console, root, target):
    windows = os.name == "nt"
    venv = root / ".venv"
    bin_dir = venv / ("Scripts" if windows else "bin")
    python = bin_dir / ("python.exe" if windows else "python")
    mcflow = bin_dir / ("mcflow.exe" if windows else "mcflow")
    env = os.environ | {"PATH": str(bin_dir) + os.pathsep + os.environ.get("PATH", "")}

    def run(label, command):
        with console.status(label, spinner="dots"):
            completed = subprocess.run(command, cwd=root, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        output = completed.stdout.decode(errors="replace").strip()
        if completed.returncode:
            raise RuntimeError(f"{label} failed (exit {completed.returncode}).\n{output}")
        console.print(f"[green]OK[/green]  {label}")
        if INSTALL in command:
            for line in output.splitlines():
                if line.startswith("Warning: "):
                    console.print(line, style="yellow", markup=False, highlight=False, emoji=False)

    if not python.is_file():
        run("Creating the project Python environment", [sys.executable, "-m", "venv", venv])
    run("Installing mcflow, Pillow and NumPy", [python, "-m", "pip", "install", "Pillow", "numpy", MCFLOW])
    run("Installing indexing tools", [mcflow, "tools", "install", "--dir", bin_dir])
    run(f"Configuring {AGENTS[target]}", [python, INSTALL, "--to", bin_dir, "--target", target])


def startup_steps(root, target):
    if os.name == "nt":
        cd = "Set-Location -LiteralPath '" + str(root).replace("'", "''") + "'"
        activate = r".\.venv\Scripts\Activate.ps1"
    else:
        cd = "cd " + shlex.quote(str(root))
        activate = ". .venv/bin/activate"
    steps = [
        f"Open the workspace and check your tools\n{cd}\n{activate}\ninfinity doctor",
        "Put your Paper 26.3 JAR in server/ and run\ninfinity server setup",
        "Read https://aka.ms/MinecraftEULA. If you accept it, run\n"
        "infinity server setup --accept-eula\ninfinity client install",
        "Launch the matching Fabric installation from your Minecraft launcher.",
    ]
    if target != "other":
        agent = "Codex or Claude Code" if target == "both" else AGENTS[target]
        steps.append(f"Open the workspace in {agent} when you're ready to build.")
    return "\n\n".join(f"{number}. {step}" for number, step in enumerate(steps, start=1))


def main():
    parser = argparse.ArgumentParser(prog="infinityengine-setup", description=__doc__)
    parser.add_argument("--dir", type=Path, help="workspace folder")
    parser.add_argument("--name", help="project name")
    parser.add_argument("--target", choices=AGENTS, help="coding agent")
    args = parser.parse_args()

    from rich.console import Console
    from rich.panel import Panel
    from rich.prompt import Prompt
    from rich.text import Text

    console = Console()

    def ask(label, *, default, choices=None):
        if not sys.stdin.isatty():
            return default
        return Prompt.ask(label, default=default, choices=choices, console=console)

    console.print(Panel("Create a workspace for Paper plugins, mobs and resource packs.", title="InfinityEngine",
                        border_style="bright_cyan"))
    root, name = select_project(args, ask)
    saved_target = root / ".mcflow/infinity-target"
    default = saved_target.read_text(encoding="utf-8").strip() if saved_target.is_file() else "codex"
    if not args.target and sys.stdin.isatty():
        for key, label in AGENTS.items():
            console.print(f"  [cyan]{key:7}[/cyan] {label}")
    target = args.target or ask("Primary agent", default=default if default in AGENTS else "codex", choices=list(AGENTS))
    console.print(Text(str(root), style="bold"))
    if not is_workspace(root):
        with console.status("Copying the workspace from the setup archive"):
            copy_workspace(root, name)
    else:
        set_project_name(root, name)
    install_tools(console, root, target)
    console.print(Panel(Text(startup_steps(root, target)), title="Next steps", border_style="bright_cyan"))


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, RuntimeError) as error:
        sys.exit(f"Setup failed: {error}")
    except (EOFError, KeyboardInterrupt):
        sys.exit("Setup cancelled.")
