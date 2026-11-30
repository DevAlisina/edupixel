"""Assemble compiled classes and runtime dependencies into one executable JAR."""
import argparse
from pathlib import Path
import re
import zipfile

def write_entry(jar, name, data):
    entry = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
    entry.create_system = 3
    entry.external_attr = 0o100644 << 16
    jar.writestr(entry, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=6)

def fat_jar(classes, lib, output):
    entries = {}
    services = {}
    for jar in sorted(lib.glob("*.jar")):
        with zipfile.ZipFile(jar) as archive:
            for item in archive.infolist():
                name = item.filename
                if item.is_dir() or name == "META-INF/MANIFEST.MF" or name.endswith("module-info.class"):
                    continue
                if re.fullmatch(r"META-INF/(?:[^/]+\.(?:SF|RSA|DSA|EC)|SIG-[^/]+|INDEX.LIST)", name, re.I):
                    continue
                if name.endswith(".java"):
                    continue
                data = archive.read(item)
                if name.startswith("META-INF/services/"):
                    providers = services.setdefault(name, set())
                    providers.update(line.split("#", 1)[0].strip() for line in data.decode("utf-8").splitlines())
                    continue
                if name in entries and entries[name] != data:
                    raise ValueError(f"Conflicting dependency entry: {name} ({jar.name})")
                entries[name] = data
    for name, providers in services.items():
        entries[name] = ("\n".join(sorted(providers - {""})) + "\n").encode("utf-8")
    for path in sorted(classes.rglob("*.class")):
        name = path.relative_to(classes).as_posix()
        if name in entries:
            raise ValueError(f"Duplicate application class: {name}")
        entries[name] = path.read_bytes()
    required = {"PortableMain.class", "Main.class", "org/sqlite/native/Windows/x86/sqlitejdbc.dll",
                "META-INF/services/java.sql.Driver"}
    if not required <= entries.keys():
        raise ValueError(f"Missing JAR entries: {required - entries.keys()}")
    output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as jar:
        write_entry(jar, "META-INF/MANIFEST.MF",
                     "Manifest-Version: 1.0\r\nMain-Class: PortableMain\r\nMulti-Release: true\r\n\r\n")
        for name, data in sorted(entries.items()):
            write_entry(jar, name, data)
    with zipfile.ZipFile(output) as jar:
        if jar.testzip() is not None:
            raise ValueError("Corrupt fat JAR")
    print(f"Packaged {len(entries)} JAR entries")

def thin_bundle(classes, lib, output):
    """Package the same compiled classes with unmodified dependency JARs."""
    dependencies = sorted(lib.glob("*.jar"))
    if not dependencies or any(not re.fullmatch(r"[a-zA-Z0-9._-]+\.jar", p.name) for p in dependencies):
        raise ValueError("Invalid dependency names or missing dependencies")
    # Manifest continuation lines start with a space; keep the line length <= 72 bytes.
    class_path = "Class-Path: " + " ".join("lib/" + p.name for p in dependencies)
    chunks = [class_path[:70]]
    rest = class_path[70:]
    while rest:
        chunks.append(" " + rest[:69])
        rest = rest[69:]
    manifest = "Manifest-Version: 1.0\r\nMain-Class: PortableMain\r\n" + "\r\n".join(chunks) + "\r\n\r\n"
    import io
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as jar:
        write_entry(jar, "META-INF/MANIFEST.MF", manifest.encode("ascii"))
        for path in sorted(classes.rglob("*.class")):
            write_entry(jar, path.relative_to(classes).as_posix(), path.read_bytes())
    output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(output, "w") as bundle:
        write_entry(bundle, "edupixel.jar", buffer.getvalue())
        for dependency in dependencies:
            write_entry(bundle, "lib/" + dependency.name, dependency.read_bytes())


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("classes", type=Path)
    parser.add_argument("lib", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--thin-output", type=Path)
    args = parser.parse_args()
    fat_jar(args.classes, args.lib, args.output)
    if args.thin_output:
        thin_bundle(args.classes, args.lib, args.thin_output)
