# MC Seasons (Fabric 26.4.1 and 1.21.1)

<img src="logo.png" alt="MC Seasons logo" width="128">

Seasons with weather that changes the world: wind-blown leaves, snow that loads roofs and slides
into avalanches, rivers that flood and dry up, ice that forms from the shore in, wildfires that run with the wind,
and temperature: rooms that hold heat, roofs that melt from below, and heat that moves through blocks.

## What each season does

**Autumn**
- Leaves change colour from the top down, as in real life. The treeline (around y 170) turns first, and the colour line rolls down to the valley floors over the first 70% of autumn, so hilltops blaze while the valleys are still green. Colour is a client tint, so no textures are needed. Each tree turns a few days apart from its neighbours, passing through yellow-green first.
- **The first snow dusts the peaks.** About a third of the way into autumn, a snowline starts coming down from the high peaks. Above it the air is cold enough to snow, so mountain tops turn white while the valleys are still in full colour. The line reaches the valley floors early in winter. `/seasons info` shows where it is.
- Every species behaves differently: birch and acacia go gold, oak orange, dark oak deep red, vines crimson. Spruce and azalea stay green, jungle and mangrove shed only a trickle all year, and cherry trees drop pink petals in early spring.
- Trees shed once their leaves have turned, so the high trees go bare first, and the last ones let go late in autumn.
- The wind is gusty: gust fronts roll across the land downwind, so trees shed in waves and leaf piles lift in bursts. Wind is weaker near the ground.
- **Storms do far more than breezes.** Moved snow and leaves go with about the cube of wind speed, so a gale strips open ground in sheets, lifts much of it into the air, and tears leaves off trees (in autumn it can bring down a third of a turning canopy early; those leaves stay down until spring). Wet leaves stick in rain, but a gale still moves them. Storms get extra wind-only passes over every loaded chunk.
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
- **Seasons depend on the climate.** Temperate and cold biomes get the full swing from summer to winter. Warm biomes get much less of it: jungles, deserts, savannas and badlands never see snow, and their winters are only cooler.
- Where winter freezes, nothing in `#mcseasons:winter_dormant` grows (crops, saplings, cane, cactus, ...) unless it's in a greenhouse: block light at least `greenhouseLight` **and** a roof overhead (glass works). A torch beside an open field doesn't count. Crops in mild-winter biomes keep growing.
- Snow builds up in layers and then becomes snow blocks. Its load is checked against the roof underneath (see `snowDestruction`).
- Steep (stair) roofs shed their snow over the edge. Flat roofs and ledges hold up to `corniceLayers` first, but a post, a wall top or the end of a ridge, with drops on several sides, keeps only a thin cap.
- **Snow settles.** Deep snow packs down under its own weight, faster the deeper it is, so steady snowfall levels off at about two blocks instead of piling up without end (`snowSettling`).
- **Trees catch snow.** A tree crown holds only `canopySnowLayers` (2). Much of what falls on it evaporates off the branches, and the rest drops through, so the ground under trees gets only a shallow cover.
- Snow drifts work like the leaves, with the same gusty wind:
  - **Falling snow** comes down at a slant in wind. A flake that hits a wall drops at its foot; one skimming over a wall drops into the calm air behind it. Tree crowns catch some.
  - **Loose snow** bounces along the ground in gusts and stops in lulls, against steps and walls, and in hollows, so trenches and dug paths fill back in. In blizzards, stripped snow is lifted and blown further.
  - **Drifts:** behind a wall, hedge or ridge, a drift builds up to the obstacle's top and tapers downwind at about 1 in 6, out to six times its height. Once a drift is full, snow skims over it and carries on. Lee slopes get loaded and windward slopes get stripped; in front of walls, snow builds a ramp.
  - **Wet snow:** cold powder blows in a breeze, but wet snow near melting needs a gale, and wind-packed snow blocks need more wind than loose layers.
  - Snow that lands on open water melts into it.
- Snow buries short grass and ferns, and settles over flowers, saplings, mushrooms and pink petals (`#mcseasons:snow_covers`), which come back where they were when the snow melts. Crops stay clear: farmland can't hold snow.
- Blizzards freeze exposed players (frost overlay plus heart damage) and double hunger. Leather armour or a nearby fire, lit campfire, furnace or lava protects you.
- The snowpack reacts: dig into a drift, blow it up, or remove the block holding it, and the taller snow around the gap slumps in over a few seconds.
- Unsupported snow falls: dig out the bottom of a snow stack, tunnel into a drift or undercut a snowy ledge, and the snow blocks above drop like sand (setting `snowBlockGravity`; turn it off to keep snow-block roofs like igloos up).
- Disturbances can set off avalanches: a snowball hit, landing hard on snow, or an explosion's shockwave (which reaches about 3× the blast radius). Deep snow on a natural slope can break loose when shaken. Deeper snow, steeper slopes and harder hits make it more likely.
- **Heat melts snow.** Torches, fire, campfires, lava, magma, lit furnaces, smokers and blast furnaces, lanterns and candles (the `#mcseasons:heat_sources` tag) melt the snow around them. The heat fades out over about 6 blocks and reaches the nearest part of a pile, so a torch melts a bowl, clear for a couple of blocks and thinning out beyond. Snow can't settle close to the heat, and snow that slumps or drifts in melts. Snow melted right by a fire steams off instead of running off, so it doesn't flood out the torch. Glowstone and other cold lights don't melt anything. Heat doesn't go through walls: each solid block between the heat and the snow lets only a fifth through, so a torch indoors leaves the snow outside alone. Magma melts the snow right around it.
- Still water freezes from the shore inward as **Thin Ice**, which thickens into vanilla ice (a boat highway): over a few nights of ordinary winter cold, in a day or two of deep frost. Nights grow it faster than days. Rivers need a harder frost and close over slowly, and water beside a current stays open. Sprinting on young thin ice cracks it.
- **Snow holds real slopes.** Cold powder stands at up to 45° (`slideDifferenceLayers`: 8 layers of height per block); wet snow near melting slumps at about 30° (`wetSlideDifferenceLayers`: 5). Snow on a steeper slope slides until the slope is back to that angle, so cliff-foot cones and drifts keep a steep face. Stair roofs shed anything more than a light dusting. Large spills off natural slopes become avalanches.
- **Slab avalanches.** When a loaded slope lets go, the crack runs across the snowpack: every column with at least `avalancheSlabLayers` of snow on steep natural ground (about 26° or more) within `avalancheReleaseRadius` blocks of the break releases at once, down to a thin bed layer. The whole slab comes down together as a wide front.
  - **It flows like a heavy fluid.** Each part of the front has its own mass and speed. It speeds up on steep ground, up to about 40 blocks a second, and friction and drag slow it on the flat. It spreads out where it's thick and funnels into gullies, and it scours up the old snow it runs over, getting heavier. A slide off a 30-block slope runs out about as far again across the flat at the bottom. The flow is as deep as the snow it carries (one block for a small slide, up to six for a big one): a deep flow rides up banks and hits buildings up to its own height, while a small one turns aside at a two-block bank. Anything built in its path takes the hit, even a single chest or a low wall.
  - **It takes out what it can pay for.** Everything in its path costs energy (snow carried × speed²): plants almost nothing, glass and leaves a little, wooden walls more, a tree `avalancheTreeForce`. A big, fast avalanche flattens a forest and wooden buildings; a small one is stopped by the first trees and piles up behind them. Snapped trees lose their trunk and crown at snow level, and the logs are swept along. Whatever lost its support then has to stand on its own (see *Structures* below).
  - **It stops when its energy runs out**, dumping its snow in a cone and burying the wreckage in it. Entities caught in it are hurt and swept along, harder the bigger and faster it is.
  - **Rubble:** snapped logs and the wreckage of anything it flattened are carried along and buried in the deposit. When that snow melts in spring they come out as a rubble field of fallen logs and broken planks at the end of the slide path. A later avalanche that scours the deposit picks the debris up again.
  - **What breaks:** with `snowDestruction` `OFF`, only plants. With `WEAK_BLOCKS` (the default), anything softer than stone: glass, leaves, wood, wool, trees. With `FULL_COLLAPSE`, even stone walls and containers, if it has the energy. Obsidian and other blast-proof blocks never break.
  - **Hard blocks:** outside `FULL_COLLAPSE`, stone, cobblestone, bricks, deepslate, iron and anything else with blast resistance 6 or more never break. A wall or wedge of them turns an avalanche aside or stops it, so build one uphill of a house.
  - **Snow sheds:** a hard roof over a path or building, in line with the slope, lets avalanches run over the top. Only what is out in the open at snow level gets hit; anyone underneath is safe.
  - Start one yourself with `/seasons avalanche <layers>`, standing on a snowy slope and looking downhill (works from `/execute positioned … rotated …` too). It reports how many columns of slab broke loose.
- Snow that falls off a ledge or cliff runs down the pile at the bottom until the slope can hold it, so the foot of a cliff builds a cone of snow instead of a pillar. Snow that runs into water melts.
- **Icicles** grow under snowy ledges and eaves when meltwater drips off the edge and refreezes: low winter sun on the snow, or a lit (heated) building, while the air is below freezing. They form only on outside edges, never on ceilings, grow up to `icicleMaxLength` blocks and use up snow from the ledge as they grow. In a thaw, or near torches, they drip away, and big ones can snap off. Breaking the ledge, shooting an icicle or brushing past it knocks it down; falling icicles hurt whatever is below and shatter on landing.

**Spring**
- **The thaw climbs the mountains.** Snow melts in the valleys first, because the air gets colder with height. Anywhere above freezing, snow and lake ice melt at any altitude, and the meltwater runs down the mountain. A spring snowline rises from the valley floors to the high peaks by three quarters of the way through spring; above it, a sunny day alone (with the air still below freezing) doesn't soften the snow.
- Trees leaf out the same way: valleys go green first and the green climbs to the treeline over the first 60% of spring.
- **Melt follows the temperature.** The further above freezing it is, the faster snow melts; afternoons are a few degrees warmer than the hours before dawn, so a spring thaw runs by day and stops at night. Rain on snow speeds the melt up.
- Snow in direct sunlight melts much faster, and bright sun softens it even a little below freezing. The game casts a ray toward the sun, so snow in shade lasts much longer.
- Deep snow packs down under its own weight. Packing squeezes out air, not water, so an old settled snowpack gives up more meltwater per layer than fresh snow.
- Roofs and ledges drip as their snow melts: off the underside of overhangs and over the lip of every edge (client particles).
- **Snowmelt runoff.** Every melted layer of snow becomes meltwater (`meltwaterPerLayer`: fresh snow is about 10:1 snow to water, so a block of snow melts to a tenth of a block of water) that runs downhill along the ground, under the snowpack, off roofs and down mountainsides:
  - **Streams:** runoff moves as water particles, a block at a time. Particles that meet merge, so water gathers in gullies. Wherever enough is passing it shows: a little water as a thin line narrower than a block (a strip on the ground that follows the stream's path, and a thin sheet running down the face of a drop), wider the more water there is. From half a block's worth it fills the block's width and gets deeper instead, with thicker sheets down drops. All of it is drawn as water parts, never vanilla flowing water. Vanilla doesn't spread simulated water (the simulation moves it itself), and vanilla flowing water fed by simulated water dries up, so the two never fight over the same blocks. Water heights are exact: whatever a water cell holds above its whole blocks shows as a flat layer of water at its real height (in sixteenths), so films after rain, puddles, drying ponds and slightly risen lakes are all visible, and the water below joins it without a seam. Where neighbouring water stands at a different level, the top slopes between them (corner heights averaged, as vanilla does), and at the brink of a drop it thins to about 60% of its depth as it pours over, instead of standing as a wall. Never source blocks. A couple of seconds after the water stops coming, the flowing blocks are gone. On the way, soil and sand soak some up and dry weather evaporates some.
  - **Valleys and hollows** fill from the bottom up into ponds. When a pond is full it spills over its lowest edge and the water runs on downhill, so chains of hollows fill one after another. Avalanche piles in hollows melt into ponds this way.
  - **Rivers and lakes** that meltwater reaches rise by up to `maxRiverRise` blocks and flood their banks. Water reaching the sea is gone. Anything left over soaks in and raises the water balance, so rivers everywhere rise in a big melt.
  - **Drainage:** raised water drains away downstream, faster the higher it stands, rain or shine. If the river connects to the sea it goes there. If not, it spills over the lowest point of the bank and runs on downhill as a new flood wave. A closed lake can only evaporate. Across the world, a high water balance also runs off faster the higher it is (`riverDrainRate`).
  - **Floods wash things away:** fast-running meltwater strips the snow it runs over (which melts into the flow), picks up leaf piles and carries them, then strands them where the water slows or reaches a pond or shore. Leaves pile up in wrack lines along the water's edge. Water rising over a leaf pile lifts it onto the new shore (`floodScour`).
  - **Drying:** meltwater ponds and floods soak away and evaporate a layer at a time: slowly in spring, fastest in summer sun, faster on soil and sand than on rock, and not at all while it rains.
  - **Gutters:** water on roofs, paths and floors drains away instead of pooling; only real ground (dirt, stone, sand, gravel, clay, farmland) holds a pond.
  - Meltwater never turns into permanent springs: vanilla's infinite-water rule is switched off next to it, so everything it made dries up again.

- **Wood rots in water, slowly.** Wooden blocks you place that stand in water rot (`woodRot`). It takes years: about three for a plank with one face in flood water, one year for a soaked-through plank, a decade at a lake's edge (`woodRotRate` scales this). The world's own wood (villages, docks, shipwrecks, and wood placed before this version) never rots. Each wet face speeds it up. Flood water rots wood about three times faster than a lake lapping at a jetty. Warmth speeds rot up and frost nearly stops it.
  - **Planks and everything made from them rot about three times faster than whole logs.** Living trees never rot.
  - Rotted planks and logs turn into **Rotten Wood**: soft, crumbly and weak (it breaks under a full snow load and carries only a short span). Slabs, stairs, fences and doors just crumble.
  - Rotten wood that stays wet crumbles away completely. A flooded wooden house rots from the waterline up.
  - **Treated wood never rots.** Make it like this:
    1. Right-click the bark of a living tree with a glass bottle to tap **Tree Sap**. Spruce, jungle and cherry fill it straight away; other trees take a few tries.
    2. Craft the sap with coal or charcoal into **Wood Preservative**.
    3. Surround the preservative with 8 planks of any kind for 8 **Treated Planks**; you get the bottle back. Treated planks make **Treated Stairs**, **Slabs**, **Fences**, **Fence Gates**, **Doors** and **Trapdoors** with the usual recipes.
    4. Or use the preservative on wood that's already built: one bottle soaks up to 24 connected wooden blocks of any kind (planks, logs, stairs, fences, doors), which then never rot. It stops rot that has started, but rotten wood can't be saved.
- **Structures need support.** When rot or an avalanche knocks something out, the building around it is checked. Every built block needs a load path to the ground: straight up a wall or pillar is free, but each block of horizontal span costs one. Anything left without a path falls as falling blocks and lands as a pile of wreckage. Chests spill their contents; doors and beds break.
  - Every mode except `OFF`: only parts with no support at all fall.
  - With `FULL_COLLAPSE`, spans count too: wood carries 6 blocks from the nearest support, logs 8, stone and brick 12, glass 3, rotten wood 2 (the span settings below change these).
  - Turn it off with `structuralCollapse`.

**All year: building stress**
- **Build too far out and it starts to give.** Every time you place or break a solid block, the build around it is checked with the same load paths and spans as above (in every snow mode). An overhang, bridge or roof that goes past what its material carries creaks, sheds dust and visibly cracks, and the cracks grow until it fails.
- **You have time to save it.** One block past the limit holds for `stressGraceSeconds` (15 s), two blocks past half as long, and so on down to 3 s. The sounds get faster and louder as it gets worse. Prop it up with a pillar or a wall, or take the extra blocks off, and it settles.
- **If you don't, the whole overhang comes down**, from its last support outward, as falling blocks that hurt anyone underneath. Taking out a pillar or wall starts the same warning, so you can put something else in its place.
- Hillsides and the world's own trees count as ground, so you can build off a cliff or a tree trunk, and chopping a tree never brings it down. Stone, dirt and other terrain blocks you place are building material: a stone bridge has to obey stone's 12-block span. Only blocks placed after this feature was added are tracked, and only in the Overworld.
- Creative players are exempt unless `buildingStressInCreative` is on, which is useful for testing a build. Turn the whole thing off with `buildingStress`.

**Summer**
- In dry spells, natural rivers and lakes drop up to `maxRiverDrop` blocks, a whole layer at a time so the surface stays level. Water players use is left alone: bodies under `smallPondSize` (200) surface blocks, covered water, water edged with built blocks, and water next to farmland never drop. Also in dry spells, farmland away from water dries out, and grass turns yellow.
- Dry thunderstorms (wind and lightning, no rain) start fires; lightning catches best on the driest ground. Fire spreads downwind across grass and leaves **Burned Soil**, and stops when it reaches water or when it rains.
- **Dryness is local.** How readily a spot burns depends on the season (summer worst, then autumn), the water balance, days since rain, the biome (savanna and badlands burn more, cold and jungle biomes less) and open sun. Snow, streams, ponds, floods or lakes within a few blocks make ground hard to light, so meltwater country stays green while dry hillsides burn.
- **Crown fires:** in very dry, windy weather, flames leap 2–4 blocks downwind through the treetops, so forest fires outrun the ground fire.
- **Wind drives every fire**, not just wildfires: blocks downwind catch and burn through up to about five times as readily, fire barely creeps upwind, and in a strong wind flames tick up to twice as fast. Gales throw embers 2–8 blocks ahead of the front, starting spot fires on anything that burns (and on dry grass), even in a damp season.
- Burned Soil sprouts saplings by itself, spaced at least 4 blocks apart and of the local kind (acacia in savannas, spruce in taiga and cold biomes, jungle, cherry, and birch or oak elsewhere). Saplings on it grow several times faster, and it slowly turns back into grass.

Storms of any season push players around in the open and can strip leaves off trees.

**Water all year: finite water (`waterSimulation FULL_SIM`, the default)**
- Water above sea level is a fixed amount that moves. It flows to wherever the water surface is lower, through any opening at its level: over a lip, through a doorway, off a cliff.
  - Lakes with an outlet drain down to the outlet's height. Springs and waterfalls keep running only as long as the ground feeds them (below).
  - The water collects in the hollows below, and in the end reaches the sea. Oceans and sea-level rivers are an endless sink.
- **Rain refills it.** Rain on open water adds to it directly. Rain on land runs off downhill as passing streams into ponds and lakes, so a valley fills from its whole catchment. Water spilling over the edge of a lake runs on downhill the same way, instead of leaving standing water down the slope. (In `NEAR_PLAYER` rain runoff also fills hollows; what reaches a river just joins it, since rivers there follow the weather.)
  - Rock and roofs shed most of the rain, soil and sand soak most of it up, and ground that is already wet sheds more.
  - Thunderstorms bring twice as much as ordinary rain.
- **Groundwater.** Rain that soaks into soil, sand or snow fills the water table under each 128×128 area (and so does water the simulation has no room for). Hillside springs flow from it, and river and lake beds seep from it, so streams keep running between storms. A wet season tops it up, a long drought draws it down until springs slow to a trickle, and it slowly drains away deep. `/seasons info` shows how full it is where you stand.
- **Sun dries it.** Open water evaporates: fastest in summer, in hot biomes and in wind, slowest in winter. Puddles soak into soil.
- **Builds and machines are safe.** Water under cover or in the dark never evaporates or soaks away; it only leaves if it has somewhere to flow.
- **Infinite water:** out in the open, and anywhere next to water the simulation is moving, two water sources no longer make a third. Water the simulation has never touched under cover (indoors, in machines) keeps vanilla's infinite-water rule. `outdoorInfiniteWater` brings the rule back everywhere.
- Only whole blocks of water show; part-blocks are kept as data. A block appears when its column holds about 5/8 of a block and goes below 3/8.
- `NEAR_PLAYER` is the older, lighter mode: rivers rise and fall with the water balance, and meltwater makes temporary ponds.

**Temperature**
- **Every block has a temperature.** Outdoors it's the season's air (height and the time of day included, in °C: a plains summer is about 23, a desert about 37, a plains winter about −9, snowy plains in winter about −22). The Nether is 100 °C, which is why water never worked there. `/seasons temperature` tells you what it is where you stand.
- **Rooms hold heat.** The air of an enclosed room is one zone: lit furnaces, campfires, fires, lava, lanterns, candles and torches heat it, and the heat leaks out through walls, floor, roof and openings by what they're built of. Wood and wool keep it in, stone and glass let more out, and an open door or window lets a lot out. Warm air rises, so the ceiling runs about twice the room's average and the floor stays near the outdoor cold. Glass counts as a roof. A campfire is the strongest everyday heater: one keeps a small stone hut comfortable through a plains winter.
- **A fire warms you anywhere.** Standing within about 3 blocks of a fire, campfire, furnace or lava warms you even outdoors, in a cave or in a dugout open on one side. The closer, the warmer: a campfire adds about 23 °C a block away and 7 °C three blocks away. Only a closed room holds the heat once you step away.
- **Bare roof, somebody's home.** The warm air under the ceiling heats the roof, and the roof melts its snow from below. Snow on a roof is a blanket: it holds the heat in until the bottom of the snow is above freezing, then it melts and runs off as meltwater. A thin roof (one block of planks or stone) over a warm room clears its snow on all but the coldest days; a thick earth roof barely warms through, and the room's heat isn't felt through more than 4 blocks of roof. Walk through a village in winter and you can tell who's home: a snowy roof means nobody, a bare one means somebody's cooking.
- **Heat moves through blocks.** Heat conducts from block to block, each by its material. Stone next to lava gets hot and glows a little red, so you know where not to dig. Copper (the `#mcseasons:conducts_heat` tag) carries heat far: a row of copper from a lava pit to your door keeps the path clear of snow for about 20 blocks. Iron and gold conduct well too.
- **Smoke needs a chimney.** A lit campfire in a closed room fills it with smoke from the ceiling down, until the smoke reaches the highest opening and spills out there. A chimney over the fire is the highest opening, so the room stays clear. A chimney or a hole in the roof up to 2×2 blocks counts as one opening at the ceiling: the room under it is still a room, and only the flue lets heat and smoke out. Anything wider is open sky. Breathing thick smoke hurts (`smokeDamage`).
- **Lava lakes lift an elytra.** Hot air rises off lava, fire and sun-baked sand and pushes a glider up, so a lava lake works as a free elevator. Cold air sinks: fly low over a frozen lake or a snowfield and you lose height.
- **Magma keeps the sea open.** Water over magma (the whirlpool bubble columns it makes) never freezes, nor does the water for a couple of blocks around, so a strip of open sea follows the magma across frozen water, and ice that forms over it melts again.
- **Lava makes glass.** Sand touching lava fuses into glass, so every lava pool in the desert sits in a glass bowl. Pour lava into a hole in the sand and its walls turn to glass within a few seconds.
- **Mobs feel it.** Skeletons left out in a blizzard freeze into strays. Zombies in the hot sun (`huskTemperature`, 30 °C) dry into husks in about half a minute instead of burning, and husks don't burn. Around noon on a hot day (`shadeTemperature`, 24 °C) cows, sheep, pigs and horses walk into the shade and stand there until the heat passes, so the herd ends up under one tree.
- **You freeze too.** Out in the open below `freezingTemperature` (−20 °C) you freeze even without a blizzard. A fire nearby or a warm room keeps it off, and so does leather armour, which is Minecraft's own rule.
- **On screen:** the corner of the screen shows the season, the day and the temperature where you stand, with an arrow for which way it's going (`temperatureHud`, `temperatureUnit` for °F). `/seasons heatmap` shows the temperature of every block in a slice through what you're looking at, seen through walls.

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
| `waterSimulation` | `FULL_SIM` | `OFF` = vanilla water · `NEAR_PLAYER` = rivers rise and fall with the weather, meltwater ponds · `FULL_SIM` = finite water that flows, drains, evaporates and is refilled by rain |
| `rainRate` | 1.0 | Finite water: how much water rain brings (1 = an eighth of a block per day of rain, double in thunderstorms) |
| `evaporationRate` | 1.0 | Finite water: how fast open water evaporates (1 = about a block a week in summer sun) |
| `outdoorInfiniteWater` | false | Finite water: let two sources make a third outdoors too |
| `waterCellsPerTick` | 512 | Finite water performance: how many water cells move per tick |
| `maxWaterCells` | 200000 | Finite water: cap on tracked water cells |
| `columnsPerChunkPerTick` | 0.3 | Performance: weather work per loaded chunk per tick. Higher means faster snow, melt and floods, and more CPU |
| `roofCapacityLayers` | 8 | Layers a flat roof holds before breaking |
| `slideDifferenceLayers` | 8 | Steepest slope cold powder holds, in layers per block (8 = 45°). Steeper piles slide |
| `wetSlideDifferenceLayers` | 5 | The same for wet snow near melting (5 ≈ 30°) |
| `slantedPrecipitation`, `windParticles` | true | Client visuals: rain and snow slant, blowing leaves and blowing snow |
| `stormWind` | 1.0 | How hard storms move snow and leaves and drive fire (0–3). 1 = realistic, 0 = no stronger than a breeze; above 1 costs more CPU |
| `windFire` | true | Wind steers fire: faster downwind, slower upwind, embers in gales |
| `snowBlockGravity` | true | Snow blocks with nothing under them fall when something nearby changes |
| `icicleMaxLength` | 3 | Longest an icicle grows, in blocks |
| `meltRunoff` | true | Melting snow (and, in `NEAR_PLAYER`, rain) runs off as streams and fills valleys and river banks (off: it only raises the water balance) |
| `meltwaterPerLayer` | 0.1 | Water units per melted snow layer (8 units = 1 block of water; 0.1 is the real 10:1 ratio) |
| `runoffDryRate` | 1.0 | How fast meltwater ponds and floods dry up |
| `maxRunoffBlocks` | 20000 | Cap on meltwater pond blocks, and separately on flowing runoff blocks shown |
| `runoffParcelsPerTick` | 256 | Performance: runoff water particles moved a block downhill per tick (too few and streams run slowly) |
| `floodScour` | true | Running meltwater and rising water wash away snow and carry leaf piles to the shore |
| `riverDrainRate` | 1.0 | How fast raised rivers and lakes drain downstream toward the sea (higher water drains faster) |
| `avalancheTreeForce` | 60 | Energy (snow layers × speed²) an avalanche spends to snap a tree; less and the tree stops it |
| `avalancheReleaseRadius` | 16 | How far a slab avalanche's crack runs across the slope |
| `avalancheSlabLayers` | 4 | Snow at least this deep on a steep slope goes when the slab releases |
| `avalancheMaxCells` | 400 | Most columns of snow one avalanche carries (performance) |
| `canopySnowLayers` | 2 | Snow a tree crown holds; the rest evaporates or drops through |
| `snowSettling` | true | Deep snow packs down so the snowpack levels off |
| `avalancheRubble` | true | Snapped trees and smashed blocks are buried in the deposit and left as rubble when it melts |
| `woodRot` | true | Wood standing in water rots into Rotten Wood and crumbles |
| `woodRotRate` | 1.0 | Rot speed. At 1, flooded planks rot through in about a day and a half of summer |
| `structuralCollapse` | true | Parts of a building that lose their support fall (spans also count with `FULL_COLLAPSE`) |
| `buildingStress` | true | Overhangs past their span creak and crack when you build or remove a support, then fall if not propped up in time |
| `buildingStressInCreative` | false | Building stress also applies in Creative (for testing builds) |
| `stressGraceSeconds` | 15 | Time to prop up an overhang one block past its limit; further past is faster, at least 3 s |
| `spanWood` / `spanLogs` / `spanStone` / `spanFragile` | 6 / 8 / 12 / 3 | Blocks of horizontal span each material carries from its nearest support (planks and light blocks / logs / stone, brick and anything blast-resistant / glass and placed leaves) |
| `temperature` | true | Rooms hold heat, heat conducts through blocks, heated roofs shed their snow |
| `temperatureUnit` | `CELSIUS` | Client: `CELSIUS` or `FAHRENHEIT` |
| `heatCellsPerTick` | 4000 | Performance: blocks of the heat field updated per tick (how fast heat spreads) |
| `maxHeatCells` | 60000 | Cap on blocks the heat field tracks |
| `smoke`, `smokeDamage` | true | Campfire smoke fills closed rooms; breathing it hurts |
| `lavaGlass` | true | Sand touching lava turns to glass |
| `mobTemperature` | true | Blizzards freeze skeletons into strays; desert sun dries zombies into husks |
| `animalsSeekShade` | true | Grazing animals stand in the shade on hot afternoons |
| `freezingTemperature` | -20 | Exposed players freeze below this air temperature (°C), blizzard or not |
| `huskTemperature` | 30 | Zombies dry into husks in sun at or above this (°C) |
| `shadeTemperature` | 24 | Animals seek shade at midday at or above this (°C) |
| `temperatureHud`, `heatTint`, `thermals` | true | Client: temperature display; stone next to lava glows; hot ground lifts an elytra |
| `controlWeather`, `leaves`, `snowAccumulation`, `windDrifts`, `avalanches`, `ice`, `icicles`, `wildfires`, `blizzardDamage`, `winterDormancy`, `seasonalColors` | true | Turn individual features on or off |

`/seasons config` lists every setting.

## Commands (permission level 2 except `info`)
- `/seasons info`: season, day, temperature shift, water balance, wind, storm
- `/seasons set <spring|summer|autumn|winter>`
- `/seasons storm <0-1>`, `/seasons clear`, `/seasons drystorm`
- `/seasons wind <degrees> <strength>`: 0° = east, 90° = south; lasts 5 minutes
- `/seasons water <-1..1>`: force a drought or a flood
- `/seasons avalanche <layers>`: release one in front of you
- `/seasons simulate <columns>`: fast-forward the world simulation around you. Big runs are spread over the following ticks (20 ms each) and report when done, so the server keeps running
- `/seasons temperature` (anyone): the air temperature where you stand, the outdoor temperature, and the room you're in
- `/seasons heatmap`: toggles an overlay of block temperatures through what you're looking at
- `/seasons snowstats`: snow depth report around you (average and deepest columns, spikes)
- `/seasons profile`: snow depth and surface height of the 40 columns downwind of you, to see the shape of a drift

## Building
Gradle needs **JDK 25** to run (Loom 1.20). The 26.4.1 build targets Java 25; the 1.21.1 build targets Java 21.
```
set JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot
gradlew build        # 26.4.1 jar in build/libs
gradlew runClient    # dev client
gradlew buildAll     # jars for every supported version in release/
```
`master` targets the latest Minecraft. Older versions live on branches (`mc/1.21.1`), checked out as git worktrees next to this folder: `../MCSeasons-1.21.1` and `../Microparts-1.21.1` (`git worktree add ../MCSeasons-1.21.1 mc/1.21.1`). `buildAll` publishes each Microparts version to the local Maven repository, builds each version and copies the jars to `release/` as `mcseasons-<version>+mc<minecraft>.jar`. Fixes made on `master` need cherry-picking onto `mc/1.21.1`.

## How it works
Weather acts on every ticking chunk in the overworld, the same chunks vanilla random-ticks (`ServerLevelMixin` → `WorldSim`), a few random columns per chunk per tick. The cost scales with the loaded area and is set by `columnsPerChunkPerTick`.
Every water change it makes is recorded in world data (`SeasonState.flooded` / `dried` / `runoff` / `streams`), so floods recede and droughts end cleanly. Thin water lines are drawn with the bundled Microparts library (`../Microparts`, published to the local Maven repository with `./gradlew publishToMavenLocal` before building this mod). Snowmelt and rain runoff move downhill as water particles (`Runoff`), each a block every few ticks, a capped number of moves per tick. The flowing blocks they show are held in memory; vanilla's fluid ticks on them are postponed, so after a restart vanilla dries up any left over. Where raised water drains to is searched once per area and cached for two minutes. Rot progress (`SeasonState.rot`) and buried avalanche debris (`SeasonState.rubble`) are saved with the world. Debris is kept as data, not blocks, until its snow melts. Wood rot is checked by the same column simulation (`WoodRot`). Structural checks (`Collapse`) only run where rot or an avalanche removed something, a couple per tick, and give up on structures over 2048 blocks.
Finite water (`WaterSim`) keeps a volume per water cell in memory: one cell per column of a water body, keyed by the block it stands on. Cells only move while something changes (a queue of moving cells, `waterCellsPerTick` per tick). Water nobody has touched joins the simulation when the column sweep passes over it, or when a player breaks a block next to it. After a restart, volumes are rebuilt from the water blocks. Rain falling on land runs downhill as the same particles as snowmelt.
Biome temperature is shifted by season (`BiomeMixin`), which makes vanilla snowfall and rain follow the seasons too.
Temperature (`Thermal`) is an excess over the outdoor air, so the weather changes without the field moving. Heated rooms (`ThermalRoom`) are found by a flood fill of the indoor air (up to 4096 blocks; bigger spaces are open air; air under a flue, a shaft walled in all round and no more than 2×2, still counts as indoors) and solved as one zone with a heat balance; they're worked out again every 5 seconds and whenever a block in or around them changes. Heat in solid blocks is a sparse field relaxed a capped number of blocks per tick (`heatCellsPerTick`), reading room air on one side of a wall and outdoor air on the other. Heat sources are found by searching the sections around each player and by watching block changes. None of it is saved: it's rebuilt near players after a restart, and forgotten 160 blocks from everyone. The stone glow is a client tint (vanilla's stone, cobblestone, deepslate, andesite, diorite, granite and tuff models are replaced by tintable copies).
