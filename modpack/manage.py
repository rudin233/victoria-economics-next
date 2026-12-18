"""Prepare an isolated instance from the reviewed release locks. Never launches Minecraft."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import tempfile
import tomllib
from urllib.parse import urlsplit
from urllib.request import Request, urlopen
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
LOCAL_RUN = ROOT / "run"
PROFILES = {
    "base": (),
    "foundation": ("foundation",),
    "finance": ("foundation", "stable"),
    "industry": ("foundation", "industry"),
    "stable": ("foundation", "industry", "stable"),
    "vehicles": ("foundation", "industry", "vehicles"),
    "openmap": ("foundation", "industry", "openmap"),
}


def profile_files(profile, side):
    group = PROFILES[profile]
    for lock in ("stable", "experiments"):
        manifest = json.loads((ROOT / "manifests" / f"{lock}.json").read_text(encoding="utf-8"))
        for file in manifest["files"]:
            if file["stage"] in group and (side == "both" or side in file["sides"]):
                yield file


def verify_file(path, expected, algorithm="sha512"):
    with path.open("rb") as source:
        actual = hashlib.file_digest(source, algorithm).hexdigest()
    if actual != expected:
        raise ValueError(f"Checksum mismatch: {path}")


def download(file, target):
    url = file["url"]
    if urlsplit(url).scheme != "https" or urlsplit(url).hostname != "cdn.modrinth.com":
        raise ValueError(f"URL is outside the official CDN: {url}")
    request = Request(url, headers={"User-Agent": "VictoriaEconomics/INIT-08 (pack installer)"})
    with urlopen(request, timeout=90) as connection:
        destination = urlsplit(connection.geturl())
        if destination.scheme != "https" or destination.hostname != "cdn.modrinth.com":
            raise ValueError("Unexpected redirect away from the official CDN")
        with target.open("xb") as output:
            shutil.copyfileobj(connection, output)
    verify_file(target, file["sha512"])


def add_local_jar(files, source, mod_id):
    if source is None:
        return
    with ZipFile(source) as archive:
        metadata = archive.read("META-INF/neoforge.mods.toml").decode()
        ids = {mod["modId"] for mod in tomllib.loads(metadata)["mods"]}
        if ids != {mod_id}:
            raise ValueError(f"{source} does not contain the expected mod {mod_id}")
    if source.name in files:
        raise ValueError(f"Duplicate filename: {source.name}")
    files[source.name] = source


def configure_local_server(instance):
    """Apply only the two local authentication settings to an existing, stopped test server."""
    path = instance / "server.properties"
    if path.is_symlink():
        raise ValueError(f"Refusing linked server settings: {path}")
    if not path.exists():
        instance.mkdir(parents=True, exist_ok=True)
        with path.open("xb") as output:
            output.write((ROOT / "config/local-server/server.properties").read_bytes())
        return

    original = updated = path.read_bytes()
    newline = b"\r\n" if b"\r\n" in original else b"\n"
    for key in (b"online-mode", b"enforce-secure-profile"):
        # Minecraft writes one property per line. Keep comments, encoding and other settings intact.
        pattern = rb"(?m)^[ \t]*" + key + rb"(?=[ \t:=\r\n]|\Z)[^\r\n]*"
        setting = key + b"=false"
        updated, count = re.subn(pattern, setting, updated)
        if not count:
            if updated and not updated.endswith(b"\n"):
                updated += newline
            updated += setting + newline
    if updated != original:
        with tempfile.NamedTemporaryFile(dir=instance, delete=False) as tmp:
            staged = Path(tmp.name)
            tmp.write(updated)
        try:
            staged.replace(path)
        finally:
            staged.unlink(missing_ok=True)


def install(args):
    selected = list(profile_files(args.profile, args.side))
    expected = {f["file"]: f for f in selected}
    if len(expected) != len(selected) or any(Path(n).name != n for n in expected):
        raise ValueError("Unsafe or duplicate locked filenames")
    mods = args.instance / "mods"
    local = {}
    if args.probe_jar is not None and not any("ldlib2" in file["mods"] for file in selected):
        raise ValueError("The acceptance probe requires a profile containing LDLib2")
    add_local_jar(local, args.ve_jar, "victoria_economics")
    add_local_jar(local, args.probe_jar, "ve_init08_probe")
    if local.keys() & expected.keys():
        raise ValueError("The local and upstream JAR names overlap")
    active = {p.name for p in mods.iterdir() if p.suffix.lower() == ".jar"} if mods.exists() else set()
    if extra := active - expected.keys() - local.keys():
        raise ValueError(f"Use a separate instance for this profile. Extra JARs: {sorted(extra)}")

    # Verify every source before touching the instance. Keep existing files only if they match byte for byte.
    overlays = {}
    if "squaremap-neoforge-mc1.21.1-1.3.2.jar" in expected:
        overlays[args.instance / "squaremap" / "config.yml"] = ROOT / "config" / "squaremap" / "config.yml"
    with tempfile.TemporaryDirectory(prefix="ve-init08-") as directory:
        writes = dict(overlays)
        for file in selected:
            dest = mods / file["file"]
            if dest.exists():
                verify_file(dest, file["sha512"])
                continue
            staged = Path(directory) / file["file"]
            if args.cache is not None and (args.cache / file["file"]).is_file():
                shutil.copyfile(args.cache / file["file"], staged)
                verify_file(staged, file["sha512"])
            else:
                download(file, staged)
            writes[dest] = staged
        for name, source in local.items():
            writes[mods / name] = source
        pending = {}
        for target, source in writes.items():
            if target.exists():
                with source.open("rb") as expected_file:
                    verify_file(target, hashlib.file_digest(expected_file, "sha512").hexdigest())
            else:
                pending[target] = source
        for target, source in pending.items():
            target.parent.mkdir(parents=True, exist_ok=True)
            with source.open("rb") as input_file, target.open("xb") as output:
                shutil.copyfileobj(input_file, output)
        if args.side == "server" and LOCAL_RUN in args.instance.resolve().parents:
            configure_local_server(args.instance)
        print(f"{args.profile}/{args.side}: verified {len(selected)} upstream files, copied {len(pending)} files.")


def fetch(profile, side, cache):
    cache.mkdir(parents=True, exist_ok=True)
    for file in profile_files(profile, side):
        target = cache / file["file"]
        if target.exists():
            verify_file(target, file["sha512"])
            continue
        with tempfile.TemporaryDirectory(dir=cache, prefix=".download-") as directory:
            staged = Path(directory) / file["file"]
            download(file, staged)
            with staged.open("rb") as source, target.open("xb") as output:
                shutil.copyfileobj(source, output)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("list", "fetch", "install", "local-server"))
    parser.add_argument("--profile", default="finance", choices=PROFILES,
                        help="Development profile (default: %(default)s)")
    parser.add_argument("--side", choices=("client", "server", "both"))
    parser.add_argument("--instance", type=Path)
    parser.add_argument("--cache", type=Path, help="Optional directory of previously downloaded locked JARs.")
    parser.add_argument("--ve-jar", type=Path)
    parser.add_argument("--probe-jar", type=Path)
    args = parser.parse_args()
    if args.action != "local-server" and args.side is None:
        parser.error("--side is required for list, fetch and install")
    if args.action == "list":
        for file in profile_files(args.profile, args.side):
            print(f"{file['file']}  SHA-512 {file['sha512']}")
        return
    try:
        if args.action == "local-server":
            if args.instance is None or args.side not in (None, "server"):
                parser.error("local-server requires --instance pointing to a stopped local test server")
            configure_local_server(args.instance)
        elif args.action == "fetch":
            if args.cache is None:
                parser.error("--cache is required for fetch")
            fetch(args.profile, args.side, args.cache)
        else:
            if args.instance is None or args.side == "both":
                parser.error("install requires --instance and one physical side")
            install(args)
    except (OSError, ValueError) as failure:
        parser.exit(1, f"{failure}\n")


if __name__ == "__main__":
    main()
