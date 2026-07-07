# AI Custom NPCs Implementation Plan

## Product Target

Build a Fabric 1.20.1 mod inspired by the authoring power of Custom NPCs, but designed around AI-assisted quest creation, dynamic dialogue, generated quest props, and server-safe runtime rules.

The mod should feel like this to an admin:

1. Open an in-game editor tool.
2. Place or select an NPC.
3. Describe who they are and what quest they belong to.
4. Mark buildings, paths, spawn areas, and quest locations.
5. Let the AI draft dialogue, quest stages, and quest items.
6. Review and approve the generated JSON.
7. Playtest the quest in-world.

The mod should feel like this to a player:

1. Talk to an NPC naturally.
2. Get nudged toward goals without rigid dialogue trees.
3. See NPCs move through the world at story beats.
4. Pick up quest-specific items that look and behave correctly.
5. Experience background NPCs reacting to the story without every NPC needing full intelligence.

## Custom NPCs Benchmark

The old Custom NPCs style of mod had several important pillars:

- In-game NPC creation tools.
- NPC appearance and stats.
- Dialog and quest systems.
- Roles and jobs.
- Factions and relationships.
- Scriptable behaviors.
- Extra items and blocks for adventure maps.

This project should keep the spirit of those systems, but replace brittle manual authoring with AI-assisted authoring where it actually helps.

The key difference: AI should not be the quest engine. AI should be the writer, improviser, planner assistant, and texture prompt generator. The actual quest engine should remain deterministic, validated, and server-authoritative.

## Non-Negotiable Architecture Rule

Never let the LLM directly execute code, commands, arbitrary scripts, or unvalidated JSON.

Use this flow instead:

```text
Admin intent -> LLM draft -> schema validation -> admin approval -> saved quest data -> deterministic runtime
```

During gameplay:

```text
Player message -> context builder -> LLM response -> response filter -> NPC says/acts -> quest engine validates progression
```

The LLM can suggest. The server decides.

## Main Systems

### 1. Admin Tool System

The admin wand is the in-world entry point for creating content.

Core wand modes:

- `select`
- `npc`
- `dialogue`
- `quest`
- `place`
- `building`
- `waypoint`
- `spawn_area`
- `item`
- `test`

First implementation should use chat commands plus wand clicks. Later, build screens.

Example commands:

```text
/qf wand
/qf editor mode npc
/qf quest create bank_heist
/qf npc create mara main bank_heist
/qf place create bank
/qf waypoint add mara case_the_bank
/qf quest validate bank_heist
/qf quest publish bank_heist
```

Admin wand interactions:

- Right-click block: select point or target entity.
- Shift-right-click block: set second point for region.
- Right-click NPC: open/edit NPC.
- Shift-right-click air: cycle mode.
- Right-click with mode `waypoint`: add movement target.

### 2. Quest Data System

Store quest definitions as JSON in server config.

Recommended path:

```text
config/quest-framework/
  quests/
  places/
  archetypes/
  generated/
  schemas/
```

Reasons to prefer `config/` early:

- Easier for server admins to edit.
- Easier to generate at runtime.
- Easier to save wand-created data.

Later, support import/export as datapacks.

Required quest data:

- Quest identity.
- Admin rules.
- Stage graph.
- Objectives.
- NPC definitions.
- Dialogue guidance.
- Movement instructions.
- Quest item templates.
- Spawn rules.
- Completion rewards.
- Cleanup rules.

### 3. Place And Building Registry

Admins need to label the world so the quest engine and LLM can reason about it.

Place types:

- `point`
- `region`
- `building`
- `path`
- `spawn_area`
- `interaction_block`

Stored data:

- ID.
- Display name.
- Dimension.
- Bounds.
- Tags.
- Aliases.
- Anchors.
- Navigation points.
- Optional owner quest.

Example:

```json
{
  "id": "bank",
  "type": "building",
  "displayName": "Town Bank",
  "dimension": "minecraft:overworld",
  "bounds": {
    "min": [120, 64, -42],
    "max": [145, 82, -18]
  },
  "aliases": ["bank", "vault", "town_bank"],
  "anchors": {
    "front_door": [126, 64, -18],
    "vault": [140, 64, -36],
    "back_exit": [118, 64, -39]
  },
  "tags": ["finance", "civilian", "high_value"]
}
```

LLM prompt context should include only places relevant to the current quest, nearby player position, and current stage.

### 4. NPC Runtime

There should be two NPC tiers.

#### Main NPCs

Main NPCs are persistent quest actors.

They support:

- Quest-bound identity.
- Appearance.
- Dialogue memory.
- Stage-aware behavior.
- Movement waypoints.
- Quest item exchange.
- Relationship/trust state.
- Triggered actions.
- Optional combat settings.

Main NPCs should be real server-side entities.

#### Background NPCs

Background NPCs are atmosphere and light reactivity.

They support:

- Simple archetype.
- Temporary spawning.
- Short bark lines.
- Basic quest-stage reactions.
- Minimal persistence.
- Despawn rules.

They should not use expensive LLM calls by default. Use generated bark pools or compact local templates.

### 5. Dialogue System

Use layered dialogue instead of fully freeform chaos.

Dialogue layers:

1. Hard rules: what this NPC can never reveal or do.
2. Quest facts: stage, objectives, known places, current player progress.
3. Character identity: personality, voice, relationships.
4. Conversation memory: short recent messages and compact summary.
5. Response goal: nudge, refuse, hint, reward, warn, ask question.

Runtime output should use structured response JSON:

```json
{
  "say": "The vault ledger will not be sitting in the lobby. Watch the guard route first.",
  "emotion": "cautious",
  "intent": "hint",
  "requestedActions": [
    {
      "type": "point_to_location",
      "location": "bank.front_door"
    }
  ]
}
```

Only allow known `requestedActions`.

Safe action examples:

- `say`
- `emote`
- `look_at_player`
- `point_to_location`
- `give_quest_item`
- `take_quest_item`
- `advance_objective`
- `set_memory_flag`
- `walk_to_anchor`

Dangerous actions that should not exist:

- Run arbitrary command.
- Spawn arbitrary entity.
- Give arbitrary item ID.
- Change permissions.
- Modify world blocks without a validated behavior handler.

### 6. Quest Progression Engine

The quest engine tracks player progress independently from the LLM.

Objective types:

- `talk_to_npc`
- `read_dialogue_fact`
- `visit_place`
- `enter_region`
- `obtain_quest_item`
- `use_quest_item`
- `deliver_quest_item`
- `kill_entity_type`
- `kill_named_npc`
- `interact_block`
- `protect_npc`
- `escort_npc`
- `wait_until_time`
- `manual_admin_complete`

Quest stages should be a graph, not just a list.

Stage transition conditions:

- All objectives complete.
- Any objective complete.
- Dialogue intent reached.
- Item used.
- Location entered.
- Admin command.
- Script behavior event.

Example:

```json
{
  "id": "case_the_bank",
  "next": [
    {
      "stage": "steal_ledger",
      "when": {
        "allObjectivesComplete": true
      }
    },
    {
      "stage": "caught_by_guard",
      "when": {
        "flag": "guard_alerted"
      }
    }
  ]
}
```

### 7. Item Morphing System

Do not try to register new item types at runtime.

Register a controlled set of dummy items:

- `dummy_item`
- `dummy_tool`
- `dummy_weapon`
- `dummy_armor_helmet`
- `dummy_armor_chestplate`
- `dummy_armor_leggings`
- `dummy_armor_boots`
- `dummy_block_item`
- `dummy_key`
- `dummy_document`

Use item stack metadata to define:

- Quest ID.
- Generated item ID.
- Display name.
- Lore.
- Custom model data.
- Texture/model key.
- Behavior handler ID.
- Durability behavior.
- Equip behavior.
- Cleanup behavior.

Behavior handlers are hardcoded Kotlin classes registered by ID.

Example handlers:

- `unlock_place_anchor`
- `open_locked_door`
- `advance_stage_on_use`
- `reveal_hidden_dialogue`
- `mark_location_found`
- `apply_status_near_place`
- `deal_bonus_damage_to_quest_target`
- `protect_against_quest_hazard`

The LLM can create item JSON that references these handlers, but cannot invent new executable behavior.

### 8. Generated Texture Pipeline

Generated items need textures, but Minecraft clients need assets.

Recommended first version:

1. Admin requests generated item.
2. LLM creates item JSON and texture prompt.
3. Image model creates PNG.
4. Server saves PNG into generated resource pack folder.
5. Server assigns `custom_model_data` or model override.
6. Admin runs `/qf resourcepack build`.
7. Players receive or download the generated resource pack.

Early MVP can skip live texture generation and use preset placeholder textures.

Texture storage:

```text
config/quest-framework/generated/resourcepack/
  assets/quest-framework/textures/item/generated/
  assets/quest-framework/models/item/generated/
```

### 9. AI Service Layer

Keep all AI calls behind a service abstraction.

Interfaces:

- `DialogueProvider`
- `QuestDraftProvider`
- `ItemDraftProvider`
- `TexturePromptProvider`
- `MemorySummarizer`

This allows:

- Cloud provider now.
- Local model later.
- Mock provider for tests.
- No-AI fallback for offline servers.

AI calls must be async and rate-limited.

Server protections:

- Per-player cooldown.
- Per-NPC cooldown.
- Max context size.
- Timeout.
- Retry limit.
- Fallback response.
- Admin cost controls.
- Logging toggle.

### 10. Memory System

Use three kinds of memory.

#### Quest State

Authoritative, structured, saved.

Examples:

- Current stage.
- Completed objectives.
- Given items.
- Flags.

#### Conversation Summary

Compact text summary per player/main NPC pair.

Examples:

- "The player asked about the vault twice."
- "Mara hinted that the back alley may matter."

#### Character Facts

Admin-authored facts that should not drift.

Examples:

- "Mara secretly works for the mayor."
- "The guard does not know about the tunnel."

Never let conversation memory override quest state or admin-authored facts.

### 11. Scripting Without Unsafe Scripts

Custom NPCs style scripting is powerful, but risky if copied directly into an AI-generated system.

Use a behavior registry instead:

```kotlin
interface QuestBehavior {
    val id: Identifier
    fun validate(config: JsonObject): ValidationResult
    fun handle(event: QuestEvent, context: QuestContext): BehaviorResult
}
```

Quest JSON can configure existing behaviors:

```json
{
  "behavior": "quest-framework:open_locked_door",
  "config": {
    "place": "bank",
    "anchor": "vault",
    "requiresItem": "vault_key"
  }
}
```

Later, add an advanced admin-only script pack system, but do not make AI-generated arbitrary scripts part of the base system.

### 12. Persistence

Separate definition data from runtime data.

Definition data:

```text
config/quest-framework/quests/bank_heist.json
config/quest-framework/places/overworld.json
```

Runtime data:

```text
world/quest-framework/player-progress/
world/quest-framework/npc-state/
world/quest-framework/conversation-memory/
```

Autosave runtime state periodically and on server stop.

### 13. Networking

Client/server packets needed:

- Open editor screen.
- Sync selected wand mode.
- Sync editor form changes.
- Preview NPC dialogue.
- Display NPC chat UI.
- Show quest log.
- Show validation errors.
- Trigger NPC gesture/emote.
- Sync generated item display info.

Keep all authoritative changes server-side.

### 14. In-Game UI Roadmap

MVP can be command-heavy, but the target product needs screens.

Screens:

- NPC editor.
- Quest editor.
- Stage editor.
- Place editor.
- Item editor.
- Dialogue test screen.
- Validation results screen.
- Quest log screen.

NPC editor tabs:

- Identity.
- Appearance.
- Stats.
- AI behavior.
- Dialogue.
- Quest role.
- Movement.
- Memory.
- Advanced.

### 15. Recommended Package Layout

```text
src/main/kotlin/quest_framework/flood/
  QuestFramework.kt
  registry/
    ModItems.kt
    ModEntities.kt
  command/
    QuestFrameworkCommands.kt
  admin/
    AdminWandItem.kt
    WandMode.kt
    SelectionState.kt
  quest/
    QuestDefinition.kt
    QuestStage.kt
    QuestObjective.kt
    QuestRegistry.kt
    QuestProgress.kt
    QuestEngine.kt
  place/
    PlaceDefinition.kt
    PlaceRegistry.kt
    Region.kt
  npc/
    QuestNpcEntity.kt
    NpcDefinition.kt
    NpcRuntimeState.kt
    NpcSpawner.kt
    NpcMovementController.kt
  dialogue/
    DialogueContext.kt
    DialogueProvider.kt
    DialogueResponse.kt
    DialogueService.kt
    PromptBuilder.kt
  item/
    QuestItemMetadata.kt
    QuestItemService.kt
    QuestItemBehavior.kt
    DummyItem.kt
  behavior/
    QuestBehavior.kt
    BehaviorRegistry.kt
    handlers/
  ai/
    AiClient.kt
    AiConfig.kt
    AiRateLimiter.kt
  persistence/
    JsonStorage.kt
    Validation.kt
  network/
  client/
```

## Build Phases

### Phase 0: Foundation

Goal: turn the template into a real mod base.

Tasks:

- Fix mod metadata.
- Add Kotlin serialization or Gson/Moshi decision.
- Add command registration.
- Add item registration.
- Add logger helpers.
- Add config folder bootstrap.
- Add basic validation result type.

Deliverable:

- `/qf status` works.
- Config folders are created.
- Admin wand item exists.

### Phase 1: Places And Wand Selection

Goal: admins can mark the world.

Tasks:

- Add wand modes.
- Add two-point block selection.
- Add place creation command.
- Save/load place JSON.
- Add region contains checks.
- Add anchor creation.
- Add place list command.

Deliverable:

- Admin can select the bank building, name it `bank`, add anchors, restart server, and the place still exists.

### Phase 2: Static NPCs

Goal: create and persist basic NPCs.

Tasks:

- Register custom NPC entity.
- Add NPC definition JSON.
- Add spawn/despawn logic.
- Add display names.
- Add basic interaction.
- Add fixed dialogue lines.
- Add NPC editor commands.

Deliverable:

- Admin can create `Mara`, place her in the world, and players can talk to her.

### Phase 3: Static Quests

Goal: deterministic quests work without AI.

Tasks:

- Define quest schema.
- Load quest definitions.
- Track per-player progress.
- Add quest stage engine.
- Implement objective handlers.
- Add quest log command.
- Add start/complete flow.

Deliverable:

- A player can start `bank_heist`, visit the bank, talk to Mara, receive completion text, and save progress across restart.

### Phase 4: Quest Items

Goal: dummy items become quest props.

Tasks:

- Register dummy item set.
- Add quest item metadata.
- Add generated display names and lore.
- Add custom model data field.
- Add cleanup rules.
- Add behavior registry.
- Implement first behavior handlers.

Deliverable:

- The quest can give a `Vault Key`, detect its use near the vault anchor, and remove or keep it based on admin rules.

### Phase 5: NPC Movement

Goal: story actors move.

Tasks:

- Add waypoint definitions.
- Attach movement to stages.
- Use Minecraft pathfinding where possible.
- Add teleport fallback if pathfinding fails too long.
- Add escort objective.
- Add arrival triggers.

Deliverable:

- Mara walks from alley to bank when the quest enters `case_the_bank`.

### Phase 6: AI Dialogue

Goal: main NPCs can talk dynamically.

Tasks:

- Add AI config.
- Add dialogue provider interface.
- Add mock provider.
- Add real provider.
- Add prompt context builder.
- Add structured response parser.
- Add fallback dialogue.
- Add cooldown/rate limits.
- Add conversation summaries.

Deliverable:

- Player can ask Mara natural questions and get stage-aware responses that do not override quest rules.

### Phase 7: AI Authoring Assistant

Goal: admins can describe content and get validated drafts.

Tasks:

- Add quest draft command/UI.
- Add NPC draft command/UI.
- Add item draft command/UI.
- Validate generated JSON.
- Show validation errors.
- Require admin approval before saving.
- Save generated drafts to `generated/drafts`.

Deliverable:

- Admin can type: "Create a bank robbery quest with a cautious thief NPC and a vault key", review the generated quest, and publish it.

### Phase 8: Background NPCs

Goal: quests feel populated.

Tasks:

- Add background NPC archetypes.
- Add spawn areas.
- Add stage-based bark pools.
- Add cheap reaction system.
- Add despawn cleanup.
- Add max count rules.

Deliverable:

- The bank has guards and civilians who react during quest stages without expensive per-NPC AI.

### Phase 9: Generated Textures

Goal: generated props look unique.

Tasks:

- Add texture prompt generation.
- Add image generation integration or import folder.
- Add generated resource pack builder.
- Add model override generation.
- Add server resource pack delivery config.

Deliverable:

- Generated `Vault Key` has a custom texture visible to players using the generated pack.

### Phase 10: Full Editor UI

Goal: make it usable like a real content tool.

Tasks:

- Add editor screens.
- Add tabs and forms.
- Add validation previews.
- Add dialogue simulator.
- Add quest graph viewer.
- Add item preview.
- Add import/export.

Deliverable:

- Admins can build and test a quest mostly in-game without editing JSON manually.

## MVP Scope

The first playable MVP should include:

- Admin wand.
- Named places.
- Basic custom NPC entity.
- Static dialogue.
- Static quest stages.
- Dummy item metadata.
- Basic quest item use.
- Per-player quest progress.
- JSON save/load.

Do not include in MVP:

- Live texture generation.
- Full editor GUI.
- Complex combat.
- Background NPC swarms.
- Long-term memory.
- AI-generated scripts.

Once the deterministic skeleton works, add AI dialogue. Once AI dialogue works, add AI authoring. This order matters because the AI needs stable rails to run on.

## Suggested First Vertical Slice

Build one complete tiny quest:

```text
Quest: bank_heist_test
NPC: Mara
Place: bank
Item: Vault Key
Stages:
  1. Talk to Mara.
  2. Visit bank front door.
  3. Receive Vault Key.
  4. Use Vault Key at vault anchor.
  5. Return to Mara.
```

This slice tests every important system without needing the whole dream at once.

## Hard Problems To Plan Around

### NPC Pathfinding

Minecraft pathfinding can fail in player-built structures. Store waypoints and anchors, then use pathfinding first and a controlled teleport fallback only when needed.

### Resource Packs

Generated textures are possible, but clients need assets. Treat generated textures as a resource-pack build pipeline, not a magic runtime item registration system.

### LLM Cost And Lag

Do not call an LLM on every NPC tick. Only call when a player starts dialogue or an admin requests generation.

### Prompt Drift

NPCs may improvise outside the intended story. Keep stage goals, secrets, forbidden facts, and allowed actions in every prompt. Parse structured output and reject invalid actions.

### Safety

The mod is admin-facing and may touch server files. Validate paths, JSON, behavior IDs, item IDs, and resource-pack output.

### Multiplayer State

Quest state should usually be per player, but some events may be global. The quest schema needs to mark state scope:

- `player`
- `party`
- `global`

## Data Model Summary

Definitions:

- `QuestDefinition`
- `QuestStage`
- `QuestObjective`
- `NpcDefinition`
- `PlaceDefinition`
- `QuestItemDefinition`
- `NpcArchetype`
- `BehaviorDefinition`

Runtime:

- `PlayerQuestProgress`
- `NpcRuntimeState`
- `ConversationMemory`
- `GeneratedItemInstance`
- `QuestEvent`

Services:

- `QuestRegistry`
- `QuestEngine`
- `PlaceRegistry`
- `NpcRuntime`
- `DialogueService`
- `QuestItemService`
- `BehaviorRegistry`
- `AiService`
- `JsonStorage`

## Final Shape

The end goal is not just "NPCs that talk with AI." The end goal is an AI-powered adventure authoring framework:

- Custom NPCs-style world editing.
- Quest framework-style deterministic progression.
- LLM-powered dialogue and drafting.
- Generated props and textures.
- Safe server-side validation.
- In-game authoring good enough that admins can build stories without leaving Minecraft.

