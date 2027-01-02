# Gore Client Beta

A free Minecraft client for 1.8.9 and 1.7.10, built for FPS. It's in beta, so expect some bugs. You can report them here or in the [Discord](https://discord.gg/gsPv4pDJqt). Website: [goreclient.com](https://goreclient.com)

This repository holds the source of what players run, version 0.1.44. The renderer has its own repository: **[Velox](https://github.com/GoreClient/velox)**. It is also linked here as the `velox` folder.

## Download

**[Get the Gore Client beta for Windows](https://goreclient.com)**. Open it and press Launch. It updates itself.

Gore Client isn't code-signed yet, so Windows may show a blue "Windows protected your PC" window with an unknown publisher. Click **More info**, then **Run anyway**. Only do this for the download from goreclient.com. See the [code signing policy](CODE_SIGNING_POLICY.md).

## What is where

| Folder | What it is |
| --- | --- |
| `client-1.8.9` | The 1.8.9 client (Java) |
| `client-1.7.10` | The 1.7.10 client (Java) |
| `pylon-abi-1.7.10` | A small mod the launcher adds to 1.7.10: shader calls that Pylon does not have (Java) |
| `launcher-workspace` | The launcher and its updater (Rust) |
| `velox` | The renderer, a link to its own repository |

To get everything at once:

```
git clone --recurse-submodules https://github.com/GoreClient/gore-client
```

## Building the clients

You need JDK 25. Gradle downloads the rest, including Minecraft itself.

```
cd client-1.8.9
./gradlew :client:remapJar

cd ../client-1.7.10
./gradlew remapJar

cd ../pylon-abi-1.7.10
./gradlew remapJar
```

The jars land in `build/libs`.

## Building the launcher

You need the Rust version named in `launcher-workspace/rust-toolchain.toml`. The launcher is built with the `x86_64-pc-windows-msvc` target, so it needs Microsoft's C++ build tools and the Windows SDK, with `rc.exe` on the path. The updater is built with the `x86_64-pc-windows-gnullvm` target and LLVM-MinGW. `launcher/build.rs` says which variables must point at it.

The game files are not inside the launcher. It downloads them and checks each one against a fixed SHA-256 from `launcher/src/game_files_list.rs`, so nothing has to be put in place first. The updater and the launcher both need `RUSTFLAGS` set to `-C target-feature=+crt-static`.

```
cargo build --release --locked --target x86_64-pc-windows-msvc --bin gore --features gore-bootstrap-owner-release,gore-built-in-packs,gore-1710-celeritas-preview,gore-public-cosmetics-rollout
```

Players from before 0.1.14 read an older update feed with older file names. `friends-feed.patch` holds the few lines that differ for them.

The updater, `GoreClient.exe`:

```
cargo build --release --locked --target x86_64-pc-windows-gnullvm --bin GoreClient --features gore-bootstrap-owner-release
```

If you use your own build of a jar, change its hash in the launcher source too. Updates are signed with a private key that is not here, so your own build does not replace an installed Gore Client.

## Not included

- Minecraft. You need your own copy.
- The signing key and the online services behind capes and parties.

## Automatic builds

GitHub Actions builds the clients, the launcher and the updater from this source on every push. See [the workflow](.github/workflows/build.yml). These builds are for checking the source. The download for players is on [goreclient.com](https://goreclient.com).

## License

Gore Client is free software under the [GNU General Public License 3.0](LICENSE). You can use, change and share it. If you share a changed version, share its source under the same license.

Parts by other people keep their own licenses. See [CREDITS.md](CREDITS.md) and [NOTICES.txt](NOTICES.txt).

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
