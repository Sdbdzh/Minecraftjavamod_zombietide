# Overview

Zombie Tide takes inspiration from the periodic horde attacks of *7 Days to Die* and adds horde events to Minecraft: every so often (7 in-game days by default) at dusk, a crowd of zombies spawns on the surface around a player or villager and relentlessly pursues its target. After sunrise the zombies scatter and flee, then vanish. Zombies left alive carry over into the next horde, so each wave grows larger.

## Player Hordes

Player hordes are those that target a single player. They trigger at dusk on each interval day, in the Overworld and on any difficulty above Peaceful. Zombies spawn in batches (about one batch per 10 seconds by default, up to 4 zombies per batch) and lock onto the triggering player. The target player cannot sleep while the horde is active. Roughly 10 seconds before sunrise the zombies flee and stop attacking; they disappear after sunrise. A player's mod day always matches the world day.

## Villager Hordes

Villager hordes target villagers. They trigger under the same conditions as player hordes and spawn around living villagers in the Overworld. They have no blood debt mechanic. When a villager horde triggers, players within 16 blocks of the villager receive a warning.

## Blood Debt

After each player horde ends, the number of surviving zombies is recorded as blood debt and added to the next horde. If a horde is fully cleared, blood debt resets to zero immediately. There are three modes:

- **Cumulative** (default): blood debt keeps accumulating between hordes up to a cap (64 by default);
- **Last wave only**: only the survivors of the most recent horde are counted;
- **No carryover**: blood debt never accumulates, and every horde has a fixed size.

The blood debt value on the HUD is only shown while no wave is active. During a wave that spot is used by the zombie face and the remaining count.

## Spawning

Horde zombies only spawn on the surface. They never appear in caves or other underground spaces, so while mining underground they will only show up on the surface above you.

Spawning depends on the biome: deserts and badlands spawn Husks, 5% of which are Zombie Villagers; swamps spawn 50% Zombies, 45% Drowned and 5% Zombie Villagers; other Overworld biomes spawn Zombies, 5% of which are Zombie Villagers. No horde zombies spawn outside the Overworld.

Horde zombies carry gear according to world difficulty, cannot call for reinforcements, and never despawn naturally. Naturally spawned Zombies, Husks, Drowned and Zombie Villagers are blocked by default. The total number of horde zombies alive at once is capped globally at 512 by default, shared between player and villager hordes.

## HUD

The day counter (DAY) sits in the top-left corner and matches the world day. It turns dark red on horde days and while a wave is active; the gradual fade can be disabled.

During a wave, a zombie face is displayed centered at the top of the screen with the remaining zombie count underneath. That count only includes zombies from your own horde; villager horde zombies are excluded. The face texture automatically follows the zombie resource pack, its size is adjustable between 20 and 80 pixels, and its position can either auto-center or be set manually.

Every HUD element can be repositioned by dragging it directly in the settings screen.

## Warnings and Audio

| Option | Description | Default |
| --- | --- | --- |
| Morning reminder | Reminder text and sound on the morning of a horde day; villager hordes have none | On |
| Trigger title | Large title and narration when a horde triggers | Off |
| Trigger sound | Audible to players within 48 blocks of the trigger point | Off |
| Scatter sound | Played when zombies flee before sunrise; only the horde trigger hears it | On |
| Background ambience | Continuous low drone during the horde; audible if an active horde zombie is within 64 blocks | Off |
| Spawn call | Zombies have a 50% chance to shout when spawning, helping you tell the direction | On |

Every audio option can be toggled individually. Background ambience follows the game's Ambient volume slider; all other sounds follow the Hostile Creatures slider.

Atmosphere effects include fog color and view distance, a brief camera dip on trigger, a full-screen dark red flash, a persistent red border, the Blood Moon and atmosphere intensity. All of them are client-side and can be disabled individually.

## Configuration

The mod provides an in-game settings screen. No key is bound by default, so bind one yourself before first use.

The screen has 9 tabs: Presets, Player Hordes, Villager Hordes, Spawning Performance, World Rules, Warnings, HUD, Atmosphere and Log. Regular players only see the HUD and Atmosphere tabs; gameplay settings require permission level 2 or higher, or being the host of a singleplayer world. Gameplay settings are saved per world, while HUD and Atmosphere settings are global for the local client.

The Presets tab applies a whole set of values at once. There are five difficulty presets, with Normal as the default:

| Preset | Player horde | Villager horde | Interval | Blood debt cap | Global zombie cap |
| --- | --- | --- | --- | --- | --- |
| Easy | 8 to 16 | 4 to 8 | 10 days | 32 | 192 |
| Normal | 16 to 32 | 8 to 16 | 8 days | 48 | 320 |
| Standard (default) | 32 to 64 | 16 to 32 | 7 days | 64 | 512 |
| Hard | 48 to 96 | 24 to 48 | 5 days | 96 | 768 |
| Extreme | 64 to 128 | 32 to 64 | 3 days | 128 | 1024 |

There are three performance presets, with Medium as the default:

| Preset | Batch interval | Batch size | Villager batch | Spawn attempts |
| --- | --- | --- | --- | --- |
| Low | 300 ticks | 2 | 1 | 60 |
| Medium (default) | 200 ticks | 4 | 2 | 120 |
| High | 150 ticks | 6 | 3 | 160 |

## Notes

The third-party resource pack *Zombies Revamped* pairs extremely well with this mod.

The mod is still in early development and may be unstable or crash. Bug reports are welcome on the mod's GitHub repository.

When upgrading from an older version, configuration files are migrated to TOML automatically and the old files are kept as a backup.

## Commands

All commands require permission level 2 or higher.

| Purpose | Command |
| --- | --- |
| Check the horde status of a player or villager | `/zombietide status <target>` |
| Immediately start a horde for the target, which may be a player or a villager | `/zombietide trigger <target>` |
| Clear a player's blood debt | `/zombietide reset <player>` |
| Immediately remove all horde zombies and end the wave | `/zombietide debug clear` |
| Give every zombie carrying a horde tag 15 seconds of glowing | `/zombietide debug glow` |
| Give the specified entity 15 seconds of glowing | `/zombietide debug glow <target>` |
| Print the current configuration and runtime state to chat | `/zombietide debug info` |
| Toggle the persistent info panel in the top-right corner | `/zombietide overlay` |

# Gallery

![2026-12-12_10.18.26.png](https://fzsg.de5.net/file/AgACAgUAAyEGAAMBBRtihQADV2scsVyK_H06ppvGwebDdpxWvBTdAAL0HWsbrHzgVOeXgu-z0bPIAQADAgADdwADPQQ.png)

![2026-12-12_10.20.34.png](https://fzsg.de5.net/file/AgACAgUAAyEGAAMBBRtihQADWGscsWHm9PggNa04dU6uyTyv7sdMAAL1HWsbrHzgVHlVQ3LY_HFNAQADAgADdwADPQQ.png)

![2026-12-12_10.24.59.png](https://fzsg.de5.net/file/AgACAgUAAyEGAAMBBRtihQADWWscsYz9hso76uGciNG_akQ0Lvq2AAL2HWsbrHzgVAMIrMZXAV8qAQADAgADdwADPQQ.png)
