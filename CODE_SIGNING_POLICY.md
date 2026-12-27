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
- **Discord** on your own PC, to show your status. You can turn this off.
- The Minecraft servers you join.

Your sign-in is never sent to our services.

## Removing Gore Client

There is no installer. Delete `GoreClient.exe` and the folder `%LOCALAPPDATA%\GoreClient-Friends`. That folder also holds your worlds, screenshots, packs and settings, so copy what you want to keep first.
