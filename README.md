# UWUChat

UWUChat gives a playful and customizable **UwU** style text transformation for your Minecraft server (but yeah, you could actually configure it to whatever text transformation rule you want).

## Requirements and dependencies

UWUChat targets Paper 26.1.2–26.4 on Java 25 and uses Paper's chat and dialog APIs. (Compatibility with Paper 26.4 was checked against build 53 in-game). The chat transformation works with Paper's built-in chat handling and can also work alongside chat formatters.

## How to install

1. Put the UWUChat JAR into your Minecraft server's `plugins/` folder and restart.
2. The UWUChat transformation does not automatically applied to players, if you want players to control their own chance of a transformation trigger, grant the player `uwuchat.setchance.0-100`, or use `/uwuchat setchance [PlayerName] 0-1` to set the chance from 0-100% for that player.
3. Send several ordinary chat messages to see if it works. Run `/uwuchat status` to see the effective chance, or `/uwuchat` to open the player settings panel.

Paper resolves MariaDB Connector/J through its [plugin library loader](https://docs.papermc.io/paper/dev/plugin-yml/#libraries). The first startup may need access to the configured Maven mirror. By default, player settings are stored in SQLite and reward commands are disabled.

## Player commands

| Command | What it does |
| --- | --- |
| `/uwuchat` or `/uwuchat menu` | Open the server's default settings panel. |
| `/uwuchat menu chest` or `/uwuchat menu dialogue` | Open an enabled panel directly. |
| `/uwuchat help` | Show commands and examples. |
| `/uwuchat status` | Show participation, the effective chance, and any active timed chance override. |
| `/uwuchat toggle on` or `/uwuchat toggle off` | Set your personal participation. |
| `/uwuchat setchance 0.6` | Save a 60% chance when your allowed range includes it. The input range is `0` to `1`. |
| `/uwuchat setcolor` | List color choices you can use. |
| `/uwuchat setcolor pastel` | Select the `pastel` color group when you have access. Try `rainbow`, `sunset`, or `default`. |
| `/uwuchat sync` | Show your storage mode and UUID. In MariaDB mode, show the group and immediately refresh your saved profile. |

## Permissions

| Permission | Effect |
| --- | --- |
| `uwu.translate.high`, `uwu.translate.medium`, `uwu.translate.low` | Set the fallback chance. Without a tier or an applicable saved chance, the chance is 0%. |
| `uwuchat.setchance.0-60` | Allow personal chance settings between 0% and 60%, inclusive. Substitute your own bounds. |
| `uwuchat.setchance.*` or `uwuchat.setchance.0-100` | Allow the full personal chance range. |
| `uwuchat.setcolor.<preset>` | Unlock a named color or group, such as `uwuchat.setcolor.sunset` or `uwuchat.setcolor.pastel`. |
| `uwuchat.setcolor.*` | Unlock all personal colors and groups. |
| `uwu.toggle` | Allow the personal toggle, status, and profile sync. Enabled by default. |
| `uwu.bypass` | Keep your messages unchanged by UWUChat. |
| `uwuchat.setchance.overwrite`, `uwuchat.setcolor.overwrite` | Allow staff to set other players' values. Granted to operators by default. |
| `uwu.admin` | Allow configuration reload and configuration sync commands. Granted to operators by default. |

For example, `/uwuchat setchance Chad 0.75 18h` gives Chad a 75% chance for 18 hours. `/uwuchat setcolor Chad rainbow 30m` applies rainbow text color effects for Chad for 30 minutes. Timed overrides expire in real time and the saved preference takes effect again. Staff can omit the duration to change the saved preference itself. The target must be online or already known to the backend by its exact name.

## Configuration

The first startup creates these files under `plugins/UWUChat/`.

| File | Settings |
| --- | --- |
| `config.yml` | Default chances, URL and email protection, storage, and optional console rewards with a per-player cooldown. |
| `transformations.yml` | Detection priority, literal replacements, punctuation variants, and suffixes for English, Simplified Chinese, Traditional Chinese, and Japanese. The default for unclear input is English. |
| `colors.yml` | Default color, solid colors, gradients, weighted groups, GUI icons, and dialog labels. A weighted group picks one preset per transformed message. |
| `gui.yml` | Enable or disable the panels, choose a default panel, and set chest layout and chance step sizes. |
| `lang/` | Edit the included interface messages. Set `lang` in `config.yml` to select a file. |

Run `/uwuchat reload` after editing regular settings. A rejected reload keeps the previous settings. Restart to change the storage mode, database connection, server group, or sync role.

Interface languages include English (`en_us.yml`), Simplified Chinese (`zh_cn.yml`), Traditional Chinese (`zh_tw.yml`), Japanese (`ja_jp.yml`), French (`fr_fr.yml`), and German (`de_de.yml`). For example, set `lang: ja_jp.yml` in `config.yml` and run `/uwuchat reload`. The chat text rules are configured independently in `transformations.yml`.

### Sharing player preferences across servers

Set `storage.mode: mariadb` on each participating Paper server in the `config.yml`. Point each server's `mysql_settings` at the same database and set the same case-sensitive `config-sync.group`. The network must present the same player UUID to each backend. MariaDB stores UUIDs, participation, chances, colors, and timed overrides on the database server you configure. Local SQLite and YAML files remain local when you switch modes.

Optional configuration sync shares the text rules, palette, and translation defaults for the group. Use `role: auto` on a server eligible to publish and give the preferred publisher a higher `priority`. Use `role: follower` on servers that should only receive settings. The elected server seeds an empty group. Followers check for updates every five seconds by default and keep their last valid settings during outages. Database credentials, permissions, rewards, language files, and GUI appearance are configured per backend.

| Admin command | What it does |
| --- | --- |
| `/uwuchat config status` | Show the server role and its applied and available versions. |
| `/uwuchat config publish` | Validate the elected server's local style configuration and publish a new version. |
| `/uwuchat config rollback 1` | Publish the contents of version 1 as a new version. |

### Chat compatibility

UWUChat changes the message body in Paper's chat event and leaves the renderer and recipient list in place. Its text rules protect links and email addresses by default. A chat formatter that rebuilds the body as plain text can discard UWUChat's colors. Moderation that reads the event after UWUChat may see the transformed text. Cancelled chat events do not trigger UWUChat's command rewards.

### Chat layout placeholders

Put the formatter's message placeholder where the chat body should appear. Use a formatter that inserts the current Paper message as an Adventure component, which carries the text and its colors together. For plugin developers, use the `ChatRenderer` message argument or read `AsyncChatEvent#message()` after UWUChat's `NORMAL` listener. Pass that component to `Placeholder.component("message", message)` in the MiniMessage layout. The available tag names come from your formatter. [Paper chat events](https://docs.papermc.io/paper/dev/chat-events/) · [MiniMessage component insertion](https://docs.papermc.io/adventure/minimessage/dynamic-replacements/#insert-a-component)

For ChadChat builds that preserve the Paper message component, these placeholders work in `chat.format`.

| ChadChat placeholder | Value |
| --- | --- |
| `{message}` | Chat body, including UWUChat text and colors when a transformation occurs. |
| `{player_name}` | The sender's name as formatted by ChadChat. |
| `{player_prefix}` and `{player_suffix}` | The configured rank or player decorations. |
| `{translate_button}` | ChadChat's translation button when enabled. |

```yaml
chat:
  format: "{player_prefix}{player_name}{player_suffix}<gray>: </gray>{message}"
```

To add player metadata, formatters with PlaceholderAPI support can also use `%player_name%` from the Player expansion and `%luckperms_prefix%` or `%luckperms_suffix%` from the LuckPerms expansion. ChadChat accepts the LuckPerms tokens in `chat.prefix-placeholder` and `chat.suffix-placeholder`. These tokens supply the name and rank independently of the chat body. [PlaceholderAPI expansions](https://wiki.placeholderapi.com/users/placeholder-list/) · [LuckPerms placeholders](https://luckperms.net/wiki/Placeholders)

## Building from source

Use JDK 25 with a [Gradle version that supports Java 25](https://docs.gradle.org/current/userguide/compatibility.html), such as Gradle 9.1 or later. The checked-in wrapper currently points to Gradle 8.14. With a compatible Gradle installation, build against the minimum Paper API from the repository root. The default build uses the minimum Paper API, `26.1.2.build.74-stable`.

```sh
gradle clean build
```

The JAR is created in `build/libs/`. For bug reports, include the plugin version, exact Paper build, Java version, and steps to reproduce. [GitHub issues](https://github.com/Membercat-Studios/UWUChat/issues)

## Credits

Developed by Random_Chad at Membercat Studios. Inspired by [lesxmore's original UwUChat](https://modrinth.com/plugin/uwuchat). This repository includes an [MIT license notice](LICENSE). Generative AI assisted development and documentation. In-game transformations use local text rules.
