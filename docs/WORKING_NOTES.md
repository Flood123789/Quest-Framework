# Quest Framework Working Notes

Last updated: 2026-07-05

This file is the running "where are we and what am I thinking?" notebook for the mod. Keep this updated after meaningful implementation sessions.

## Current State

The mod now has a playable deterministic quest framework with AI dialogue layered on top.

Working vertical slices:

- `bank_heist_test`
  - Mara NPC.
  - Bank place and anchors.
  - Vault key.
  - Vault door use.
  - Quest gold bars.
  - Quest chest refill/cleanup.
  - Mara takes a percent cut on completion.
- `skeleton_horde_test`
  - Farmer NPC.
  - Stage-spawned skeletons.
  - Counted kill objective.
  - Quest item drops.
  - Item turn-in.

## What Was Just Added

Recent work added:

- Stage scripted interactions for RP/cutscene moments.
- Editor overlay toggle on the admin wand, now default-on for fresh wands.
- Floating editor labels for places, anchors, NPC path nodes, and tracked quest chests.
- Overlay crash fix: render all wire boxes first, then labels last; renderer now disables the overlay after any unexpected render exception instead of crashing the client.
- Reusable/shared NPC lookup.
- Mob adoption as NPCs.
- NPC definitions now include `entityType`.

Useful commands:

```text
/qf wand overlay on
/qf wand overlay off
/qf npc adopt shared sheep_friend Wooliam
```

Adoption flow:

1. Hold the admin wand.
2. Right-click an existing mob.
3. Run `/qf npc adopt <quest|shared> <npc_id> <Display Name>`.
4. The selected mob becomes a managed NPC.

## Current Mental Model

The mod is split into four layers:

```mermaid
flowchart TD
    Authoring["Authoring tools: wand, commands, later GUI"]
    Definitions["Definition data: quests, NPCs, places, items"]
    Runtime["Runtime engine: objectives, stages, progress, hooks"]
    Flavor["Flavor layer: AI dialogue, fallback lines, generated text"]

    Authoring --> Definitions
    Definitions --> Runtime
    Runtime --> Flavor
    Flavor --> Runtime
```

The runtime should stay deterministic. AI should make characters and authoring richer, but not be trusted to mutate the world or progress quests without validated events.

## Current Architecture Notes

### Storage

- Config:
  - `run/config/quest-framework/quest-framework.json`
  - `run/config/quest-framework/quests/<quest_id>/quest.json`
  - `run/config/quest-framework/quests/<quest_id>/npcs/<npc_id>.json`
  - `run/config/quest-framework/places/<place_id>.json`
- World runtime:
  - `<world>/quest-framework/player-progress/<player_uuid>.json`
  - `<world>/quest-framework/npc-memory/<quest>/<npc>.json`
  - `<world>/quest-framework/quest-item-containers.json`

### Main Runtime Hooks

```mermaid
sequenceDiagram
    participant Player
    participant QuestEngine
    participant NPCs
    participant Items
    participant Mobs
    participant Interactions
    participant Dialogue

    Player->>QuestEngine: start quest
    QuestEngine->>NPCs: return to start / stage movement
    QuestEngine->>Items: refill tracked quest containers
    QuestEngine->>Mobs: spawn stage quest mobs
    QuestEngine->>Interactions: queue stage interactions
    Player->>Dialogue: right-click NPC / chat
    Dialogue->>QuestEngine: talk objective event
    Player->>Items: use quest item
    Items->>QuestEngine: use item event
    Player->>Mobs: kill quest mob
    Mobs->>QuestEngine: kill objective event
    QuestEngine->>Player: quest update / completion
```

### NPC Reuse

NPC lookup now tries:

1. Exact quest NPC.
2. `shared/<npc_id>`.
3. `global/<npc_id>`.
4. Unique NPC ID fallback if only one exists.

Thought: long term, this should become an explicit actor/reference system so a quest can say "use shared Mara as `mara` in this quest" and validation can catch duplicates.

### Editor Overlay

Current overlay works locally while holding the wand:

- Selection box: cyan.
- Place/building bounds: green with `Place: id (name)` labels.
- Anchors: yellow with `Anchor: place.anchor` labels.
- NPC path nodes: purple with `Node: npc.stage #order name` labels.
- Tracked quest containers: orange with `Quest chest: quest/item xcount` labels.

Known limitation: tracked container overlay reads from the integrated server. Dedicated multiplayer needs a proper server-to-client sync packet later.

Important renderer note: do not interleave `RenderType.lines()` wire-box rendering with font label rendering. Minecraft 1.20.1 can throw `IllegalStateException: Not filled all elements of the vertex` if the shared buffer is switched mid-line batch. Collect labels and draw them after all line boxes.

## Progress Chart

```mermaid
pie title Current Implementation Progress By Major Area
    "Done / working MVP" : 62
    "Partially built" : 18
    "Not started" : 20
```

```mermaid
xychart-beta
    title "Feature Maturity"
    x-axis ["Core Quest", "NPCs", "Dialogue", "Items", "Mobs", "Interactions", "Overlay", "GUI", "AI Drafting", "Textures"]
    y-axis "Maturity" 0 --> 5
    bar [4, 4, 3, 4, 3, 3, 2, 0, 0, 0]
```

Maturity scale:

- `0`: not started.
- `1`: planned.
- `2`: rough prototype.
- `3`: working MVP.
- `4`: playable and repeatedly tested.
- `5`: polished.

## Decisions Made

| Decision | Reason |
| --- | --- |
| JSON definitions in config folder | Easy to author, inspect, generate, and reload. |
| Per-player quest progress for v1 | Keeps multiplayer behavior predictable early. |
| Dummy/vanilla item stacks with NBT | Avoids impossible runtime item registration. |
| AI cannot advance quest state directly | Server remains authoritative. |
| Admin waypoints are allowed | Minecraft pathfinding needs help in custom builds. |
| Stage interactions are scripted JSON actions | Gives cutscene/RP power without arbitrary scripts. |
| Shared NPC namespace exists | Lets characters recur across multiple quests. |
| Existing mobs can be adopted as NPCs | Supports sheep NPCs, cats, villagers, etc. without custom renderer work. |

## Open Questions

- Should shared NPCs live under `quests/shared/npcs`, or should they move to a separate `config/quest-framework/npcs/shared` folder?
- How should quests explicitly link shared NPCs to local actor names?
- Should stage interactions wait for NPC arrival before firing, or stay simple `delayTicks` for now?
- How should the overlay work on dedicated servers?
- Should quest item containers be per-player instanced in the future for party/multiplayer quests?
- What is the smallest useful GUI screen: quest status viewer, stage editor, or wand target inspector?

## Current Short-Term Plan

```mermaid
flowchart LR
    A["Now: runtime features work"] --> B["Add authoring commands for mobs/interactions"]
    B --> C["Add quest validation"]
    C --> D["Add simple editor GUI"]
    D --> E["Add AI drafting"]
    E --> F["Add generated texture/resource-pack pipeline"]
```

Recommended next implementation steps:

1. Add `/qf interaction add/list/clear`.
2. Add `/qf mobspawn add/list/clear`.
3. Add `/qf quest validate <quest>`.
4. Add an overlay/inspect command that reports nearest anchor/node/chest under the cursor.
5. Begin GUI with a read-only quest viewer before editable forms.

## Known Rough Edges

- Overlay labels are not rendered yet; colors help, but names would be better.
- Overlay container data is local/integrated-server only right now.
- Shared NPC fallback can become ambiguous if multiple quests have the same `npcId`.
- Most quest editing still requires commands or JSON.
- Stage interactions are delay-based, not event/arrival-based yet.
- Adopted NPCs are still just mobs with managed tags; they do not have custom models or animations beyond vanilla mob behavior.
- AI dialogue can still be dry depending on model/personality/fallback data.

## Test Commands To Remember

Build:

```powershell
.\gradlew.bat compileKotlin --no-daemon
.\gradlew.bat compileJava processResources --no-daemon
```

Bank slice:

```text
/qf quest reload
/qf quest start bank_heist_test
/qf quest status
/qf item inspect
```

Skeleton slice:

```text
/qf quest reload
/qf npc create skeleton_horde_test farmer_ella Ella Reed
/qf quest start skeleton_horde_test
```

Overlay:

```text
/qf wand
/qf wand overlay on
/qf wand overlay off
```

Adopt a mob:

```text
/qf wand
Right-click a mob with the wand.
/qf npc adopt shared sheep_friend Wooliam
```

## Maintenance Rule

After each meaningful feature session, update:

- What changed.
- What is known to work.
- What is rough.
- The next recommended step.
- Any new commands or JSON shapes.
