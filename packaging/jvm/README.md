# JVM distribution

The fat JAR contains compiled Java 21 application classes, the launcher bridge and runtime dependencies (including SQLite native libraries and service descriptors). It does not embed Java source files, the web directory or a Java runtime.

Download both `edupixel.jar` and `edupixel-public.zip` from the same prerelease, extract the ZIP alongside the JAR (creating `public/`), and run from that directory with Java 21 or later:

```sh
java -jar edupixel.jar
```

The normal server entry point and default port 8080 are unchanged. Both Windows portable launchers use the same JAR with the three-argument lifecycle bridge and embed the assets and their architecture-specific runtime.

## CI and releases

`prerelease.yml` is the central pipeline. Android ARM64/Bionic, native Windows x64 and the fat JAR are built independently from the same commit. Only after the fat JAR passes its packaged application smoke test do the x86 and x64 launchers independently download it, verify it and bundle it in parallel. After every target passes, the pipeline publishes one uniquely tagged experimental prerelease with separate downloadable files and a common SHA256SUMS manifest. Failed builds keep their available Actions artifacts without creating a partial prerelease.
