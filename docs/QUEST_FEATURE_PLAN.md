# Quest Framework Feature Plan

## Core Idea

Quest Framework lets server admins build dynamic Minecraft quests in-game. Admins use a wand-like tool to define important quest pieces: NPCs, locations, buildings, quest items, movement points, dialogue goals, and completion rules.

The mod should support LLM-driven quest characters that can improvise dialogue while still staying inside admin-defined story boundaries.

## Design Goals

- Let admins create quests without writing code.
- Keep quest data readable and editable as JSON.
- Allow LLM NPCs to speak dynamically while respecting quest state, plot points, location context, and admin rules.
- Reuse a fixed set of dummy Minecraft items instead of registering brand-new items at runtime.
- Support custom-looking quest items by changing item metadata, model/texture references, names, lore, and scripted behaviors.
- Support named world regions and buildings so quests can refer to places like `bank`, `mine`, `mayor_office`, or `old_tower`.
- Separate complex main characters from lightweight background NPCs.

## Admin Wand

The admin wand is the primary in-game authoring tool.

Expected functions:

- Create a quest.
- Create or edit an NPC.
- Mark an NPC as a main character or background character.
- Select a region or building.
- Name selected places with keywords.
- Set NPC spawn points.
- Set NPC movement waypoints.
- Define quest stages.
- Bind dialogue goals and plot points to stages.
- Define quest item templates.
- Define whether generated items are removed, kept, or transformed after quest completion.
- Preview quest state.
- Validate quest JSON before publishing.

The wand should probably use different modes instead of separate tools:

- `npc`
- `location`
- `building`
- `waypoint`
- `item`
- `stage`
- `test`

## Quest Data

JSON is a good fit for coordinating quest data because it is easy to generate, validate, diff, save, and edit by hand when needed.

Recommended split:

- One quest definition JSON per quest.
- Shared location/building registry JSON per world or server.
- Shared NPC archetype JSON for reusable personality templates.
- Shared dummy item registry JSON for mapping logical quest item types onto real mod item IDs.

Example file layout:

```text
config/quest-framework/
  quests/
    bank_heist.json
  worlds/
    overworld_places.json
  npc_archetypes/
    guard.json
    banker.json
  item_templates/
    evidence_note.json
    vault_key.json
```

## Quest JSON Shape

Example:

```json
{
  "id": "bank_heist",
  "title": "Bank Heist",
  "description": "A staged robbery quest centered around the town bank.",
  "adminRules": {
    "allowGeneratedRewards": true,
    "cleanupQuestItemsOnComplete": true,
    "maxBackgroundNpcs": 8
  },
  "locations": {
    "bank": "world:overworld_places/bank",
    "alley": "world:overworld_places/back_alley"
  },
  "characters": [
    {
      "id": "mara",
      "role": "main",
      "displayName": "Mara Voss",
      "spawn": {
        "location": "alley",
        "offset": [0, 0, 0]
      },
      "personality": "Sharp, cautious, impatient, but protective of the player.",
      "questKnowledge": [
        "Mara wants the player to recover the vault ledger.",
        "Mara knows the bank guard changes shifts at dusk.",
        "Mara should not reveal the secret tunnel unless the player is stuck."
      ],
      "movement": [
        {
          "stage": "case_the_bank",
          "target": "bank",
          "behavior": "walk"
        },
        {
          "stage": "escape",
          "target": "alley",
          "behavior": "run"
        }
      ]
    }
  ],
  "backgroundNpcs": [
    {
      "archetype": "guard",
      "count": 2,
      "spawnLocation": "bank",
      "reactsToQuest": true
    }
  ],
  "items": [
    {
      "id": "vault_key",
      "baseDummyItem": "quest-framework:dummy_key_item",
      "displayName": "Vault Key",
      "texture": "generated:bank_heist/vault_key",
      "script": "unlock_bank_vault",
      "cleanup": "remove_on_complete"
    }
  ],
  "stages": [
    {
      "id": "case_the_bank",
      "summary": "The player learns where the vault ledger is kept.",
      "objectives": [
        {
          "type": "talk_to_npc",
          "npc": "mara"
        },
        {
          "type": "visit_location",
          "location": "bank"
        }
      ],
      "dialogueGuidance": [
        "Nudge the player toward observing guard patrols.",
        "Mention the bank without directly saying how to break in.",
        "If the player asks for help repeatedly, hint at the back alley."
      ]
    }
  ]
}
```

## Buildings And Locations

Admins should be able to select a region with the wand and save it as a named place.

Stored location data should include:

- Dimension.
- Bounding box.
- Display name.
- Keyword aliases.
- Optional entrance points.
- Optional interior points.
- Optional NPC spawn anchors.
- Optional navigation anchors.

Example:

```json
{
  "id": "bank",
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
    "back_alley": [118, 64, -39]
  }
}
```

Quest prompts can then say: "The bank is a named location with aliases `bank`, `vault`, and `town_bank`. The player is currently near `front_door`."

## NPC Types

### Main Characters

Main characters are persistent for the quest and can use advanced behavior.

They may have:

- Memory within the quest.
- Stage-aware dialogue.
- Movement waypoints.
- Inventory interactions.
- Relationship or trust state.
- Access to quest facts.
- Admin-defined forbidden topics or secrets.

### Background NPCs

Background NPCs are lightweight set dressing.

They should:

- Spawn around relevant places.
- Use simple archetypes.
- React to quest stage in small ways.
- Avoid long-term persistence.
- Avoid complex branching logic.
- Despawn or reset when no longer needed.

Example behaviors:

- A guard complains about a suspicious stranger.
- A banker panics during a robbery stage.
- A townsperson points toward a named building.

## Dynamic Quest Items

Minecraft items should not be registered dynamically at runtime. Instead, the mod provides reusable dummy items such as:

- `quest-framework:dummy_item`
- `quest-framework:dummy_tool`
- `quest-framework:dummy_armor`
- `quest-framework:dummy_block`
- `quest-framework:dummy_key_item`

Quest item behavior comes from metadata attached to an item stack.

Stored metadata should include:

- Quest ID.
- Generated item ID.
- Display name.
- Lore.
- Texture/model key.
- Script behavior ID.
- Allowed quest stages.
- Cleanup rule.
- Whether players can keep it after completion.

Possible cleanup rules:

- `remove_on_complete`
- `keep_as_reward`
- `convert_to_normal_item`
- `remove_on_stage_end`

Script behaviors should be selected from a safe registry rather than arbitrary code from the LLM. The LLM can propose JSON, but the mod should validate it against allowed behavior types.

Example behavior types:

- `unlock_named_location`
- `open_quest_door`
- `trigger_dialogue`
- `advance_stage`
- `detect_block_interaction`
- `damage_bonus_against_tag`
- `armor_effect_near_location`

## LLM Boundaries

The LLM should generate dialogue and propose structured content, but the server should remain authoritative.

The LLM can:

- Generate NPC dialogue.
- Summarize player intent.
- Suggest quest item JSON.
- Suggest stage text.
- Create flavor descriptions.
- Generate texture prompts for another model.

The LLM should not:

- Execute arbitrary scripts.
- Create unvalidated commands.
- Bypass quest progression rules.
- Invent real Minecraft item IDs outside the dummy item system.
- Change admin rules without permission.

Every generated JSON object should pass validation before being saved or activated.

## Suggested Systems

### Quest Registry

Loads, validates, saves, and indexes quest JSON.

### Place Registry

Stores named buildings, regions, anchors, and aliases.

### NPC Runtime

Spawns main and background NPCs, tracks their quest state, and routes dialogue.

### Dialogue Context Builder

Builds a safe prompt/context package from:

- Quest stage.
- NPC personality.
- Known plot points.
- Nearby named places.
- Player inventory quest items.
- Recent player dialogue.
- Admin safety rules.

### Item Morphing System

Maps dummy items to quest item metadata, generated textures, and safe scripted behaviors.

### Quest Scripting Registry

Contains hardcoded, validated behavior handlers that quest JSON can reference.

### Admin Authoring UI

Uses the wand plus server commands or screens to edit quest data.

### Validation Layer

Rejects malformed or unsafe generated quest data.

## Milestones

### Milestone 1: Static Quest Data

- Define JSON schemas.
- Load quests from config.
- Register dummy items.
- Add admin wand item.
- Save and load named places.

### Milestone 2: Basic NPCs

- Spawn a simple quest NPC.
- Attach quest ID and NPC ID.
- Support fixed dialogue from JSON.
- Support main/background NPC distinction.

### Milestone 3: Quest Progression

- Add stages and objectives.
- Detect player talking to NPCs.
- Detect entering named places.
- Give and remove quest items.

### Milestone 4: Item Morphing

- Add dummy item metadata.
- Render custom names and lore.
- Add texture/model mapping.
- Add safe behavior handlers.

### Milestone 5: LLM Dialogue

- Build prompt context from validated quest data.
- Route player dialogue to LLM.
- Keep NPC responses stage-aware.
- Add fallback text when LLM is unavailable.

### Milestone 6: Dynamic Generation

- Allow admin-approved LLM quest item proposals.
- Generate texture prompts.
- Save generated assets.
- Validate generated JSON before activation.

### Milestone 7: Authoring Polish

- Add wand modes.
- Add in-game previews.
- Add quest validation messages.
- Add import/export tools.

## Open Design Questions

- Should quest JSON live in `config/` for server mutability, or `data/` datapacks for better Minecraft-native loading?
- Should main NPCs be custom entities, villagers with modified behavior, or another existing entity type with attached components?
- Should generated textures be server resource-pack driven, client cache driven, or prebuilt before players join?
- How much persistence should main NPC memory have after a quest ends?
- Should background NPCs be real entities or client-side illusions where possible?
- Should admins author with only the wand, or should there also be commands and external JSON editing?

