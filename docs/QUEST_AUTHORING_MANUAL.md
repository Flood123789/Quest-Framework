# Quest Framework Authoring Manual

This manual covers the in-game wand editor, the quest JSON grammar, and the main authoring patterns for quests, NPCs, items, places, mobs, interactions, and AI-generated drafts.

## Quick Answer: Talk To An NPC

To make a stage complete when the player talks to an NPC:

1. Open the wand editor.
2. Go to the `NPCs` tab.
3. Create or select an NPC for the current quest.
4. Set:
   - `Quest` to your quest id.
   - `NPC ID` to the id you will reference, for example `mila_haystack`.
   - `Display Name` to the name players see, for example `Mila Haystack`.
   - Fill personality/description/style if you want AI dialogue.
5. Place or adopt the NPC:
   - Use `Use Pos1` / `Set Start Pos1` in the NPC tab to set saved positions.
   - Use `/qf npc place <quest> <npc>` to spawn/place the saved NPC at your position.
   - If you want an existing mob to become the NPC, select it with the wand and use adopt.
6. Go to the `Stage` tab.
7. Select the stage.
8. Add/select an objective.
9. Set:
   - `Objective ID`: `talk_mila`
   - `Type`: `talk_to_npc`
   - `Description`: `Speak with Mila at the barn door.`
   - `NPC`: `mila_haystack`
10. Set `Next Stage` on the stage, for example `survey_edges`.
11. Save.
12. Start the quest and right-click/talk to that NPC.

Important: for `talk_to_npc`, the `NPC` field is what matters at runtime. `Place` and `Anchor` are useful as authoring notes/setup references, but they do not currently prevent the talk objective from completing somewhere else. Put the NPC at the desired location with the NPC tools.

## Mental Model

A quest is built from these pieces:

- `Quest`: the whole story.
- `Stage`: one step of the story.
- `Objective`: what the player must do in that stage.
- `Reward`: item changes that happen when a stage completes.
- `NPC`: quest characters the player can talk to, place, adopt, or path.
- `Item`: reusable quest item definitions.
- `Place`: an in-world region.
- `Anchor`: a named point inside a place.
- `Mob Spawn`: mobs spawned when a stage starts.
- `Interaction`: scripted world actions that happen when a stage starts, like opening a door or inserting an item.

A stage completes when all objectives in that stage are complete. Then rewards are processed. If `nextStage` is set, the player moves to that stage. If `nextStage` is blank, the quest completes.

## ID Grammar

Quest Framework normalizes ids into lowercase ids.

Use this style:

```text
lowercase_snake_case
```

Good:

```text
talk_to_mila
mila_haystack
barn_door
stormglass_shard
```

Avoid spaces and uppercase. The system will try to sanitize them, but it is easier to debug if you write clean ids yourself.

Minecraft registry ids use namespace syntax:

```text
minecraft:zombie
minecraft:iron_sword
minecraft:overworld
```

## Wand Editor Tabs

`Draft`: AI quest generation and random quest previews.

`Quest`: quest id, title, description, start stage, completion message.

`Stage`: stage order and objectives.

`Item`: item definitions, generated textures, item library imports, stage loot/rewards, containers.

`Mob`: stage mob spawns and mob drops.

`Act`: scripted interactions that run when a stage starts.

`Place`: place regions and anchors.

`NPCs`: NPC definition, personality, dialogue, placement.

`Paths`: NPC walking nodes.

`Check`: validation and setup checklist.

## Recommended Authoring Flow

1. Create or generate a quest in `Draft`.
2. Check the `Quest` tab for title, start stage, and description.
3. Use `Stage` to review stage order and objectives.
4. Use `NPCs` to create/place/adopt NPCs.
5. Use `Place` to define regions and anchors.
6. Use `Item` to define custom items and generate textures.
7. Use `Mob` to define stage spawns and drops.
8. Use `Act` for door/lever/button/container scripted actions.
9. Use `Check` until all required setup is clear.
10. Save, restart with the built jar if code changed, then test in-game.

## Quest JSON Shape

Quest files are saved under the configured quests folder. The core shape is:

```json
{
  "schemaVersion": 1,
  "id": "example_quest",
  "title": "Example Quest",
  "description": "What the quest is about.",
  "startStage": "talk_to_mila",
  "completionMessage": "Quest complete.",
  "npcs": [],
  "items": [],
  "stages": []
}
```

## Stage Grammar

```json
{
  "id": "talk_to_mila",
  "summary": "Speak with Mila.",
  "objectives": [],
  "spawns": [],
  "interactions": [],
  "rewards": [],
  "nextStage": "survey_edges",
  "completionMessage": "Mila points toward the wheat rows."
}
```

Fields:

- `id`: stage id.
- `summary`: short author/player-facing summary.
- `objectives`: tasks required to finish this stage.
- `spawns`: mobs spawned when the stage starts.
- `interactions`: world actions run when the stage starts.
- `rewards`: item changes applied when the stage completes.
- `nextStage`: next stage id. Blank means the quest ends.
- `completionMessage`: message shown when this stage completes.

## Objective Grammar

```json
{
  "id": "talk_mila",
  "type": "talk_to_npc",
  "description": "Speak with Mila at the barn door.",
  "npc": "mila_haystack",
  "place": "",
  "anchor": "",
  "item": "",
  "mob": "",
  "entityType": "",
  "count": 1,
  "radius": 6.0
}
```

Supported objective types:

| Type | Required fields | How it completes |
|---|---|---|
| `talk_to_npc` | `npc` | Player talks to that NPC during this stage. |
| `return_to_npc` | `npc` | Same as talk, usually used later in a quest. |
| `use_item` | `item`; optional `place` + `anchor` | Player uses the quest item. If place and anchor are set, player must be near the anchor. |
| `kill_mob` | `entityType` or `mob`; optional `count` | Player kills a matching mob. |
| `kill_mobs` | `entityType` or `mob`; `count` | Same as kill_mob, usually for multiple kills. |
| `enter_place` | `place` | Player enters the place bounds. |
| `visit_anchor` | `place`, `anchor` | Player gets near the anchor. |
| `obtain_item` | `item`, `count` | Player has at least that many quest items. |
| `npc_follow_player` | `npc`, `place`, `anchor`, `radius` | NPC is near player while player is near target anchor. |
| `escort_npc` | `npc`, `place`, `anchor`, `radius` | Same as npc_follow_player. |
| `follow_npc` | `npc`, `place`, `anchor`, `radius` | Player follows NPC to the target anchor. |

### Talk Objective Example

```json
{
  "id": "talk_mila",
  "type": "talk_to_npc",
  "description": "Speak with Mila Haystack at the barn door.",
  "npc": "mila_haystack",
  "count": 1,
  "radius": 6.0
}
```

This objective completes when the player talks to `mila_haystack` while this stage is active.

## NPC Grammar

```json
{
  "schemaVersion": 1,
  "questId": "lanterns_of_the_lost_grove",
  "npcId": "mila_haystack",
  "displayName": "Mila Haystack",
  "role": "main",
  "personality": "Worried, practical, and protective of her farm.",
  "description": "Mila tends the wheat fields and hears whispers at dusk.",
  "dialogueStyle": "Plainspoken rural fantasy. Give clear hints without sounding like a menu.",
  "speechExamples": [
    "The wheat has been talking after sundown. I wish that was a joke."
  ],
  "fallbackDialogue": {
    "default": [
      "Stay close to the rows at dusk. That is when the whispers start."
    ]
  },
	"entityType": "quest-framework:person",
	"skinName": "",
  "hasStartPosition": false,
  "movement": []
}
```

NPC ids are looked up as `questId/npcId`. For `talk_to_npc`, the objective `npc` field should match `npcId`.

NPCs can be:

- Created as definitions.
- Placed as new mobs.
- Adopted from an existing selected mob.
- Given movement/path nodes.
- Used in dialogue and objective completion.

## Places And Anchors

A place is a named region. An anchor is a named point.

```json
{
  "schemaVersion": 1,
  "id": "farm",
  "type": "place",
  "displayName": "Mila's Farm",
  "dimension": "minecraft:overworld",
  "bounds": {
    "min": [100, 60, 100],
    "max": [140, 80, 140]
  },
  "aliases": [],
  "tags": [],
  "anchors": {
    "barn_door": { "x": 118, "y": 64, "z": 121 }
  }
}
```

Use places for:

- `enter_place`
- `visit_anchor`
- `use_item` location checks
- mob spawn anchors
- scripted interactions
- NPC path destinations

## Item Grammar

```json
{
  "id": "grove_lantern",
  "baseItem": "",
  "baseDummyItem": "dummy_item",
  "displayName": "Grove Lantern",
  "lore": ["A lantern that glows when roots remember a name."],
  "behavior": "",
  "targetPlace": "",
  "targetAnchor": "",
  "cleanup": "remove_on_complete",
  "texturePrompt": "A mossy lantern with pale green flame, Minecraft pixel item",
  "textureSet": "",
  "blockShape": "",
  "referenceTexture": "",
  "textureVersion": 0,
  "activeTextureVersion": 0,
  "attackDamage": 0.0,
  "attackSpeed": 0.0,
  "armor": 0.0,
  "armorToughness": 0.0,
  "durability": 0,
  "miningSpeed": 0.0,
	"nutrition": 0,
	"saturation": 0.0,
	"effect": "",
	"effectDurationSeconds": 60,
	"effectAmplifier": 0,
	"returnsBottle": true,
  "glint": false,
  "enchantments": {}
}
```

Important item fields:

- `baseItem`: a real Minecraft item id, like `minecraft:gold_ingot`. Leave blank for generated dummy items.
- `baseDummyItem`: used when `baseItem` is blank.
- `texturePrompt`: what the image AI should draw.
- `textureSet`: shared id for matched armor/tool/block sets.
- `behavior`: what happens when the player uses the item.
- `cleanup`: what happens to quest-tagged copies when the quest completes.

Supported dummy items:

- `dummy_item`
- `dummy_key`
- `dummy_tool`
- `dummy_weapon`
- `dummy_food`
- `dummy_drink`
- `dummy_block_item`
- `dummy_torch`
- `dummy_stairs`
- `dummy_wall`
- `dummy_fence`
- `dummy_door`
- `dummy_slab`
- `dummy_carpet`
- `dummy_helmet`
- `dummy_chestplate`
- `dummy_leggings`
- `dummy_boots`

### Food And Drink Example

Food and drink are generated quest items with a real eating or drinking animation. They can restore hunger and saturation and optionally apply any registered Minecraft status effect. Drinks can return a glass bottle.

```json
{
  "id": "ancient_mummy_juice",
  "baseItem": "",
  "baseDummyItem": "dummy_drink",
  "displayName": "Ancient Mummy Juice",
  "lore": ["It tastes older than recorded history."],
  "cleanup": "keep_as_reward",
  "texturePrompt": "Dusty amber mummy juice in an ancient cracked glass bottle, Minecraft pixel item",
  "nutrition": 0,
  "saturation": 0.0,
  "effect": "minecraft:bad_omen",
  "effectDurationSeconds": 120,
  "effectAmplifier": 0,
  "returnsBottle": true
}
```

`effectAmplifier` is zero-based: `0` means effect level I, `1` means level II. Generated block shells retain their full item data and texture after placement and drop the same generated item when broken.

Supported item behaviors:

| Behavior | Effect |
|---|---|
| blank | Item does nothing on use. |
| `advance_stage_on_use` | Completes matching `use_item` objective. |
| `complete_objective_on_use` | Completes matching `use_item` objective. |
| `unlock_anchor` | Completes matching `use_item` objective; best used with place/anchor. |

Supported cleanup modes:

| Cleanup | Effect on quest completion |
|---|---|
| `remove_on_complete` | Removes quest-tagged copies. |
| `strip_tags_on_complete` | Keeps item but strips quest tags. |
| `strip_quest_tags` | Same idea as strip tags. |
| `keep_as_reward` | Keeps item as a non-quest reward. |
| `keep` | Keeps quest item as-is. |
| `keep_with_tags` | Keeps quest item with tags. |

## Stage Rewards

Rewards happen when a stage completes.

```json
{
  "type": "give_item",
  "item": "grove_lantern",
  "count": 1,
  "percent": 0.0,
  "message": ""
}
```

Supported reward types:

| Type | Meaning |
|---|---|
| `give_item` | Gives the player a quest item. |
| `take_item` | Removes a count of a quest item. |
| `remove_item` | Same as take_item. |
| `take_percent_item` | Removes a percentage of all copies of that quest item. |
| `take_percentage_item` | Same as take_percent_item. |

Note: item definitions are not loot by themselves. An item becomes loot only when used in a reward, mob drop, or tracked container.

## Mob Spawns And Drops

Mob spawns run when a stage starts.

```json
{
  "id": "bone_whisperers",
  "entityType": "minecraft:skeleton",
  "displayName": "Bone Whisperer",
  "count": 3,
  "place": "farm",
  "anchor": "field_edge",
  "radius": 4.0,
  "drops": [
    {
      "item": "bone_charm",
      "count": 1,
      "chance": 0.5
    }
  ]
}
```

Fields:

- `id`: spawn id. Use this in kill objectives via `mob`.
- `entityType`: Minecraft entity id.
- `displayName`: optional visible mob name.
- `count`: how many spawn.
- `place` and `anchor`: where to spawn.
- `radius`: random spread around the anchor.
- `drops`: quest item drops from those spawned quest mobs.

## Scripted Interactions

Interactions run when a stage starts, after optional `delayTicks`.

```json
{
  "id": "barn_door_opens",
  "type": "open_door",
  "npc": "mila_haystack",
  "place": "farm",
  "anchor": "barn_door",
  "item": "",
  "count": 1,
  "slot": -1,
  "delayTicks": 10,
  "state": "open"
}
```

Supported interaction types:

| Type | Meaning |
|---|---|
| `swing`, `swing_hand`, `fake_interact` | Makes the NPC swing/interact visually. |
| `open_door` | Opens a door at the target anchor. |
| `close_door` | Closes a door at the target anchor. |
| `toggle_door` | Toggles a door at the target anchor. |
| `pull_lever`, `toggle_lever` | Toggles a lever. |
| `lever_on` | Turns lever on. |
| `lever_off` | Turns lever off. |
| `press_button`, `button_press` | Presses a button. |
| `insert_item`, `put_item`, `container_insert` | Inserts an item into a container. |
| `furnace_input` | Inserts item into furnace input slot. |
| `furnace_fuel` | Inserts item into furnace fuel slot. |

For insert actions, `item` can be a quest item id or a Minecraft item id.

## NPC Movement And Follow Objectives

NPC movement nodes live on the NPC definition:

```json
{
  "stage": "survey_edges",
  "name": "walk_to_field",
  "dimension": "minecraft:overworld",
  "x": 120.0,
  "y": 64.0,
  "z": 135.0,
  "order": 0,
  "speed": 0.9,
  "teleportFallback": true
}
```

Use the `Paths` tab to add nodes from wand Pos1.

Use these objective types when the NPC/player must arrive somewhere:

- `npc_follow_player`: NPC follows player to anchor.
- `escort_npc`: same behavior style as follow-player escort.
- `follow_npc`: player follows NPC to anchor.

## AI Drafting

The `Draft` tab can:

- Generate a random story preview.
- Fill blank fields with AI-generated ideas.
- Generate full quest JSON.
- Generate NPC definitions.
- Generate item definitions.
- Generate item textures for dummy items.

Recommended AI flow:

1. Click `Random Quest`.
2. Read the story preview.
3. If you dislike it, click `Random Quest` again.
4. Edit fields you care about.
5. Click `Generate Quest`.
6. Open `Check`.
7. Define missing places, anchors, NPC placement, containers, or paths.

Blank fields mean: let AI decide.

## Validation Checklist

Use the `Check` tab after any AI generation or manual edit.

Common messages:

- Unknown NPC: create/place/adopt the NPC in the `NPCs` tab.
- Unknown place: define a place in the `Place` tab.
- Unknown anchor: add the anchor to that place.
- Item Source: the objective needs a way for the player to obtain that item, such as a container, reward, or mob drop.
- Path: add NPC movement nodes for that stage.

## Full Talk-To-NPC Mini Quest

This is the minimum useful shape:

```json
{
  "schemaVersion": 1,
  "id": "mila_test",
  "title": "Mila Test",
  "description": "A tiny test quest for talking to Mila.",
  "startStage": "speak_to_mila",
  "completionMessage": "Mila's warning has been heard.",
  "npcs": [
    {
      "schemaVersion": 1,
      "questId": "mila_test",
      "npcId": "mila_haystack",
      "displayName": "Mila Haystack",
      "role": "main",
      "personality": "Nervous, kind, and practical.",
      "description": "A farmer who hears whispers in the wheat.",
      "dialogueStyle": "Plainspoken and worried.",
      "speechExamples": ["The rows whisper after dusk."],
      "fallbackDialogue": {
        "default": ["Please listen near the barn. The field knows something."]
      },
			"entityType": "quest-framework:person",
			"skinName": "",
      "hasStartPosition": false,
      "movement": []
    }
  ],
  "items": [],
  "stages": [
    {
      "id": "speak_to_mila",
      "summary": "Speak with Mila at the barn.",
      "objectives": [
        {
          "id": "talk_mila",
          "type": "talk_to_npc",
          "description": "Speak with Mila Haystack at the barn door.",
          "npc": "mila_haystack",
          "place": "",
          "anchor": "",
          "item": "",
          "mob": "",
          "entityType": "",
          "count": 1,
          "radius": 6.0
        }
      ],
      "spawns": [],
      "interactions": [],
      "rewards": [],
      "nextStage": "",
      "completionMessage": "Mila points toward the rows."
    }
  ]
}
```

After saving/importing this, place the NPC in-world. Then start the quest and talk to Mila.

## Useful Commands

Most authoring is available in the wand editor, but commands are useful for testing.

```text
/qf status
/qf quest list
/qf quest start <quest>
/qf quest status
/qf quest validate <quest>
/qf quest reset <player> <quest>
```

Wand/place:

```text
/qf wand
/qf wand mode <mode>
/qf wand selection
/qf place list
/qf place create <id> <type> <display name>
/qf anchor <place> <anchor>
```

NPC:

```text
/qf npc list
/qf npc create <quest> <npc> <display name>
/qf npc adopt <quest> <npc> <display name>
/qf npc place <quest> <npc>
/qf npc respawn <quest> <npc>
/qf npc talk <quest> <npc> <message>
/qf npc start set <quest> <npc>
/qf npc path add <quest> <npc> <stage> <name>
```

Items:

```text
/qf item list <quest>
/qf item give <player> <quest> <item>
/qf item count <player> <quest> <item>
/qf item take <player> <quest> <item> <count>
/qf item seed <quest> <item> <count>
/qf item cleanup-container <quest>
```

AI:

```text
/qf questgen <prompt>
/qf config models
/qf config questgen premium
```

## Troubleshooting

### The talk objective does not complete

Check:

- The quest is active.
- The current stage is the stage with the talk objective.
- The objective type is exactly `talk_to_npc` or `return_to_npc`.
- The objective `npc` is exactly the NPC's `npcId`.
- The NPC definition has the same `questId` as the quest.
- The NPC has been placed or adopted in-world.
- The player is talking to the Quest Framework NPC, not a vanilla mob with the same display name.

### The stage completes immediately

The stage has no objectives, or all objectives are already marked complete.

### The AI made items but they do not appear

Item definitions are not loot by themselves. Add them as:

- stage rewards,
- mob drops,
- tracked containers,
- or objective requirements that are sourced by one of the above.

### A generated quest says a place or anchor is missing

That is expected. AI can invent ids, but admins define the actual in-world regions and points. Use the `Place` tab or wand commands to bind those ids to real positions.
