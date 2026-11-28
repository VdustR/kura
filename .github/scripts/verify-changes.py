"""Run the full suite or verify changed source files and their consumers."""
import argparse
from pathlib import Path
import re
import subprocess

FULL = ["spotlessCheck", "lintDebug", "assembleDebug", "test"]


def tasks_for(paths):
    modules = {}
    for pattern in ("app", "core/*", "feature/*", "source/*"):
        for build in Path(".").glob(f"{pattern}/build.gradle.kts"):
            modules[build.parent.as_posix()] = build
    changed = set()
    for path in paths:
        module, separator, _ = path.partition("/src/")
        if not separator or module not in modules:
            return FULL
        changed.add(module)
    if not changed:
        return FULL

    # Kura declares all module edges as project(":group:name") in module build files.
    # If a new dependency syntax appears, keep the full verification suite.
    consumers = {name: set() for name in modules}
    android = set()
    for module, build in modules.items():
        contents = build.read_text()
        dependencies = re.findall(r'project\("(:[\w:-]+)"\)', contents)
        if contents.count("project(") != len(dependencies) or "projects." in contents:
            return FULL
        if "libs.plugins.android." in contents:
            android.add(module)
        for dependency in dependencies:
            source = dependency[1:].replace(":", "/")
            if source not in modules:
                return FULL
            consumers[source].add(module)
    pending = list(changed)
    while pending:
        for dependent in consumers[pending.pop()] - changed:
            changed.add(dependent)
            pending.append(dependent)
    tasks = ["spotlessCheck"]
    for module in sorted(changed):
        prefix = ":" + module.replace("/", ":") + ":"
        tasks.append(prefix + "test")
        if module in android:
            tasks.append(prefix + "lintDebug")
    if "app" in changed:
        tasks.append(":app:assembleDebug")
    return tasks


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("base")
    args = parser.parse_args()
    # Include both sides of moves, including moves between modules.
    changes = subprocess.check_output(["git", "diff", "--no-renames", "--name-only", "-z",
                                       args.base, "HEAD"]).decode().split("\0")
    if "version.properties" in changes:
        previous = subprocess.run(["git", "show", f"{args.base}:version.properties"],
                                  capture_output=True, text=True)
        # The first public release follows the signed 0.1.0 build (version code 1).
        old = previous.stdout if previous.returncode == 0 else "versionName=0.1.0\nversionCode=1"
        def version_pair(text):
            fields = dict(line.split("=", 1) for line in text.splitlines() if line.strip())
            if not re.fullmatch(r"(0|[1-9]\d*)(\.(0|[1-9]\d*)){2}", fields["versionName"]):
                raise ValueError("Expected a three-part release version")
            return tuple(map(int, fields["versionName"].split("."))), int(fields["versionCode"])
        old_name, old_code = version_pair(old)
        name, code = version_pair(Path("version.properties").read_text())
        if name <= old_name or not old_code < code <= 2100000000:
            raise ValueError("Both the release version and Android version code must increase")
    tasks = tasks_for(filter(None, changes))
    print("Gradle tasks:", *tasks, flush=True)
    subprocess.run(["./gradlew", *tasks], check=True)
