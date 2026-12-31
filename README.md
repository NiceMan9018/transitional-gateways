![Transitional Gateways: a walk through four portals](art/gateways-banner.gif)

# Transitional Gateways

Portals you can see through and walk through, without a loading screen. Link any two places, in the same dimension or in different ones. For Minecraft 1.21.1 on NeoForge.

![A Nether portal in a desert, with the Nether visible through it](docs/images/nether-portal.jpg)

> **Early test version.** Back up your worlds. Get it from the [releases page](../../releases). Most of the code was written with an AI assistant. So far it has only been tested on Windows.

## What it does

- **Gateways** link two frames that you build yourself, up to 21 blocks wide and 21 high.
- **Nether portals** show the Nether, and you walk straight in. Lighting one also makes its other end.
- **End portals** show the End, and you fall in high above the main island, with Slow Falling.
- **Nether and End portals open from the middle** until the whole frame shows the other side. With Overclocked they also glow, purple or sea green.
- **Mobs, items, arrows and boats** go through too.
- **Light from both sides** blends at the portal with Aetherion's Overclocked shader pack.

To keep a portal as in normal Minecraft, sneak while you light it, or while you place the last Eye of Ender.

## Build a gateway

![A gateway with a cow and an armor stand on the other side](docs/images/gateway.jpg)

1. Craft **Gateway Frames** (4 at a time):

   | | | |
   |---|---|---|
   | Obsidian | Amethyst Shard | Obsidian |
   | Amethyst Shard | Ender Pearl | Amethyst Shard |
   | Obsidian | Amethyst Shard | Obsidian |

2. Craft a **Gateway Key** from a Gold Ingot with an Eye of Ender diagonally above it, to the right.
3. Build two upright frames of the same size. The opening has to be empty, 1 to 21 blocks wide and 2 to 21 high, with frame blocks on all four sides.
4. Use the key on the first frame, then on the second. They are now linked.

Sneak and use the key on a frame to clear a mark. Breaking a frame ends its link.

## What you need

- Minecraft 1.21.1 with NeoForge 21.1
- **Every player** needs this mod and [Aetherion Core](https://github.com/NiceMan9018/aetherion-core), which draws the views.
- **A server** needs only this mod.

## Install

1. Download `transitional_gateways-0.1.1-beta.jar` from the [releases page](../../releases) and put it into the `mods` folder.
2. Put `aetherion_core-0.1.1-beta.jar` from [Aetherion Core's releases](https://github.com/NiceMan9018/aetherion-core/releases) in there, too. Take out Sodium, Embeddium, Iris and Oculus: Aetherion doesn't start next to them.

## Settings

In `transitional_gateways-server.toml`:

| Setting | Default | What it does |
|---|---|---|
| `viewDistanceLimit` | 16 | How far you can see into the other side, in chunks |
| `maxViews` | 4 | How many portals a player can see through at once (the nearest ones) |
| `seeThroughNetherPortals` | true | Off: Nether portals work as in normal Minecraft |
| `seeThroughEndPortals` | true | Off: End portals work as in normal Minecraft |

## Build it yourself

You need Java 21. Run `./gradlew jar`; the jar is in `build/libs`. Aetherion's API, which it is built against, is in `libs`.

To play, put the jar into the `mods` folder together with Aetherion Core's jar. For `./gradlew runClient`, put Aetherion Core's jar into `run/mods`.

The tests in the game (`./gradlew runPortalSelfTest`, `runEndPortalSelfTest`, `runClientSelfTest`) need Aetherion Core in your local Maven repository: run `./gradlew publishToMavenLocal` in its project first.

## Help out

Issues and pull requests are welcome. What you contribute is under the MIT license.

## License

[MIT](LICENSE), and so is Aetherion's API in `libs`. Aetherion Core itself has its own license, PolyForm Shield 1.0.0.

Transitional Gateways is not an official Minecraft product and isn't connected to Mojang.
