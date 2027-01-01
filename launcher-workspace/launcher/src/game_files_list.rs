// Written by apply.py from the files themselves.
pub(crate) static VULKAN: GameFile = GameFile::new("gore-vulkan.jar", "3b50a7199d2eb4b9d4b2a15c57a050c66a97f3ffb64ae4f2b59fcc6a707bd63f", 3348364);
pub(crate) static PACKS: GameFile = GameFile::new("packs-1.2.0+ornithe-1.8.9.jar", "74751f13cb5957e215fe14db23643ceca30074f4587d58ef8dc5d7e7653844fd", 627461);
pub(crate) static CLIENT_1710: GameFile = GameFile::new("gore-client-1710.jar", "a498fbadb6da00a29b3bc7b2f4b18d86bf60f40797d4909bc900a320190aeef6", 4959546);
pub(crate) static RENDERER_1710: GameFile = GameFile::new("gore-celeritas-1710.jar", "6fcb9b2ed6d0ebc9020f54bce3d8c486ef88818039cb724df58922e95e2dd671", 2335455);
pub(crate) static BRIDGE_1710: GameFile = GameFile::new("gore-pylon-abi-1710.jar", "c17a9e0f17a84a374b7fbcd4e0c1d6ec0a6e071a1b5da4063fef90cd7f5bcc98", 2933);
static ALL: [&GameFile; 5] = [&VULKAN, &PACKS, &CLIENT_1710, &RENDERER_1710, &BRIDGE_1710];
pub(crate) const CLIENT_189_SHA256: &str = "9c8185c996d4e37492f4445a84752bd783292f9aaa87f51384c0e936c7eb0829";
