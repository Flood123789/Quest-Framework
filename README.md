# Quest Framework

Quest Framework is a Fabric mod for authoring and running data-driven Minecraft
quests. Quests can coordinate stages, objectives, NPCs, places, custom items,
mobs, world interactions, dialogue, rewards, and generated textures without
requiring a new Kotlin class for every quest.

## Mod outline

This section is the quickest way to answer “what points to what?” when changing
the mod.

### Startup map

Fabric declares the entry points in `src/main/resources/fabric.mod.json`.

```text
fabric.mod.json
├─ common/server entry point → QuestFramework.onInitialize()
│  ├─ registers blocks and items
│  ├─ loads config and JSON content registries
│  ├─ registers quest, NPC, wand, command, and networking events
│  └─ initializes generated-texture storage and networking
└─ client entry point → QuestFrameworkClient.onInitializeClient()
   ├─ registers editor and quest-log packet handlers
   ├─ caches server-sent textures
   └─ registers custom item, block, and wand-overlay renderers
```

`QuestFramework.kt` is therefore the best starting point for server/common
behavior, while `QuestFrameworkClient.kt` is the starting point for visual and
client-only behavior.

### Package guide

| Package | Responsibility | Main files | Points to / is used by |
|---|---|---|---|
| root | Mod startup and shared resource IDs | `QuestFramework.kt` | Every registry and service starts here |
| `config` | Loads, normalizes, and saves mod settings | `ModConfig.kt`, `QuestFrameworkConfig.kt` | AI clients, storage registries, runtime services |
| `command` | Builds the complete `/qf` administrator command tree | `QuestFrameworkCommands.kt` | Calls nearly every authoring and runtime service |
| `quest` | Quest schema, validation, runtime state machine, progress persistence, mob spawning, interactions, notifications, and quest log data | `QuestDefinition.kt`, `QuestEngine.kt`, `QuestRegistry.kt`, `QuestValidator.kt` | NPC, place, item, editor, and notification systems |
| `npc` | Persistent quest-NPC definitions, spawning/adoption, movement, following, background crowds, and click detection | `QuestNpcRegistry.kt`, `QuestNpcMovementService.kt`, `QuestNpcFollowService.kt`, `BackgroundNpcService.kt` | Quest stages, dialogue, wand selections |
| `dialogue` | Routes player chat to a focused NPC, builds AI context, and stores short-term conversation memory | `QuestNpcConversationManager.kt`, `NpcDialogueService.kt`, `NpcMemoryService.kt` | `QuestEngine` for trusted progress; `llm` for optional AI replies |
| `place` | Named world regions and anchor points | `PlaceDefinition.kt`, `PlaceRegistry.kt` | Objectives, NPC paths, mob spawns, item use, interactions |
| `item` | Data-defined quest items, NBT metadata, rewards/cleanup, and tracked loot containers | `QuestItemDefinition.kt`, `QuestItemService.kt`, `QuestItemContainerRegistry.kt` | Quest stages, custom renderers, texture service |
| `block` | Placeable quest blocks that retain item/texture metadata in a block entity | `QuestPlaceableBlock.kt`, `QuestBlockEntity.kt` | `ModBlocks`, client block renderer |
| `admin` | Admin wand modes, per-player selections, selection events, and wand NBT | `AdminWandItem.kt`, `WandSelectionState.kt`, `AdminWandEvents.kt` | Commands and editor snapshots consume selections |
| `editor` | Server side of the in-game quest editor: snapshots, validation, saves, imports, previews, and packets | `QuestEditorNetworking.kt`, `QuestEditorSnapshot.kt` | Client editor; all content registries; AI and textures |
| `llm` | Provider-neutral HTTP clients for chat and image generation | `AiChatClient.kt`, `AiImageClient.kt` | Dialogue, quest drafting, texture generation |
| `texture` | Generates, post-processes, versions, stores, and sends quest textures | `QuestTextureService.kt`, `TexturePostProcessor.kt`, `ArmorSheetTemplate.kt` | Editor networking and client texture cache |
| `registry` | Registers the fixed Minecraft items, blocks, and block-entity types used as data-driven shells | `ModItems.kt`, `ModBlocks.kt` | Item/block services and client renderers |
| client `client` | Editor screens, quest log, live texture cache, dynamic rendering, and wand visualization | `QuestEditorScreen.kt`, `QuestItemDynamicRenderer.kt`, `QuestTextureClientCache.kt` | Receives authoritative state from server networking |

### Core quest data model

```text
QuestDefinition
├─ npcs[]  ──────────────→ QuestNpcDefinition
├─ items[] ──────────────→ QuestItemDefinition
├─ startStage ───────────→ one QuestStage.id
└─ stages[]
   ├─ objectives[] ──────→ NPC ids, place/anchor ids, item ids, or mob ids
   ├─ spawns[] ──────────→ mob definitions and quest-item drops
   ├─ interactions[] ────→ NPC/world actions at place anchors
   ├─ rewards[] ─────────→ quest items, vanilla items, messages, or cleanup
   └─ nextStage ─────────→ another stage id; blank means quest completion
```

Definitions are mutable Gson-friendly classes because the same models are
loaded from JSON, edited in the GUI, sent across the network, normalized, and
saved again. Each `normalize()` method sanitizes IDs and clamps unsafe values at
those boundaries. `QuestValidator` performs the stronger cross-reference checks
that normalization cannot do by itself.

### Runtime quest flow

```text
/qf quest start or another caller
        ↓
QuestEngine.start()
        ↓
reset NPC positions + refill tracked containers + create PlayerQuestProgress
        ↓
enter current stage
        ├─ spawn quest mobs
        ├─ schedule NPC movement/following/world interactions
        ├─ start relevant background NPC clusters
        └─ notify the player
        ↓
Minecraft events feed QuestEngine
        ├─ server tick → location, inventory, and proximity objectives
        ├─ mob killed → kill counters and configured drops
        ├─ NPC talk → dialogue objectives
        └─ quest item used → item/location objectives
        ↓
all objectives complete → grant rewards → next stage, or finish quest
        ↓
QuestProgressStore saves per-player progress in the world save
```

The server is authoritative. Client screens may edit local copies for display,
but `QuestEditorNetworking` validates and saves incoming data through the
registries before broadcasting a fresh snapshot.

### Authoring and editor flow

1. The admin wand stores a player’s selected blocks, region, or entity in
   `WandSelections`.
2. `/qf` commands or `QuestEditorScreen` turn that selection into places,
   anchors, NPC locations, paths, and tracked containers.
3. `QuestEditorClientNetworking` sends edit requests to
   `QuestEditorNetworking` on the server.
4. The server normalizes and saves through `QuestRegistry`, `PlaceRegistry`, or
   `QuestNpcRegistry`, then sends an authoritative `QuestEditorSnapshot` back.
5. `QuestValidator` reports broken IDs, missing references, and unsupported
   values without making the client the source of truth.

The command tree is assembled in `QuestFrameworkCommands.register()`. When
adding a `/qf <name>` command, both its builder function and the corresponding
`.then(nameCommands())` call in `register()` are required.

### NPC dialogue flow

Right-clicking a registered NPC focuses a conversation in
`QuestNpcConversationManager`. Normal chat is temporarily intercepted while the
player remains close enough; an escape prefix allows global chat. The manager
asks `NpcDialogueService` for a reply. That service combines trusted quest state
from `QuestEngine`, authored NPC personality/fallback lines, and private
short-term memory. If AI dialogue is enabled it calls `AiChatClient`; otherwise,
or if the request fails, it returns deterministic authored fallback dialogue.
Only `QuestEngine` changes objective state—the language model never does.

### Items, blocks, and textures

Minecraft registries cannot create arbitrary new item IDs while the game is
running, so `ModItems` and `ModBlocks` register a fixed set of dummy shells.
`QuestItemService` writes the quest/item identity and gameplay properties into
NBT. Client renderers read that identity and substitute the active texture or
block shape. When placed, quest blocks copy the same metadata into a
`QuestBlockEntity`, allowing the block renderer and pick-block behavior to
preserve the custom appearance.

`QuestTextureService` owns generated and uploaded texture versions on the
server. It uses `AiImageClient` when generation is requested, passes results
through `TexturePostProcessor`, saves the active/versioned PNGs, and sends bytes
to clients. `QuestTextureClientCache` turns those bytes into runtime Minecraft
textures used by the dynamic item and block renderers.

### Important storage locations

| Data | Location | Owner |
|---|---|---|
| Main configuration | `config/quest-framework/quest-framework.json` | `ModConfig` |
| Quest definitions | `config/quest-framework/<questsDirectory>/<quest id>/quest.json` by default | `QuestRegistry` |
| NPC definitions | Each quest folder’s `npcs/*.json` | `QuestNpcRegistry` |
| Place definitions | Configured places directory | `PlaceRegistry` |
| Generated/uploaded textures | Configured textures directory | `QuestTextureService` |
| Player quest progress | The active world save, beneath Quest Framework’s progress folder | `QuestProgressStore` |

Directory and file names can be changed in `QuestFrameworkConfig.StorageSettings`,
so prefer the path helpers in `ModConfig` instead of constructing paths directly.

### Where to start for common changes

| Goal | Start here | Then inspect |
|---|---|---|
| Add or change a command | `QuestFrameworkCommands.kt` | The service the command invokes |
| Add an objective type | `QuestDefinition.kt` | `QuestEngine.kt`, `QuestValidator.kt`, editor controls |
| Change stage transitions/rewards | `QuestEngine.kt` | `QuestMobService.kt`, `QuestItemService.kt`, notifications |
| Change quest JSON loading | `QuestRegistry.kt` | `ModConfig.kt`, normalization and validation |
| Change NPC placement or identity | `QuestNpcRegistry.kt` | Wand/editor networking |
| Change NPC speech | `QuestNpcConversationManager.kt` | `NpcDialogueService.kt`, `NpcMemoryService.kt`, `AiChatClient.kt` |
| Change places or anchors | `PlaceRegistry.kt` | Objective, mob, movement, and interaction consumers |
| Change quest item behavior | `QuestItemService.kt` | Definitions, dummy items, renderers, textures |
| Change the editor | `QuestEditorScreen.kt` | Client and server editor networking plus snapshot models |
| Change generated textures | `QuestTextureService.kt` | `AiImageClient.kt`, `TexturePostProcessor.kt`, client cache/renderers |
| Change client rendering | `QuestItemDynamicRenderer.kt` or `QuestBlockEntityRenderer.kt` | Texture cache and item/block metadata |

## Project Docs

- [Current roadmap](docs/ROADMAP.md)
- [Working notes](docs/WORKING_NOTES.md)
- [Original feature plan](docs/QUEST_FEATURE_PLAN.md)
- [Implementation plan](docs/AI_CUSTOM_NPCS_IMPLEMENTATION_PLAN.md)

## Setup

For setup instructions, please see the [Fabric Documentation page](https://docs.fabricmc.net/develop/getting-started/creating-a-project#setting-up) related to the IDE that you are using.

## License

This template is available under the CC0 license. Feel free to learn from it and incorporate it in your own projects.
