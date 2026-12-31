# Code signing policy

Gore Client does not have a Windows code signing certificate yet. We are applying to [SignPath Foundation](https://signpath.org), which signs open source projects for free. If they accept us, releases will be signed like this:

> Free code signing provided by [SignPath.io](https://about.signpath.io), certificate by [SignPath Foundation](https://signpath.org)

Until this page says otherwise, the downloads are not signed and Windows may show an unknown publisher.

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

The full [privacy policy](https://goreclient.com/privacy) lists everything Gore Client sends, who can see it, how long it is kept and how to turn it off. Your Microsoft sign-in is never sent to our services.

Gore Client also connects to services by others, which have their own privacy policies:

- [Microsoft, Xbox and Minecraft](https://privacy.microsoft.com/privacystatement) to sign you in and to download the game
- [Modrinth](https://modrinth.com/legal/privacy), Fabric, OrnitheMC, Legacy Fabric and [GitHub](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement) for libraries, mods and Java
- [texturepacks.gg](https://texturepacks.gg/privacy) when you browse packs online
- OptiFine's cape server, to show OptiFine capes. You can turn this off
- [Discord](https://discord.com/privacy) on your own PC, to show your status. You can turn this off
- The Minecraft servers you join

## Removing Gore Client

There is no installer. Delete `GoreClient.exe` and the folder `%LOCALAPPDATA%\GoreClient-Friends`. From version 0.1.41 on, the folder is `%USERPROFILE%\.goreclient`. It also holds your worlds, screenshots, packs and settings, so copy what you want to keep first.
