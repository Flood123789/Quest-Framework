# Planning Mode Roadmap

## Project North Star

Build an AI-powered successor to the Custom NPCs style of mod: in-game NPC creation, quest authoring, dialogue, roles, jobs, places, items, and scripted adventure behavior, but with AI helping admins write and run richer content.

The important rule is that AI should make authoring and dialogue feel alive, while the mod itself stays deterministic and safe.

In plain terms:

```text
Custom NPCs authoring power + AI dialogue + AI drafting + safe quest engine
```

## Core Product Loop

The admin loop should eventually be:

1. Use an admin wand.
2. Select a place, building, NPC, waypoint, or item.
3. Describe what should happen.
4. Let the AI draft structured quest data.
5. Review and approve the draft.
6. Test the quest in-world.
7. Publish it for players.

The player loop should be:

1. Meet an NPC.
2. Talk naturally.
3. Receive hints and objectives.
4. Visit named places.
5. Use quest-specific items.
6. See NPCs react, move, and remember quest-relevant events.

## Architecture Principle

The LLM is not the game engine.

The LLM can:

- Write dialogue.
- Draft quest JSON.
- Draft NPC personalities.
- Draft item descriptions.
- Generate texture prompts.
- Summarize conversation memory.
- Suggest safe actions.

The LLM cannot:

- Run commands.
- Execute arbitrary scripts.
- Register new Minecraft content at runtime.
- Advance quest state without validation.
- Modify the world directly.
- Give arbitrary items.
- Bypass admin rules.

All LLM output must pass through:

```text
schema validation -> behavior validation -> optional admin approval -> deterministic runtime
```

## High-Level System Map

### Admin Authoring

- Admin wand.
- Wand modes.
- Commands.
- Later, GUI screens.
- Selection state.
- Validation reports.
- Draft review workflow.

### World Knowledge

- Named places.
- Buildings.
- Regions.
- Anchors.
- Spawn areas.
- Movement paths.
- Keyword aliases.

### NPC System

- Main NPCs for important story characters.
- Background NPCs for atmosphere.
- NPC definitions saved as JSON.
- Runtime state saved separately.
- Movement and interaction behavior.

### Quest System

- Quest definitions.
- Stage graph.
- Objectives.
- Rewards.
- Quest flags.
- Per-player progress.
- Optional global progress.

### Dialogue System

- Prompt context builder.
- AI dialogue provider.
- Mock dialogue provider.
- Structured dialogue response parser.
- Fallback lines.
- Conversation memory summaries.

### Item System

- Dummy base items.
- Quest item metadata.
- Custom display name and lore.
- Custom model data.
- Safe behavior handlers.
- Cleanup rules.

### AI Generation System

- Quest draft generation.
- NPC draft generation.
- Item draft generation.
- Texture prompt generation.
- Admin approval queue.
- Generated resource pack pipeline.

## Recommended Build Order

### Phase 0: Mod Foundation

Purpose: turn the Fabric template into a real project base.

Build:

- Correct mod metadata.
- Central logger.
- Config directory bootstrap.
- `/qf` command root.
- Permission checks for admin commands.
- Basic JSON storage helper.
- Validation result model.

Acceptance criteria:

- Server starts cleanly.
- `/qf status` works.
- `config/quest-framework/` is created.
- Admin-only command checks work.

Do not build yet:

- AI calls.
- NPC entity.
- Full GUI.

### Phase 1: Admin Wand And Selection

Purpose: give admins an in-world editing tool.

Build:

- Admin wand item.
- Wand mode enum.
- Per-admin selection state.
- Block position selection.
- Two-point region selection.
- Mode cycling.
- Chat feedback.

Acceptance criteria:

- Admin can get the wand.
- Admin can select a point.
- Admin can select a region.
- Admin can switch wand modes.
- Selection survives until changed or cleared.

Do not build yet:

- Fancy editor screen.
- AI authoring.

### Phase 2: Place And Building Registry

Purpose: let quests understand named locations.

Build:

- `PlaceDefinition`.
- `Region`.
- `PlaceRegistry`.
- Save/load place JSON.
- Commands for create/list/delete.
- Anchors inside places.
- Alias/tag support.

Acceptance criteria:

- Admin can select a building and save it as `bank`.
- Admin can add anchors like `front_door`, `vault`, and `back_exit`.
- Places reload after server restart.
- Code can ask whether a player is inside a place.

Do not build yet:

- NPC pathfinding.
- Generated building descriptions.

### Phase 3: Static NPCs

Purpose: place simple NPCs before adding AI.

Build:

- Custom NPC entity registration.
- Basic NPC renderer or temporary existing entity approach.
- `NpcDefinition`.
- NPC spawn command.
- NPC save/load.
- Display name.
- Basic interaction event.
- Fixed dialogue lines.

Acceptance criteria:

- Admin can create `Mara`.
- Mara appears at a chosen location.
- Player can right-click Mara and see a fixed line.
- Mara respawns/reloads correctly.

Do not build yet:

- AI dialogue.
- Complex skins.
- Combat roles.

### Phase 4: Static Quest Engine

Purpose: make quests work without AI.

Build:

- `QuestDefinition`.
- `QuestStage`.
- `QuestObjective`.
- `PlayerQuestProgress`.
- Quest loading.
- Quest start/completion.
- Objective handlers.
- Stage transitions.
- Quest log command.

Initial objective types:

- `talk_to_npc`
- `enter_place`
- `visit_anchor`
- `obtain_item`
- `use_item`
- `return_to_npc`

Acceptance criteria:

- Player can start a quest.
- Player can complete objectives.
- Progress saves across restart.
- Quest completion is deterministic.

Do not build yet:

- Branching AI plans.
- Dynamic quest generation.

### Phase 5: Dummy Quest Items

Purpose: support generated-looking items without runtime item registration.

Build:

- Dummy item registry.
- Quest item metadata.
- Display name/lore rendering.
- Quest item creation service.
- Cleanup rules.
- First safe behavior handlers.

Initial dummy items:

- `dummy_item`
- `dummy_key`
- `dummy_tool`
- `dummy_weapon`
- `dummy_block_item`
- `dummy_armor_helmet`
- `dummy_armor_chestplate`
- `dummy_armor_leggings`
- `dummy_armor_boots`

Initial behavior handlers:

- `advance_stage_on_use`
- `unlock_anchor`
- `mark_objective_complete`
- `trigger_dialogue`

Acceptance criteria:

- Quest can give a `Vault Key`.
- The key has custom name/lore.
- Using it at the vault anchor advances the quest.
- The key is removed or kept based on quest config.

Do not build yet:

- Live texture generation.
- Arbitrary scripts.

### Phase 6: NPC Movement

Purpose: make story NPCs move through quest stages.

Build:

- Waypoint definitions.
- Stage-triggered movement.
- Movement controller.
- Arrival detection.
- Pathfinding failure timeout.
- Optional teleport fallback.

Acceptance criteria:

- Admin can mark a waypoint.
- Quest stage can tell Mara to walk to the bank.
- Arrival can trigger an objective or dialogue.
- Movement failure does not break the quest.

Do not build yet:

- Crowd simulation.
- Complex schedules.

### Phase 7: AI Dialogue

Purpose: make main NPCs dynamically conversational.

Build:

- `DialogueProvider` interface.
- Mock provider for testing.
- Real AI provider.
- Prompt context builder.
- Structured response schema.
- Response validator.
- Conversation cooldowns.
- Fallback responses.
- Conversation memory summary.

Dialogue input context:

- NPC identity.
- Quest stage.
- Completed objectives.
- Known places.
- Player quest items.
- Admin rules.
- Forbidden facts.
- Recent conversation summary.

Dialogue output:

```json
{
  "say": "The guard route matters more than the front door. Watch before you act.",
  "intent": "hint",
  "emotion": "cautious",
  "requestedActions": []
}
```

Acceptance criteria:

- Player can ask Mara a natural question.
- Mara responds in character.
- Mara knows current quest stage.
- Invalid AI actions are rejected.
- Server still works if AI is offline.

Do not build yet:

- AI-generated quests.
- AI-controlled world editing.

### Phase 8: First Vertical Slice

Purpose: prove the whole system with one complete quest.

Build this test quest:

```text
Quest: bank_heist_test
Main NPC: Mara
Place: bank
Anchors: front_door, vault, alley
Item: Vault Key
Stages:
  1. Talk to Mara.
  2. Visit bank front door.
  3. Return to Mara for Vault Key.
  4. Use Vault Key at vault anchor.
  5. Return to Mara.
  6. Complete quest.
```

Acceptance criteria:

- Quest can be authored from JSON.
- Quest can be tested by a player.
- NPC dialogue works.
- Item behavior works.
- Place detection works.
- Progress saves.
- Quest completes cleanly.

This is the first "it works" moment.

### Phase 9: AI Authoring Assistant

Purpose: let admins describe quests and get drafts.

Build:

- Draft request command.
- Quest draft provider.
- NPC draft provider.
- Item draft provider.
- Draft storage.
- Validation report.
- Admin approval command.
- Publish command.

Draft flow:

```text
/qf draft quest "A bank robbery quest with a cautious thief named Mara"
AI creates draft
mod validates draft
admin reviews errors/warnings
admin approves
quest is saved
```

Acceptance criteria:

- AI can draft a quest JSON file.
- Invalid drafts are not published.
- Admin can approve valid drafts.
- Approved quests run through the normal quest engine.

Do not build yet:

- Fully automatic quest publishing.
- AI-generated behavior code.

### Phase 10: Background NPCs

Purpose: make places feel alive without expensive AI.

Build:

- Background NPC archetypes.
- Spawn area definitions.
- Stage-based bark pools.
- Lightweight reactions.
- Despawn rules.
- Max NPC limits.

Acceptance criteria:

- Bank can spawn guards and civilians.
- Background NPCs react to quest stage.
- They despawn cleanly.
- They do not require live AI calls for every interaction.

### Phase 11: Generated Textures

Purpose: make quest items visually unique.

Build:

- Texture prompt generator.
- Generated image import folder.
- Resource pack builder.
- Model override generator.
- Custom model data mapping.
- Server resource pack config.

Acceptance criteria:

- Admin can attach a generated texture to `Vault Key`.
- Resource pack builds.
- Player sees the custom item texture.

Important constraint:

- This is a resource-pack pipeline, not dynamic runtime item registration.

### Phase 12: Full Editor UI

Purpose: make the mod feel like a real Custom NPCs successor.

Build screens for:

- NPC editor.
- Quest editor.
- Stage editor.
- Place editor.
- Item editor.
- Dialogue tester.
- Validation results.
- Quest log.

Acceptance criteria:

- Admin can build a basic quest mostly in-game.
- JSON editing becomes optional instead of required.
- Validation errors are understandable.

## First Implementation Target

The next practical target should be:

```text
Phase 0 + Phase 1 + Phase 2
```

That means:

- `/qf` command root.
- Config folder.
- Admin wand.
- Wand modes.
- Region selection.
- Place/building save/load.

This gives the project its first usable authoring foundation.

## First Test Quest Target

After static NPCs, quest engine, and dummy items exist, build:

```text
bank_heist_test
```

Do not start with a huge dynamic quest generator. Start with a small quest that forces every core system to prove itself.

## Key Technical Decisions

### JSON Storage

Use JSON for definitions because it is admin-readable, AI-friendly, and easy to validate.

Use separate runtime save files for player progress and NPC state.

### AI Calls

Use an interface layer so the mod can support:

- Real cloud AI provider.
- Local AI provider later.
- Mock provider for tests.
- Offline fallback.

### Scripts

Do not support arbitrary AI-generated scripts.

Use behavior handlers configured by JSON.

### Items

Use dummy registered items with metadata.

Do not dynamically register new Minecraft items at runtime.

### Textures

Use generated resource packs.

Do not assume clients can magically receive new assets without a pack.

### NPCs

Main NPCs are persistent and smart.

Background NPCs are lightweight and mostly non-persistent.

## Major Risks

### Scope Creep

This can balloon into a whole RPG engine. Keep the first slice tiny.

Mitigation:

- Build `bank_heist_test`.
- Delay full GUI.
- Delay generated textures.
- Delay advanced background NPCs.

### AI Drift

NPCs may say things that break the quest.

Mitigation:

- Put quest stage, secrets, allowed facts, and forbidden claims into prompts.
- Use structured outputs.
- Reject invalid actions.
- Keep quest progression deterministic.

### Pathfinding Failure

NPCs may fail to navigate player-built spaces.

Mitigation:

- Use admin waypoints.
- Use anchors.
- Add path timeout.
- Add controlled teleport fallback.

### Client Assets

Generated textures need to reach clients.

Mitigation:

- Build a generated resource pack pipeline.
- Use placeholders until that pipeline exists.

### Server Performance

LLM calls can be slow and costly.

Mitigation:

- Only call AI on dialogue/admin draft events.
- Rate-limit calls.
- Cache summaries.
- Use cheap bark pools for background NPCs.

## Success Definition

The project is on the right path when an admin can:

1. Mark a building as `bank`.
2. Create Mara as a main NPC.
3. Define a simple quest.
4. Give the player a morphed dummy item.
5. Move Mara between waypoints.
6. Let the player talk naturally with Mara.
7. Complete the quest through deterministic objectives.

That is the foundation. Everything after that is polish, scale, and magic.

