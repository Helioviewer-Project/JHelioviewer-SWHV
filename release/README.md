# Release packaging

`ant -f release/build.xml installers` builds the application, stages it in
`release/bin` and runs `install4jc` once on
[JHelioviewer-build.install4j](install4j/JHelioviewer-build.install4j). It
writes six media files, `updates.xml`, and checksums to `release/install4j/builds`.

- macOS x64 and ARM64 DMGs
- Windows x64 and ARM64 installers with a bundled JBR 25
- Linux x64 and ARM64 `.tar.gz` archives with a bundled JBR. Extract the archive
  and run `JHelioviewer/bin/JHelioviewer`. The archives leave out the install4j
  launcher, which keeps a JVM cache in `~/.cache/install4j`, and ship
  [linux/JHelioviewer](install4j/linux/JHelioviewer), which starts the bundled
  JBR directly. Keep its VM parameters in sync with the install4j launcher.

Each package filename includes its OS and architecture before the extension.
The Windows x64 and ARM64 installers use distinct media IDs in `updates.xml`
(`150` and `1007`). For a manual upgrade, use the installer that matches the
installed architecture.

JHV loads its own native libraries and FFmpeg from `classes/jhv/<platform>/`
and built-in SPICE kernels from `classes/kernels/`. On macOS, the checked-in
universal Metal host is installed in `classes/natives-macos/`. Keep these
files alongside the application JAR. User kernels still load last.

Build on macOS with JDK 25, Ant, the Xcode command-line tools, and install4j.
Ant prompts for the macOS keystore password before a signed build. For an
unattended build, set `JHV_MAC_KEYSTORE_PASSWORD` in the environment.

Optional properties

- `-Dunsigned=true` skips macOS signing and notarization, for test builds.
- `-Dinstallers.dir=DIR` directs the media files to a different directory.
- `-Dinstall4j.home=DIR` selects another install4j installation.

For an isolated test build, run this command from a separate checkout with the
Git LFS files downloaded.

```sh
ant -f release/build.xml installers -Dunsigned=true \
    -Dinstallers.dir=/absolute/path/to/test-media
```
