# NpcMemory launch copy (draft)

Status: draft, not posted or published. Everything here sticks to the claims in
`DEMO-VIDEO.md`, `plan-npc-plugin.md`, `npcmemory-mc README, npcmemory-backend README`,
`spec-v0.1.md` and `AUDIT-2026-12-19.md`.

Links are live as of 19 Dec 2026:

- Demo page (with video): https://ecologic3.github.io/npcmemory-mc/
- Direct video: https://ecologic3.github.io/npcmemory-mc/npc-memory-demo-v2.mp4
- Download: https://github.com/Ecologic3/npcmemory-mc/releases/tag/v0.1.0
- Backend source: https://github.com/Ecologic3/npcmemory-backend
- Store / hosted backend: not live yet. v0.1 is a free early build.

Do not add prices, hosted backend URLs, download counts, benchmarks or moderation claims that
are not live. v0.1 is an early build and the copy says so.

---

## Reddit r/admincraft post

**Title:** NPCs that remember you (and hold a grudge)

**Body:**

I built a server-side Paper plugin that gives Minecraft NPCs per-player memory. They remember
your name, what you said and what you did to them, and it survives a server restart. No client
mod, nothing for players to install.

The 46 s demo is a real Minecraft client with the real plugin and the real model: the innkeeper
Bram remembers two diamonds and a hit, the server restarts, and he still brings both up. Then
the guard Hana gossips about the hit through shared world events.

Memory is stored on your server in SQLite (`plugins/NpcMemory/memory.db`). The plugin calls a
small backend (`npcmemory-backend`, service name `npc-brain`) that holds the model key and talks to any OpenAI-compatible
endpoint; the backend never stores chat, player names or personas.

Early build v0.1: Paper 26.3, Java 25 (also built and tested on Paper 26.1.2). It does
per-player memory, hit reactions, gossip and `look_at` / `walk_to` actions. There is no store
or public hosted backend yet, so feedback and a few trial servers are what I need right now.

Demo: https://ecologic3.github.io/npcmemory-mc/
Download: https://github.com/Ecologic3/npcmemory-mc/releases/tag/v0.1.0

Would you run this on your server?

---

## SpigotMC resource / WIP description

**Name:** NpcMemory

**Tagline:** NPCs that remember you (and hold a grudge).

**WIP notice:** This is a v0.1 early build. Expect rough edges and config changes before a
public release. The jar is on GitHub Releases; there is no store or hosted backend yet.

### What it is

NpcMemory is a server-side Paper plugin that adds NPCs with per-player memory. Walk within an
NPC's radius and talk in normal chat; the nearest NPC answers in character as `<Bram> text`,
shown to players within 30 blocks. No client mod, no player install.

### What is in v0.1

- **Per-player memory in local SQLite** - keeps the last 20 turns per player and NPC, then
  folds older chat into a rolling summary plus facts (after 20 turns or 30 minutes idle).
  Stored in `plugins/NpcMemory/memory.db` on your server and survives restarts.
- **Hit reactions** - hitting an NPC does no damage and makes it react and remember the event.
  Other NPCs hear about it through a shared world events list (gossip).
- **Actions** - `look_at` turns the NPC toward the player; `walk_to` walks a few steps toward
  the player inside its talk radius and anchor chunk, then returns to its post.
- **Admin commands** - `/npc reload`, `/npc list`, `/npc status`, `/npc say <npcId> <message>`
  with permission `npcmemory.admin` (default op).
- **Guardrails** - 5 messages per player per minute (chat and hit reactions share the budget),
  300 character message cap, 200 character reply cap, async backend calls and an 8 s timeout.
  A bad license key (401) disables NPC chat with one severe log line; `/npc reload` re-enables
  it.

Right-click on an NPC does nothing in v0.1. All talk happens in chat.

### How it works

Plugin (Java 25, Paper 26.3) <-> HTTPS <-> npc-brain (FastAPI) <-> any OpenAI-compatible
`/chat/completions` endpoint (OpenRouter, e-infra, and so on).

The plugin holds no model API key. It uses one of two credential modes:

- **Hosted license key** (`X-License-Key`): the backend uses its own provider key and meters one
  line per successful `/v1/chat` response against the license's monthly cap (15,000 lines per
  month on `pro_hosted`; summaries are not metered).
- **Your own key** (`X-Owner-Key`): no license needed; the backend passes the owner key through
  for that one request, never stores or logs it, and does not meter it.

Memory stays on the customer's server. The backend stores only license state (hashed keys and
monthly line counters); it never stores chat, player names, personas or server ids.

### Requirements

- Paper 26.3 (compiled against `paper-api:26.3.build.277-stable`, `api-version: '26.3'`), Java 25.
  Also built and tested on Paper 26.1.2.
- A reachable npc-brain backend. The public hosted backend URL is not live yet.

### Status (19 Dec 2026)

v0.1 early build. Chat replies, hit reactions, gossip, `look_at`, `walk_to`, memory across a
server restart, license caching and `/npc reload` were verified in game on Paper 26.1.2 and
26.3 builds. Backend and plugin have automated test suites covering chat, memory, caps, auth,
prompt injection, timeout budgets and reply parsing.

- Demo: https://ecologic3.github.io/npcmemory-mc/
- Download: https://github.com/Ecologic3/npcmemory-mc/releases/tag/v0.1.0
- Store / hosted license keys: not live yet (v0.1 is free early access)

### Planned tiers (not live yet)

- **Lite (free):** bring your own OpenAI-compatible key, up to 2 NPCs, basic memory.
- **Pro hosted (monthly):** AI included, 15,000 NPC lines/month fair use, unlimited NPCs,
  gossip, actions, schedules.
- **Pro BYO (one-time):** all Pro features, your own key.

Prices, availability and the store are not announced yet.

---

## Modrinth / Hangar

### Short description

NpcMemory gives your Paper server's NPCs per-player memory in local SQLite. They survive
restarts, react to hits, gossip and act. No client mod. Paper 26.3, Java 25. Early build v0.1.

### Long description

# NpcMemory

NPCs that remember you (and hold a grudge).

NpcMemory is a server-side Paper plugin that gives Minecraft NPCs per-player memory. Walk within
an NPC's radius and talk in normal chat: the nearest NPC answers in character as `<Bram> text`,
shown to players within 30 blocks. Come back later, even after a server restart, and they
remember. No client mod and nothing for players to install.

## Features (v0.1 early build)

- **Per-player memory in local SQLite** - the plugin keeps the last 20 turns per player and NPC,
  then folds older chat into a rolling summary plus facts after 20 turns or 30 minutes idle.
  Stored in `plugins/NpcMemory/memory.db` on your server. Survives restarts.
- **Hit reactions and gossip** - hitting an NPC does no damage and makes it react and remember
  the event ("Adam hit Bram"). Other NPCs hear about it through the shared world events list.
- **Actions** - whitelisted `look_at` and `walk_to`: the NPC turns toward you, or walks a few
  steps toward you inside its talk radius and anchor chunk, then returns to its post. Model
  output is never executed; everything else is plain chat text.
- **No client mod** - one jar in `plugins/`. Players join with a vanilla client and talk.
- **Private by design** - memory (turns, summaries, facts) stays on your server. The backend
  holds the model key, license state and monthly line counters; it never stores chat, player
  names or personas.

## How it works

`NpcMemory plugin` (Java 25, Paper 26.3) <-> HTTPS <-> `npc-brain` (FastAPI backend) <->
any OpenAI-compatible `/chat/completions` endpoint.

The backend runs with a hosted license key (metered, `pro_hosted`) or with the server owner's
own key (`X-Owner-Key`, passed through per request, never stored or logged, not metered). The
plugin itself never contains a model API key. Any OpenAI-compatible provider works by setting
`LLM_URL` and `LLM_API_KEY` in the backend's `.env`.

## Commands

Permission `npcmemory.admin`, default op.

- `/npc reload` - re-read config.yml, reset auth state, respawn missing NPCs
- `/npc list` - configured NPCs
- `/npc status` - backend URL, server-id, credentials state, cached license tier/usage, chat disabled flag
- `/npc say <npcId> <message>` - talk to an NPC without walking to it

## Requirements

- Paper 26.3 (built against `paper-api 26.3.build.277-stable`, `api-version: '26.3'`), Java 25.
  Also built and tested on Paper 26.1.2.
- A reachable `npc-brain` backend. The public hosted backend is not live yet.

## Status

v0.1 early build, 19 Dec 2026. Chat, hit reactions, gossip, actions, memory across restart and
`/npc reload` were verified in a real Minecraft client / in-game test runs. Config keys and
behaviour may still change before a public release. Right-click on an NPC does nothing in v0.1.

Demo: https://ecologic3.github.io/npcmemory-mc/
Download: https://github.com/Ecologic3/npcmemory-mc/releases/tag/v0.1.0
Store / hosted licenses: not live yet (v0.1 is free early access)

---

## Short social posts

### 1. X / Twitter (demo hook)

Gave my Minecraft server's NPCs memory. Bram remembered two diamonds and a hit, even after a
server restart. Then the guard Hana gossiped about it. Paper plugin, no client mod, SQLite
memory on your server. Early build v0.1. Demo: https://ecologic3.github.io/npcmemory-mc/

### 2. Discord (feature list)

**NpcMemory v0.1 (early build) - NPCs that remember you (and hold a grudge)**

- Per-player memory in local SQLite, survives server restarts
- Hit reactions + gossip through shared world events
- `look_at` / `walk_to` actions
- Paper plugin, no client mod
- Paper 26.3 / Java 25 (tested on 26.1.2 too)

46 s demo, real Minecraft client and real model: https://ecologic3.github.io/npcmemory-mc/
Download: https://github.com/Ecologic3/npcmemory-mc/releases/tag/v0.1.0
Still rough and changing; feedback welcome.

### 3. X / Twitter (short teaser)

NPCs that remember you (and hold a grudge).

46 s demo, real Minecraft client, real plugin, real model: https://ecologic3.github.io/npcmemory-mc/

Paper plugin. Memory lives in local SQLite on your server. No client mod. Early build v0.1,
download and store links are coming soon.

---

## Posting notes

- Suggested first posts (from the plan): the r/admincraft thread with the video and the SpigotMC
  WIP thread. Text + video, no paid ads or outreach. The question "would you run this on your
  server?" is the test.
- If asked about the video edit: the two Bram clips were recorded across a real server restart
  in the same world and same memory.db. The Hana gossip shot was recorded in a separate window
  right after clip B, same plugin and same model, with the world event "Adam hit Bram" seeded at
  the same timestamp offset. Say so plainly if it comes up.
- What v0.1 does not have: schedules, trading/economy, holograms, a web dashboard, Citizens
  player-type NPCs (villagers only), or moderation enabled by default. Do not hint that any of
  these are live. Backend and plugin both have automated test suites (pytest and JUnit).
- Brand confirmed 19 Dec 2026: plugin name NpcMemory, Java package `dev.npcmemory.plugin`,
  Maven group `dev.npcmemory`. The backend domain, hosted URL and store links are still
  the live links above; store and hosted backend stay marked not live until they exist.
