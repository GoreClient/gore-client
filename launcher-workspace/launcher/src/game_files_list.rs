// Written by apply.py from the files themselves.
pub(crate) static VULKAN: GameFile = GameFile::new("gore-vulkan.jar", "cddc472faf27caf5c47c8d89d2b23a1c3ad2593c482cedb04ec7c06076f245cc", 3352227);
pub(crate) static PACKS: GameFile = GameFile::new("packs-1.2.0+ornithe-1.8.9.jar", "74751f13cb5957e215fe14db23643ceca30074f4587d58ef8dc5d7e7653844fd", 627461);
pub(crate) static CLIENT_1710: GameFile = GameFile::new("gore-client-1710.jar", "7e20f59fcbdc82797861813d2e9748a1fa2e6e7095548d0a582194ebac8b0359", 5327689);
pub(crate) static RENDERER_1710: GameFile = GameFile::new("gore-celeritas-1710.jar", "6fcb9b2ed6d0ebc9020f54bce3d8c486ef88818039cb724df58922e95e2dd671", 2335455);
pub(crate) static BRIDGE_1710: GameFile = GameFile::new("gore-pylon-abi-1710.jar", "c17a9e0f17a84a374b7fbcd4e0c1d6ec0a6e071a1b5da4063fef90cd7f5bcc98", 2933);
static ALL: [&GameFile; 5] = [&VULKAN, &PACKS, &CLIENT_1710, &RENDERER_1710, &BRIDGE_1710];
pub(crate) const CLIENT_189_SHA256: &str = "927a958aaa5eeacc2b6ef2fa6c804f15d02d47d12f72a579ebd5ec482f249191";
