"""Build with an installed Minecraft 1.21.1 NeoForge instance, a JDK 21+ and the two dependency JARs."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
import tomllib
import zipfile

ROOT = Path(__file__).resolve().parent
RESOURCES = ROOT / "src/main/resources"


def read_profiles(minecraft, profile):
    """Resolve both self-contained launcher profiles and versions inheriting vanilla."""
    profiles = []
    seen = set()
    while profile:
        if profile in seen:
            raise ValueError(f"Circular version inheritance at {profile}")
        seen.add(profile)
        metadata = minecraft / "versions" / profile / f"{profile}.json"
        data = json.loads(metadata.read_text(encoding="utf-8-sig"))
        profiles.append(data)
        profile = data.get("inheritsFrom")
    return profiles


def classpath(minecraft, profile, diegesis, cookery):
    profiles = read_profiles(minecraft, profile)
    flags = {}
    for data in reversed(profiles):
        game_args = data.get("arguments", {}).get("game", [])
        flags.update((key, value) for key, value in zip(game_args, game_args[1:])
                     if isinstance(key, str) and key.startswith("--fml.") and isinstance(value, str))
    try:
        neo_version = flags["--fml.neoForgeVersion"]
        mc_version = flags["--fml.mcVersion"]
        neoform_version = flags["--fml.neoFormVersion"]
    except KeyError as error:
        raise ValueError(f"Profile {profile} has no {error.args[0]}. Select an installed NeoForge profile.") from error
    if mc_version != "1.21.1":
        raise ValueError(f"Profile {profile} uses Minecraft {mc_version}. This project targets 1.21.1.")

    libraries = minecraft / "libraries"
    neo = libraries / "net/neoforged/neoforge" / neo_version
    mapping = f"{mc_version}-{neoform_version}"
    required = [neo / f"neoforge-{neo_version}-client.jar",
                neo / f"neoforge-{neo_version}-universal.jar",
                libraries / "net/minecraft/client" / mapping / f"client-{mapping}-srg.jar"]
    for jar in required:
        if not jar.is_file():
            raise ValueError(f"Missing {jar}. Install and launch the NeoForge client profile once.")
    for jar in (diegesis, cookery):
        if not jar.is_file():
            raise ValueError(f"Missing dependency {jar}")

    cp = required + [diegesis, cookery]
    for data in profiles:
        for entry in data.get("libraries", []):
            artifact = entry.get("downloads", {}).get("artifact")
            if artifact:
                jar = libraries / artifact["path"]
                if jar.is_file():
                    cp.append(jar)
    return list(dict.fromkeys(cp))


def write_jar(output, classes):
    files = {file.relative_to(folder).as_posix(): file
             for folder in (classes, RESOURCES)
             for file in folder.rglob("*") if file.is_file()}
    license_file = ROOT / "LICENSE"
    if license_file.is_file():
        files["META-INF/LICENSE"] = license_file
    with zipfile.ZipFile(output, "w") as archive:
        for name, path in sorted(files.items()):
            # ZipInfo defaults to a fixed timestamp. Checkout times and OS permissions
            # should not change the artifact produced by an otherwise identical build.
            entry = zipfile.ZipInfo(name)
            entry.create_system = 3
            entry.external_attr = 0o100644 << 16
            archive.writestr(entry, path.read_bytes(), compress_type=zipfile.ZIP_DEFLATED)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--minecraft", required=True, type=Path, help="Launcher .minecraft directory")
    parser.add_argument("--profile", default="1.21.1-NeoForge", help="Installed NeoForge version directory name")
    parser.add_argument("--diegesis", required=True, type=Path)
    parser.add_argument("--cookery", required=True, type=Path)
    parser.add_argument("--javac", default="javac")
    parser.add_argument("--output-dir", type=Path, default=ROOT, help="Directory for the built mod JAR")
    args = parser.parse_args()
    try:
        cp = classpath(args.minecraft, args.profile, args.diegesis, args.cookery)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    with (RESOURCES / "META-INF/neoforge.mods.toml").open("rb") as source:
        mod = tomllib.load(source)["mods"][0]
    name = f"{mod['modId']}-neoforge-1.21.1-{mod['version']}.jar"
    args.output_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=args.output_dir) as dirname:
        temp = Path(dirname)
        classes = temp / "classes"
        classes.mkdir()
        flags = ["--release", "21", "-proc:none", "-encoding", "UTF-8", "-classpath",
                 os.pathsep.join(p.resolve().as_posix() for p in cp), "-d", classes.as_posix()]
        flags += [p.as_posix() for p in sorted((ROOT / "src/main/java").rglob("*.java"))]
        argfile = temp / "javac.args"
        argfile.write_text("\n".join('"' + flag + '"' for flag in flags), encoding="utf-8")
        subprocess.run([args.javac, "-J-Dfile.encoding=UTF-8", "@" + str(argfile)], check=True)
        output = temp / name
        write_jar(output, classes)
        destination = args.output_dir / name
        output.replace(destination)
        print(destination.resolve())


if __name__ == "__main__":
    main()
