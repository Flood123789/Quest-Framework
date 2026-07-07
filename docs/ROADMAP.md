# Quest Framework Roadmap

Last updated: 2026-07-05

## North Star

Quest Framework is aiming to become an AI-powered Custom NPCs-style authoring mod for Minecraft:

- Admins build quests in-world with a wand, commands, and eventually GUI screens.
- NPCs can be authored, moved, reused, and given quest-aware AI dialogue.
- Quest logic stays deterministic and server-authoritative.
- AI helps with dialogue, drafting, and content generation, but does not directly control quest state.

## Current Product Shape

```mermaid
flowchart TD
    Admin["Admin authoring"] --> Wand["Admin wand"]
    Admin --> Commands["/qf commands"]
    Wand --> Places["Places, buildings, anchors"]
    Wand --> Paths["NPC path nodes"]
    Wand --> Chests["Quest chests"]
    Wand --> Adopt["Adopt existing mobs as NPCs"]
    Commands --> QuestJson["Quest JSON"]
    QuestJson --> Engine["Deterministic quest engine"]
    Engine --> Progress["Per-player progress"]
    Engine --> Items["Quest-tagged items"]
    Engine --> Mobs["Quest mobs and drops"]
    Engine --> Interactions["Stage interactions"]
    Engine --> Dialogue["NPC dialogue context"]
    Dialogue --> AI["OpenRouter/local/offline fallback"]
```

## Progress Snapshot

| Area | Status | Notes |
| --- | --- | --- |
| Config and AI provider setup | Done | OpenRouter/local/disabled providers, model config, timeout settings. |
| Quest JSON loading | Done | Quests load from `config/quest-framework/quests/<quest_id>/quest.json`. |
| Per-player progress | Done | Runtime progress saves under the world folder. |
| Admin wand | Working | Selection, modes, entity targeting, overlay toggle. |
| Editor overlay | Working local MVP | Shows places, anchors, NPC path nodes, tracked quest containers while holding wand. |
| Places/buildings/anchors | Working | Bounds and anchors can be authored and reloaded. |
| Managed NPCs | Working | Spawn, place, start position, respawn, right-click dialogue. |
| Reusable/shared NPCs | Working MVP | `shared`/`global` namespace plus unique NPC fallback. |
| Adopt existing mobs as NPCs | Working MVP | Wand-select mob, then `/qf npc adopt ...`; respawns as original mob type. |
| AI dialogue | Working | Stage-aware prompt, fallback dialogue, memory, anti-internal-thought filtering. |
| Dummy quest items | Working | Dummy items plus vanilla base item support, NBT identity, cleanup rules. |
| Quest containers | Working | Seed, refill, cleanup tracked quest chests/inventories. |
| Bank heist slice | Working | Mara, vault key, bank anchors, gold bars, turn-in cut. |
| Counted objectives | Working | `count` progress and actionbar/chats for progress. |
| Quest mobs | Working | Stage spawns, per-player quest mob tags, kill counting, quest drops. |
| Follow/escort objectives | Working MVP | NPC can follow player; player can follow NPC path destination. |
| Stage interactions | Working MVP | Doors, levers, buttons, containers, furnace input/fuel. |
| Admin GUI | Not started | Commands and JSON are still the main editor. |
| AI draft authoring | Not started | Planned after deterministic authoring is less painful. |
| Generated textures | Not started | Needs resource-pack pipeline. |
| Background NPC system | Not started | Planned bark-pool/archetype system. |

## Roadmap

```mermaid
gantt
    title Quest Framework Roadmap
    dateFormat  YYYY-MM-DD
    axisFormat  %b %d
    section Core Runtime
    Static quest engine                :done, core1, 2026-07-03, 1d
    NPC dialogue and movement          :done, core2, 2026-07-04, 1d
    Quest items and containers         :done, core3, 2026-07-04, 1d
    Combat mobs and drops              :done, core4, 2026-07-05, 1d
    Stage interactions                 :done, core5, 2026-07-05, 1d
    section Authoring
    Wand overlay                       :done, auth1, 2026-07-05, 1d
    Command authoring for interactions :active, auth2, 2026-07-06, 2d
    Quest validation reports           :auth3, 2026-07-08, 2d
    Admin GUI MVP                      :auth4, 2026-07-10, 5d
    section AI Authoring
    Draft quest JSON                   :ai1, 2026-07-15, 3d
    Draft NPC/item JSON                :ai2, 2026-07-18, 3d
    Draft approval workflow            :ai3, 2026-07-21, 3d
    section Visuals
    Generated resource pack builder    :vis1, 2026-07-24, 4d
    Generated item textures            :vis2, 2026-07-28, 4d
```

Dates are planning placeholders, not promises. The actual order should follow what blocks playtesting the most.

## Recommended Next Milestones

### Milestone 1: Make Authoring Less Painful

Goal: reduce JSON hand-editing and command memorization.

Tasks:

- Add commands to create/edit stage interactions.
- Add commands to create/edit quest mob spawns and drops.
- Add commands to attach shared NPCs to quests.
- Add overlay labels or chat summaries for visible anchors/path nodes/chests.
- Add `/qf quest validate <quest>` with warnings for missing anchors, unknown NPCs, bad item IDs, and missing stages.

Acceptance criteria:

- A quest can be authored mostly from wand clicks and `/qf` commands.
- Running validation catches broken references before playtesting.

### Milestone 2: Editor GUI MVP

Goal: get out of command-only editing.

Screens:

- Quest list and quest details.
- Stage list.
- Objective editor.
- NPC editor.
- Place/anchor viewer.
- Item editor.
- Validation results.

Acceptance criteria:

- Admin can open one screen and see the current quest structure.
- Admin can edit common fields without opening JSON.

### Milestone 3: Background NPCs

Goal: set dressing without expensive AI calls.

Tasks:

- Background NPC archetype JSON.
- Wand-defined spawn areas.
- Stage-based bark pools.
- Spawn/despawn rules.
- Max count and cleanup rules.

Acceptance criteria:

- A bank/farm/town can spawn simple reactive NPCs.
- They do not need live AI for every line.

### Milestone 4: AI Drafting

Goal: AI helps admins create quest data, but all output is validated.

Commands:

```text
/qf draft quest "<description>"
/qf draft npc <quest> "<description>"
/qf draft item <quest> "<description>"
/qf draft approve <draft>
```

Acceptance criteria:

- Drafts are saved separately.
- Invalid drafts never publish.
- Admin approval is required.

### Milestone 5: Generated Textures

Goal: quest items look custom without runtime item registration.

Tasks:

- Texture prompt generation.
- Generated/imported PNG folder.
- Resource-pack builder.
- Model override/custom model data mapping.
- Admin command to rebuild generated pack.

Acceptance criteria:

- A generated quest item can display a custom texture after resource-pack build.

## Feature Dependency Chart

```mermaid
flowchart LR
    Foundation["Config, commands, JSON"] --> Places["Places and anchors"]
    Foundation --> Wand["Admin wand"]
    Places --> QuestEngine["Quest engine"]
    Wand --> Places
    Wand --> NPCs["NPC authoring"]
    NPCs --> Dialogue["AI dialogue"]
    QuestEngine --> Items["Quest items"]
    QuestEngine --> Containers["Quest containers"]
    QuestEngine --> Mobs["Quest mobs"]
    QuestEngine --> Interactions["Stage interactions"]
    NPCs --> Movement["Movement and follow"]
    Movement --> Interactions
    Items --> Textures["Generated textures"]
    QuestEngine --> Validation["Quest validation"]
    Validation --> GUI["Editor GUI"]
    Dialogue --> Drafting["AI drafting"]
    Validation --> Drafting
```

## Quest Runtime Flow

```mermaid
stateDiagram-v2
    [*] --> NotStarted
    NotStarted --> Active: /qf quest start
    Active --> StageEntered: load current stage
    StageEntered --> RuntimeHooks: spawn mobs, move NPCs, queue interactions
    RuntimeHooks --> WaitingForEvents
    WaitingForEvents --> ObjectiveProgress: talk / visit / item / kill / follow
    ObjectiveProgress --> WaitingForEvents: objective incomplete
    ObjectiveProgress --> StageComplete: all objectives complete
    StageComplete --> StageEntered: nextStage
    StageComplete --> Complete: no nextStage
    Complete --> Cleanup: remove/strip quest items, despawn mobs, cleanup containers
    Cleanup --> [*]
```

## Risk Register

| Risk | Impact | Mitigation |
| --- | --- | --- |
| Command authoring becomes too clumsy | High | Build GUI after validation and command coverage. |
| AI says internal IDs or breaks immersion | Medium | Continue prompt hardening and response filtering. |
| NPC pathing fails in player-built spaces | Medium | Keep admin path nodes and teleport fallback. |
| Shared NPC quest context gets ambiguous | Medium | Prefer `shared/<npc>` and validation warnings for duplicate NPC IDs. |
| Overlay data not synced on dedicated servers | Medium | Add server-to-client editor overlay packets later. |
| Generated textures require client assets | High | Treat textures as a resource-pack pipeline, not runtime registration. |
| Scope creep into a full RPG engine | High | Keep vertical slices playable before expanding systems. |

## Near-Term Backlog

- Add `/qf interaction add/list/clear` commands.
- Add `/qf mobspawn add/list/clear` commands.
- Add `/qf npc link <quest> <sharedNpc>` or quest actor alias support.
- Add overlay labels or targeted inspect command for nearby authoring markers.
- Add quest validator.
- Add quest export/import command.
- Add party/global quest scope design before multiplayer quest sharing grows.

