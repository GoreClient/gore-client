# Code signing policy

Gore Client does not have a Windows code signing certificate yet. This page says how releases are made and checked today. When there is a certificate, it will be named here.

## Releases

The Windows programs, `GoreClient.exe` and the launcher it starts, are built from the source code in this repository. The only official download is on [goreclient.com](https://goreclient.com).

Updates are already signed with our own key. `GoreClient.exe` checks that signature and the SHA-256 of every file before it installs an update, and refuses anything that does not match. Windows does not know this key, so it still shows its warning on the first start.

## Team

| Role | Who |
| --- | --- |
| Author | [129_](https://github.com/GoreClient) |
| Reviewer | [129_](https://github.com/GoreClient) |
| Approves releases | [129_](https://github.com/GoreClient) |

Code from other people is read by the reviewer before it goes in. Every release needs the approval of 129_.

## Privacy

Gore Client connects to:

- **Microsoft, Xbox and Minecraft** to sign you in and to download the game.
- **Fabric, OrnitheMC, Legacy Fabric and Modrinth** for libraries and mods.
- **texturepacks.gg** when you browse packs online, see [their privacy page](https://texturepacks.gg/privacy).
- **updates.goreclient.com** for updates.
- **Our cape service** (hosted by Supabase). It gets your Minecraft account ID, your cape, and scrambled codes for the server you are on and the players near you, so that others can see your cape. It does not get the server's address.
- **Our party service** (party.goreclient.com), if the party mod is on and you use parties or allow invites. It gets your account ID and name. In a party it also passes your party chat, pings and position to the members.
- **Our live cape list** (also party.goreclient.com) while you are on a server. It gets your account ID, your cape and a scrambled code for the server, so that Gore players there see each other's capes at once. It is not stored.
- **Support info** (also party.goreclient.com), once each time you start the game. It gets your Minecraft name and ID, game version, mods, video settings, PC specs (graphics card, processor, memory, Windows, screen) and your last crash report if there is one. Only Gore staff can see it. Your IP address is not saved, and it is deleted 30 days after you last played. The game tells you before it sends anything. You can turn it off in Right Shift, Controls, which also deletes it.
- **OptiFine's cape server** (s.optifine.net). It gets the names of the players you see, and your own, to load their OptiFine capes. The connection is not encrypted, because their server does not offer it. You can turn this off with the OptiFine capes mod.
- **Discord** on your own PC, to show your status. You can turn this off.
- The Minecraft servers you join.

Your sign-in is never sent to our services.

## Removing Gore Client

There is no installer. Delete `GoreClient.exe` and the folder `%LOCALAPPDATA%\GoreClient-Friends`. That folder also holds your worlds, screenshots, packs and settings, so copy what you want to keep first.
