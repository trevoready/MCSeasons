# MC Seasons (Fabric 1.21.1)

Seasons with weather that changes the world: wind-blown leaves, snow that loads roofs and slides
into avalanches, rivers that flood and dry up, ice that forms from the shore in, and wildfires that run with the wind.

## What each season does

**Autumn**
- Leaves change colour at mountain tops first; the colour line moves downhill through the season (client tint, no textures needed). Each tree turns a few days apart from its neighbours, passing through yellow-green first.
- Every species behaves differently: birch and acacia go gold, oak orange, dark oak deep red, vines crimson. Spruce and azalea stay green, jungle and mangrove shed only a trickle all year, and cherry trees drop pink petals in early spring.
- Trees shed once their leaves have turned, so the high trees go bare first, and the last ones let go late in autumn.
- The wind is gusty: gust fronts roll across the land downwind, so trees shed in waves and leaf piles lift in bursts. Wind is weaker near the ground.
- A leaf's path is simulated:
  - **Flight:** it falls about 1.2 blocks per second while the wind carries it. Leaves from tall trees and in strong gusts go further.
  - **Walls:** a leaf that flies into a wall drops at its foot. A leaf skimming over a wall is pulled down by the calm, swirling air behind it, which reaches about three times the wall's height.
  - **On the ground:** dry leaves skitter downwind in gusts and stop in lulls, against curbs and fences, in corners and hollows, and behind buildings.
  - **Rain:** wet leaves stick, during rain and for two minutes after.
  - **Piles:** a pile steeper than half a block per block slumps.
  - **Water:** leaves that land on water float with the current and the wind until they wash up on a shore, usually the downwind bank of a lake.
- **Leaf Pile** layers keep the colour of the tree they came from and turn brown over a few days. Walking through a pile rustles it and kicks leaves up, and sprinting scatters the top layer. Outside autumn and winter piles rot away, sometimes leaving podzol.
- A deep leaf pile breaks your fall (8 layers = no damage).

**Winter**
- Nothing in `#mcseasons:winter_dormant` grows (crops, saplings, cane, cactus, ...), unless block light is at least `greenhouseLight` (a greenhouse).
- Snow builds up in layers and then becomes snow blocks. Its load is checked against the roof underneath (see `snowDestruction`).
- Steep (stair) roofs shed their snow over the edge. Flat roofs and ledges hold up to `corniceLayers` first.
- Snow drifts work like the leaves, with the same gusty wind:
  - **Falling snow** comes down at a slant in wind. A flake that hits a wall drops at its foot; one skimming over a wall drops into the calm air behind it. Tree crowns catch some.
  - **Loose snow** bounces along the ground in gusts and stops in lulls, against steps and walls, and in hollows, so trenches and dug paths fill back in. In blizzards, stripped snow is lifted and blown further.
  - **Drifts:** behind a wall, hedge or ridge, a drift builds up to the obstacle's top and tapers downwind at about 1 in 6, out to six times its height. Once a drift is full, snow skims over it and carries on. Lee slopes get loaded and windward slopes get stripped; in front of walls, snow builds a ramp.
  - **Wet snow:** cold powder blows in a breeze, but wet snow near melting needs a gale, and wind-packed snow blocks need more wind than loose layers.
  - Snow that lands on open water melts into it.
- Blizzards freeze exposed players (frost overlay plus heart damage) and double hunger. Leather armour or a nearby fire, lit campfire, furnace or lava protects you.
- The snowpack reacts: dig into a drift, blow it up, or remove the block holding it, and the taller snow around the gap slumps in over a few seconds.
- Unsupported snow falls: dig out the bottom of a snow stack, tunnel into a drift or undercut a snowy ledge, and the snow blocks above drop like sand (setting `snowBlockGravity`; turn it off to keep snow-block roofs like igloos up).
- Disturbances can set off avalanches: a snowball hit, landing hard on snow, or an explosion's shockwave (which reaches about 3× the blast radius). Deep snow on a natural slope can break loose when shaken. Deeper snow, steeper slopes and harder hits make it more likely.
- Torches (block light ≥ `torchMeltLight`) melt snow and stop it settling, so a line of torches keeps a path clear.
- Still water freezes from the shore inward as **Thin Ice**, which thickens over time into vanilla ice (a boat highway). Sprinting on young thin ice cracks it.
- Avalanche rule: snow that is `slideDifferenceLayers` taller than a neighbouring pile slides onto it. Large spills off natural slopes become avalanches, which run downhill, pick up snow, knock entities around, smash plants (and weak blocks, depending on the setting) and **stop at trees**. Where an avalanche stops, its snow runs out into a cone.
- Snow that falls off a ledge or cliff runs down the pile at the bottom until the slope can hold it, so the foot of a cliff builds a cone of snow instead of a pillar. Snow that runs into water melts.
- **Icicles** grow under snowy ledges and eaves when meltwater drips off the edge and refreezes: low winter sun on the snow, or a lit (heated) building, while the air is below freezing. They form only on outside edges, never on ceilings, grow up to `icicleMaxLength` blocks and use up snow from the ledge as they grow. In a thaw, or near torches, they drip away, and big ones can snap off. Breaking the ledge, shooting an icicle or brushing past it knocks it down; falling icicles hurt whatever is below and shatter on landing.

**Spring**
- Snow in direct sunlight melts quickly. The game casts a ray toward the sun, so snow in shade lasts much longer.
- Melted snow feeds the water balance, so rivers rise. A snow block melting in a hollow (for example the bottom of an avalanche pile) becomes a pond.

**Summer**
- In dry spells, small ponds dry up completely, rivers drop up to `maxRiverDrop` blocks, farmland away from water dries out, and grass turns yellow.
- Dry thunderstorms (wind and lightning, no rain) start fires. Fire spreads downwind across grass and leaves **Burned Soil**, and stops when it reaches water or when it rains.
- Burned Soil sprouts saplings by itself, saplings on it grow several times faster, and it slowly turns back into grass.

Storms of any season push players around in the open and can strip leaves off trees.

**Wind visuals (client)**
- Rain and snow slant with the wind: the top of each streak sits upwind, and the angle grows with wind strength.
- Leaf particles fall like real leaves: most swing side to side like a pendulum, dropping fastest mid-swing and almost hanging at the ends; some tumble end over end. They ride the gusts, swirl in the calm behind walls, flicker as they turn over, skitter along the ground in gusts, and float on water. Each leaf takes the colour of the tree or pile it came from.
- Blizzards fill the air with snow streaking sideways in the gusts. Snow skims off exposed snow cover in low hops (ground drift) wherever the gusts are strong enough to move it. Behind walls the air goes calm and the snow swirls.

## Settings
Change them in game through **Mod Menu → MC Seasons** (needs [Mod Menu](https://modrinth.com/mod/modmenu) and [Cloth Config](https://modrinth.com/mod/cloth-config), both optional), with `/seasons config <key> <value>`, or by editing `config/mcseasons.json`. On a multiplayer server, world settings come from the server's config; only the Visuals settings apply on your own machine.


| Key | Default | Meaning |
|---|---|---|
| `daysPerSeason` | 8 | In-game days per season (changing it keeps you at the same point in the year) |
| `snowDestruction` | `WEAK_BLOCKS` | `OFF` = never breaks blocks · `WEAK_BLOCKS` = glass and placed leaves break at a full roof load · `FULL_COLLAPSE` = roofs fail based on material and distance to a wall or pillar, and collapses spread |
| `waterSimulation` | `NEAR_PLAYER` | `OFF` · `NEAR_PLAYER` · `FULL_SIM` (planned, currently behaves like `NEAR_PLAYER`) |
| `columnsPerChunkPerTick` | 0.3 | Performance: weather work per loaded chunk per tick. Higher means faster snow, melt and floods, and more CPU |
| `roofCapacityLayers` | 8 | Layers a flat roof holds before breaking |
| `slideDifferenceLayers` | 2 | How much taller a pile must be than its neighbour before it slides |
| `slantedPrecipitation`, `windParticles` | true | Client visuals: rain and snow slant, blowing leaves and blowing snow |
| `snowBlockGravity` | true | Snow blocks with nothing under them fall when something nearby changes |
| `icicleMaxLength` | 3 | Longest an icicle grows, in blocks |
| `controlWeather`, `leaves`, `snowAccumulation`, `windDrifts`, `avalanches`, `ice`, `icicles`, `wildfires`, `blizzardDamage`, `winterDormancy`, `seasonalColors` | true | Turn individual features on or off |

`/seasons config` lists every setting.

## Commands (permission level 2 except `info`)
- `/seasons info`: season, day, temperature shift, water balance, wind, storm
- `/seasons set <spring|summer|autumn|winter>`
- `/seasons storm <0-1>`, `/seasons clear`, `/seasons drystorm`
- `/seasons wind <degrees> <strength>`: 0° = east, 90° = south; lasts 5 minutes
- `/seasons water <-1..1>`: force a drought or a flood
- `/seasons avalanche <layers>`: release one in front of you
- `/seasons simulate <columns>`: fast-forward the world simulation around you
- `/seasons snowstats`: snow depth report around you (average and deepest columns, spikes)
- `/seasons profile`: snow depth and surface height of the 40 columns downwind of you, to see the shape of a drift

## Building
Gradle needs **JDK 25** to run (Loom 1.20). The mod itself targets Java 21.
```
set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot
gradlew build        # jar in build/libs
gradlew runClient    # dev client
```

## How it works
Weather acts on every ticking chunk in the overworld, the same chunks vanilla random-ticks (`ServerLevelMixin` → `WorldSim`), a few random columns per chunk per tick. The cost scales with the loaded area and is set by `columnsPerChunkPerTick`.
Every water change it makes is recorded in world data (`SeasonState.flooded` / `dried`), so floods recede and droughts end cleanly.
Biome temperature is shifted by season (`BiomeMixin`), which makes vanilla snowfall and rain follow the seasons too.
