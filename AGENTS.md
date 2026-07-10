# Quest Framework — agent instructions

Fabric Minecraft mod written in Kotlin. Package root: `quest_framework.flood` under `src/main/kotlin/`.

## Non-negotiable workflow

1. After ANY code edit, ALWAYS compile before saying you are done. Builds take longer than the 10-second shell window, so use this exact procedure:
   - Start the build: `.\build.bat`
   - If the output says "Process running with session ID", the build is STILL RUNNING — that is normal, NOT a failure. Do NOT start another build.
   - Poll the result: run `type .build-status.txt` (a quick command). Repeat until it says `BUILD SUCCESSFUL` or `BUILD FAILED` instead of `BUILD RUNNING`.
   - On failure, find the error: `Get-Content .build-log.txt | Select-String -Pattern "error|e: " -Context 0,3`
   - Fix the first compile error and repeat from the top. Never use `--no-daemon` (it makes builds 10x slower).
   Never report success without seeing `BUILD SUCCESSFUL` in .build-status.txt.
2. Code changes do NOT appear in a running Minecraft instance. After a successful build, tell the user to restart their client/server with the new jar from `build/libs/`.
3. Make ONE change at a time. Do not refactor unrelated code.
4. Edit files with apply_patch. Do not write files using PowerShell echo/Set-Content — it corrupts Kotlin syntax.
5. If something you tried twice did not work, STOP repeating it. State what you observed and what you will try differently.

## Where things live

| What | Where |
|---|---|
| All `/qf` commands | `src/main/kotlin/quest_framework/flood/command/QuestFrameworkCommands.kt` |
| Mod entrypoint | `src/main/kotlin/quest_framework/flood/QuestFramework.kt` |
| Config | `src/main/kotlin/quest_framework/flood/config/` |
| NPCs | `src/main/kotlin/quest_framework/flood/npc/` |
| Quest items | `src/main/kotlin/quest_framework/flood/item/` |
| AI/LLM integration | `src/main/kotlin/quest_framework/flood/llm/` and `dialogue/` |

## How to add a new `/qf <name>` command (follow exactly)

All commands live in `QuestFrameworkCommands.kt`. The file uses one pattern everywhere:

1. Add a builder function following the existing ones (see `wandCommands()` or `placeCommands()` in the same file as reference):
   ```kotlin
   private fun mynameCommands() = Commands.literal("myname")
       .then(
           Commands.literal("sub")
               .executes { context ->
                   context.source.sendSuccess({ Component.literal("...") }, false)
                   1
               }
       )
   ```
2. REQUIRED: wire it into `register()` (around line 43) by adding `.then(mynameCommands())` to the `Commands.literal("qf")` chain, next to the existing `.then(...)` calls. A builder function that is not referenced in `register()` will never appear in game — this has been forgotten before.
3. Build (`.\gradlew.bat build`) and confirm it compiles.

## Verification checklist before declaring a command done

- [ ] builder function exists
- [ ] `register()` contains `.then(yourCommands())`
- [ ] `.\gradlew.bat build` passes
- [ ] told the user to restart Minecraft
