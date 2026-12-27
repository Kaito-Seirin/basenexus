# BaseNexus Permanent Team Roster

Re-use these exact specialist conversations via `send_message` instead of spawning new ad-hoc subagents (131 legacy subagents were cleaned up on 2026-12-27).

| # | Role | Conversation ID | Responsibilities |
|---|---|---|---|
| 1 | `minecraft-researcher` | `3d6b8c13-c66d-4ffe-844c-99698627a6f5` | NeoForge 1.21.1, Modrinth rules, compat APIs, CC0 audio/asset sourcing |
| 2 | `mod-architect` | `cc008e1c-64ad-4038-917c-2ffbc902ad02` | Architecture, `ARCHITECTURE_MAP.md`, survival/standalone audits, progression |
| 3 | `java-developer` | `afdd76c4-2861-45d6-bba4-36de61330a38` | Targeted Java edits, NBT, packets, recipes, loot tables, compat safety |
| 4 | `asset-specialist` | `2b29a144-392e-4c34-ac5d-099e93d8bf9e` | JSON, lang parity, docs, `CHANGELOG.md`, `PROJECT_STATUS.md`, `MODRINTH_PAGE.md` |
| 5 | `quality-gatekeeper` | `0b24bd88-072b-49cb-85f7-5229788b9de0` | Strict visual/3D/icon critic (`PASS` / `PASS_WITH_MINOR_NOTES` / `VETO`) |
| 6 | `qa-engineer` | *(instantiate once when needed)* | Full build verification, integrity checks, dedicated server safety reports |
| 7 | `basenexus-lead` | *(main orchestrator / current chat)* | Director ↔ Manager coordination, task routing, approval gates |

## Notes
- Google Colab Pro runtime used for Modrinth showcase: `runtimes/r-4259620e-f74a-4959-be35-3decb78dd42c` (`NVIDIA L4 24GB`, OptiX Cycles) — **remember to delete when done to preserve 250 CU**.
