# NpcMemory (npcmemory-mc)

Server-side Paper plugin: NPCs that remember players. No client mod, no player install.
The plugin talks to `npc-brain` (separate repo) for the model call; memory stays on the server
in `plugins/NpcMemory/memory.db`.

Contract, audit notes, deploy guide and release plan are in the NpcMemory release docs bundle
(`npc-docs`), not in this source repo.

## Build and test

Needs JDK 25 and Maven.

```sh
mvn -q test           # 23 JUnit tests (parser, config, rate limiter, SQLite memory, brain responses)
mvn -q package        # -> target/NpcMemory-0.1.1.jar (uses Paper's bundled sqlite-jdbc)
```

Paper API: `io.papermc.paper:paper-api:26.3.build.277-stable`, `api-version: '26.1'`.
Package: `dev.npcmemory.plugin` (Maven group `dev.npcmemory`). Brand: NpcMemory.
Runs on Paper 26.1.2 and Paper 26.3 (see Dev test server below).

## Install

1. Drop `NpcMemory-0.1.1.jar` into `plugins/`.
2. Start once, then edit `plugins/NpcMemory/config.yml`:

```yaml
license-key: ""            # pro_hosted: your license key
owner-key: ""              # lite / pro_byo: your own OpenRouter-compatible API key
backend-url: "https://brain.example.com"
npcs:
  - id: innkeeper
    name: Bram
    persona: "Grumpy innkeeper, secretly kind, hates being woken up."
    world: world
    x: 100.5
    y: 64.0
    z: 200.5
    radius: 8.0
```

3. `/npc reload` (or restart). The NPC spawns when its chunk is loaded.

Config options: `cap-message`, `max-message-chars` (clamped 50..300), `max-reply-chars`
(clamped 20..500); `radius` clamps 1..64. `server-id` is generated on first start. Duplicate
NPC ids are ignored with a warning; world coords should be on the ground. `backend-url` must be
`https://` in production.

## How it plays

- Walk within `radius` of an NPC and talk in normal chat. The nearest NPC answers as
  `<Bram> text`, shown to players within 30 blocks.
- The NPC remembers per player: last 20 turns, then a rolling summary + facts (summarised
  automatically after 20 turns or after 30 minutes idle). Memory survives restarts.
- Hitting an NPC does no damage and makes it react and remember ("Adam hit Bram"); other NPCs
  hear about it through the shared world events list.
- Actions returned by the brain (`[[do: look_at]]`, `[[do: walk_to]]`) run on the main thread:
  `look_at` turns the NPC toward the player; `walk_to` walks a few steps toward the player inside
  its talk radius and anchor chunk, pauses, then returns to its post. Failed paths, a 3 s
  no-progress watchdog and timeouts always send the NPC back to its anchor (teleport fallback).
  Chat is captured on the main thread and backend calls are async.
- NPC entities carry an `npc_id` persistent tag; reloads respawn them cleanly at their anchors
  and repair drift left by a crash or config change. Stale tagged entities in old unloaded chunks
  are removed when those chunks load.
- Right-click on an NPC does nothing (no villager trading screen).

## Commands (permission `npcmemory.admin`, default op)

```
/npc reload                 re-read config.yml, reset auth/license cache, respawn NPCs
/npc list                   configured NPCs
/npc status                 backend, server-id, credentials, license cache (tier/used/limit), chat disabled flag
/npc say <npcId> <message>  talk to an NPC without walking to it
```

With a hosted `license-key`, the plugin fetches `GET /v1/license` on start/reload and refreshes
it at most every 60 minutes; `/npc status` shows the cached tier, usage and reset date, updated
from the `remaining` count in chat responses between full refreshes. Owner-key mode skips it.

## Limits and failure behaviour

- Message longer than `max-message-chars` (default 300): rejected with a chat message, no API call.
- 5 messages per player per minute (chat and hit reactions); one request in flight per player;
  extras dropped silently. Backend enforces the same per credential too.
- The plugin rate limiter and backend limiter are both bounded in memory.
- Backend 402 (monthly cap): `cap-message` shown, at most once per player per 10 minutes.
- Backend 401 (chat, summarize or license check): NPC chat disabled, including `/npc say`, one
  severe log line, `/npc reload` re-enables.
- `backend-url` with plain `http://` to a non-local host logs a warning: the license key would
  travel unencrypted. Use `https://` in production.
- Timeouts / 5xx / 429: no reply, throttled warning, plugin keeps running.
- Idle summarisation retries every 10 minutes while failing, not every minute; summaries run in
  oldest-first batches of at most 20 turns.
- All backend calls are async (HTTP/1.1, connect 2 s, total 8 s); only the final chat line and
  the whitelisted actions (`look_at`, `walk_to`) run on the main thread.

## Dev test server

```sh
mkdir testserver && cd testserver
# paper-26.3-277.jar from https://papermc.io/downloads
echo "eula=true" > eula.txt
printf 'online-mode=false\nlevel-type=flat\nspawn-protection=0\n' > server.properties
java -Xmx1G -jar paper-26.3-277.jar nogui
```

NPC coordinates for the default flat world: `x: 3.5, y: -60.0, z: 3.5`.
Chunks are not kept loaded around spawn on Paper 26.3 until a player is near, so the NPC
spawns when a player (or `forceload add 0 0`) loads the chunk.

Integration scripts and logs from the release verification run are bundled in the release
docs (`audit-2026-12-19/overnight/` and `audit-2026-12-19/release/`; Paper 26.1.2 +
mineflayer + fake LLM and live backend: chat, hit, look_at, walk_to, gossip world event,
license cache, cap/401 lockout, summarize, reload, restart persistence).

## Known v0.1 limits

- Villagers only. The original spec mentioned optional Citizens player-type NPCs; not
  implemented in v0.1.
- No per-NPC skins, trading, schedules or quests yet.

## License

GPL-3.0 (see `LICENSE`).
