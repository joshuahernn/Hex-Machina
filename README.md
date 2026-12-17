# ![Hex Machina](docs/banner.svg)

**Hex Machina** is a pixel-art dungeon crawler for **1–3 players** built in Java with libGDX. Play solo or host a run on your local network. Two friends can join mid-fight without typing an IP address.

[Run locally](#run-locally) · [How it works](#how-it-works) · [Team](#team) · [Controls](#controls)

![A Knight swings at the Warden while a Mage and Ranger attack from a distance.](docs/gameplay.gif)

*The Warden fight from the Knight’s perspective, recorded with three local game instances and scripted inputs.*

## The dungeon

Knights deal **25% more damage** with swords, Mages with staves, and Rangers with bows. Any hero can use any of the [nine weapons](src/main/java/Weapon.java), so a Knight who finds a bow in a chest can trade that bonus for range.

Bait the **Warden** into charging a pillar, take cover from the **Bombard’s** sweeping beam, and dodge the **Archon’s** homing orbs. Each boss room is a checkpoint. Defeat each boss for a gate key, then gather at the exit to escape together.

## How it works

- The game sends **20 position updates per second**. The [network queue](src/main/java/Networking.java) replaces stale positions but preserves attacks. A [50 ms buffer](src/main/java/RemotePlayerBuffer.java) smooths movement between updates and plays each swing once.
- When a teammate joins, the [host](src/main/java/GameWorld.java) **increases enemy health and attack speed** while preserving each boss’s remaining health percentage. [Difficulty](src/main/java/PartyDifficulty.java) stays at the highest level reached, even if someone disconnects.
- **Movement and aim are independent**, so heroes can backpedal while attacking. [Distance traveled](src/main/java/HeroMotion.java) drives each stride, and the [sprite renderer](src/main/java/HeroSprite.java) lets the cape trail behind the body during turns.

## Team

| Developer | Contributions |
| --- | --- |
| [Joshua Hernandez](https://github.com/joshuahernn) | [Three-player networking](https://github.com/joshuahernn/Hex-Machina/pull/46), [enemy scaling, checkpoints, and audio](https://github.com/joshuahernn/Hex-Machina/pull/49), [player animation](https://github.com/joshuahernn/Hex-Machina/pull/52) |
| [SimplySurge](https://github.com/SimplySurge) | [Map and camera](https://github.com/joshuahernn/Hex-Machina/pull/39), [weapon mechanics](https://github.com/joshuahernn/Hex-Machina/pull/40), [enemy AI](https://github.com/joshuahernn/Hex-Machina/pull/42), [boss fights](https://github.com/joshuahernn/Hex-Machina/pull/44), [HUD and dungeon exit](https://github.com/joshuahernn/Hex-Machina/pull/45) |
| [Max Wang](https://github.com/Max-Wang475) | [Menus](https://github.com/joshuahernn/Hex-Machina/pull/48), [chests, weapon drops, and power-ups](https://github.com/joshuahernn/Hex-Machina/pull/50) |

## Run locally

We used **JDK 25** on Windows 11. Clone [Hex Machina](https://github.com/joshuahernn/Hex-Machina), open the repository folder in a terminal, and run the included Gradle wrapper.

```powershell
.\gradlew.bat run
```

On Linux, use `./gradlew run`.

Select **Start Game** and choose a class. For **LAN co-op**, enter the dungeon on each computer using the same game version. One player presses `H` to host, then the others press `J` to join.

If a guest can’t find the host, check that the network allows devices to communicate. [LAN discovery](src/main/java/LanDiscovery.java) uses UDP broadcast and [game traffic](src/main/java/Networking.java) uses TCP, both on port `54555`.

## Controls

| Action | Input |
| --- | --- |
| Move and aim | `W` `A` `S` `D` to move, mouse to aim |
| Attack | Left-click for a light attack, hold and release for a heavy attack |
| Block | Hold right-click with a shield equipped. Bows prevent blocking. |
| Open a chest or pick up a weapon | `E` |
| Drop a weapon | `Q` |
| Toggle controls or fullscreen | `C` for controls, `F11` for fullscreen |
| Return to the menu | `Esc` |

[Project design document](CS447%20Project%202%20Design%20Document.pdf) · [Music credits](src/main/resources/music/CREDITS.md) · [Sound credits](src/main/resources/sounds/CREDITS.md)
