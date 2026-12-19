# NpcMemory promo kit

Self-contained promo assets, landing page and launch copy for NpcMemory v0.1 (Paper plugin +
npc-brain backend). Everything in this folder was produced from the final demo video
`/home/dschan/www/demo-video/npc-memory-demo-v2.mp4` (1280x720, 60 fps, 45.9 s, 17,218,936 bytes)
and the facts in `npc-docs` / the two READMEs.

## Preview the landing page

`index.html` references the video as `../npc-memory-demo-v2.mp4`, so the `promo/` folder needs
to sit next to the video:

```sh
cp -r /home/dschan/projects/npc-docs/promo /home/dschan/www/demo-video/promo
```

Then open `/promo/index.html`:

- If `npc-demo-http` is serving `/home/dschan/www/demo-video`, open
  `http://100.100.181.48:8791/promo/index.html` (tailnet) or
  `http://192.168.1.115:8791/promo/index.html` (LAN).
- Or serve the folder locally and open `http://localhost:8791/promo/index.html`:

  ```sh
  cd /home/dschan/www/demo-video
  python3 -m http.server 8791
  ```

- Opening `file:///home/dschan/www/demo-video/promo/index.html` directly also renders the page
  and stills; a local HTTP server is safer for browser video playback.

The page has inline CSS, one small inline script (copy button) and no external CDN, font or JS
dependencies. All asset references are relative files in this folder (except the video above).

## Files

| File | Dimensions | Size | What it is |
| --- | --- | --- | --- |
| `screenshots/01-title-card.png` | 1280x720 | 859,401 bytes (839 KB) | Title card, video frame at **1.0 s** |
| `screenshots/02-bram-conversation-hit.png` | 1280x720 | 988,148 bytes (965 KB) | Bram conversation + hit reaction, video frame at **11.0 s** |
| `screenshots/03-restart-card.png` | 1280x720 | 17,048 bytes (17 KB) | "server restarted (memory kept)" card, video frame at **15.2 s** |
| `screenshots/04-bram-remembers.png` | 1280x720 | 867,959 bytes (848 KB) | Bram remembers after restart, video frame at **25.0 s** |
| `screenshots/05-hana-gossip.png` | 1280x720 | 773,744 bytes (756 KB) | Hana gossip reply, video frame at **40.5 s** |
| `screenshots/06-end-card.png` | 1280x720 | 402,218 bytes (393 KB) | End card, video frame at **43.5 s** |
| `social-card.png` | 1200x630 | 282,801 bytes (276 KB) | Reddit / Discord / OpenGraph preview card |
| `social-square.png` | 1080x1080 | 636,580 bytes (622 KB) | Discord / Instagram-style square post |
| `banner.png` | 1500x500 | 320,519 bytes (313 KB) | GitHub / Spigot header banner |
| `icon.png` | 512x512 RGBA | 33,599 bytes (33 KB) | Clean app icon: gold speech bubble with a nested navy/gold diamond memory gem on a smooth navy gradient tile (no villager, no glow or clutter) |
| `index.html` | - | 41,092 bytes | Responsive landing page (dark + gold theme, inline CSS/JS, `?v=` cache busts) |
| `npc-memory-teaser.mp4` | 1280x720 | 3.8 MB | 22.7 s 60 fps teaser cut from the final video, AAC stereo audio |
| `npc-memory-vertical.mp4` | 1080x1920 | 3.7 MB | 22.7 s 30 fps 9:16 vertical short for Shorts/Reels/TikTok, AAC stereo audio |
| `npc-memory-demo-preview.gif` | 640x360 | 1.6 MB | 6 s looping preview (chat + hit reaction) |
| `LAUNCH-COPY.md` | - | 10,807 bytes (11 KB) | Draft launch copy: Reddit, SpigotMC, Modrinth/Hangar, X/Discord |
| `README.md` | - | 9,265 bytes (9 KB) | File index, source frame times, preview steps, caveats |

Total kit size is about 14 MB. All stills and social images are 8-bit RGB PNG. The teaser,
vertical short and GIF were cut from the final video with ffmpeg; the vertical adds a pixel-font
frame and blurred background around the gameplay. The teaser and vertical short carry the cut
audio from the final video (original synthesized soundtrack + SFX, AAC 192 kbps stereo); the
GIF is silent.

### Screenshot source frame times

Frames were extracted from `npc-memory-demo-v2.mp4` with `ffmpeg -ss <time> -i <video> -frames:v 1`
and inspected at full resolution. Each frame was chosen where the card or chat block is stable,
fully faded in and cleanly readable:

- `01-title-card.png` at 1.0 s (card visible 0.45-4.15 s; frame at 1.0 s is opaque and crisp).
- `02-bram-conversation-hit.png` at 11.0 s (all four chat lines visible, including Bram's hit
  reaction; clip A runs 0-14.1 s).
- `03-restart-card.png` at 15.2 s (restart card runs 14.1-16.3 s).
- `04-bram-remembers.png` at 25.0 s (full "Remember you? ..." reply visible; clip B from 16.3 s).
- `05-hana-gossip.png` at 40.5 s (full Hana reply visible; before the end card crossfade starts).
- `06-end-card.png` at 43.5 s (end card stable and opaque; card runs about 41.3-45.9 s).

### Design notes

- Social cards and banner reuse the demo video's look: near-black panels, white/gold bitmap
  text, gold #ffcd56 / border #e6b84c, corner diamond ornaments, subtle pixel grid and grain.
  Text was rendered with the Minecraft bitmap font assets from `/home/dschan/tmp/mcassets`
  using the same glyph/panel approach as `/home/dschan/tmp/card_gen.py`.
- `social-card.png` uses the still at 25.0 s and a quote panel with Bram's exact demo lines.
- `social-square.png` uses the still at 11.0 s and the exact closing line from Bram's post-restart
  reply ("Don't you dare touch me again or I'll lock the door.").
- `banner.png` uses the still at 25.0 s with caption "He remembers the diamonds. And the bruise."
- `icon.png` was redesigned three times on 19 Dec. The first replacement was a busy gem/bubble
  badge; Adam asked for something much simpler and cleaner, then said the stripped-back
  bubble-with-dots version was a little too simple. The final version is a minimal rounded
  square app icon rendered at 4x supersampling and downsampled to 512: smooth deep navy
  vertical gradient tile (radius 112), one gold gradient speech bubble with a clean curved tail
  and a single clean nested diamond (navy outer, gold inner) as the memory motif. No villager,
  no glow, no grain, no sparkles, no Mojang artwork. Transparent outside the rounded tile.
- `index.html` sections: hero with video (`poster="screenshots/01-title-card.png"`), What it does,
  guardrails strip, How it works (plugin <-> npc-brain <-> LLM provider, hosted license key vs
  own key), demo stills, Setup with config.yml snippet and copy button, Commands, honest Status
  with placeholder links marked "not live", footer.

## Verification performed

- Image dimensions and formats checked with PIL and `file`.
- Generated cards and all six screenshots were inspected visually; chat text is readable at full
  resolution.
- `index.html` references were checked programmatically: every relative asset exists (`icon.png`,
  `screenshots/01` through `05`, `social-card.png` in the OG meta tag, and
  `../npc-memory-demo-v2.mp4` when the folder sits next to the video).
- `index.html` was rendered in headless Chromium (Playwright) at 1440x900, 820x1000 and 390x844:
  no console/page errors, no horizontal overflow, video metadata loads (duration 45.92 s), all
  images load, mobile command table stacks into cards. Preview used a temp symlink layout under
  `~/tmp/npcpromo/preview/`; nothing was written to `/home/dschan/www/`.

## Caveats and placeholders

- **Links are placeholders, not URLs.** `index.html` shows `[DOWNLOAD_LINK]`, `[DEMO_LINK]` and
  `[STORE_LINK]` as non-clickable "not live" rows; it does not link to any fake store or
  download. `LAUNCH-COPY.md` uses `[DEMO_LINK]`, `[DOWNLOAD_LINK]` and `[STORE_LINK]` for
  replacement before posting. The only URL-looking string in `index.html` is the documented
  config example `https://brain.example.com` (reserved example domain, placeholder backend).
- **No prices or availability claims.** Draft tier definitions appear in `LAUNCH-COPY.md`
  without prices; the landing page states that plans and pricing are not announced.
- **Main video is not copied into `promo/`.** The 46 s demo stays at
  `/home/dschan/www/demo-video/npc-memory-demo-v2.mp4`; the landing page points to it with the
  relative path `../npc-memory-demo-v2.mp4`. The teaser, vertical short and GIF are included in
  `promo/`. Opening `promo/index.html` from the repo shows the poster and stills but not the
  main video until the folder is placed next to the video.
- **OG image path is relative** (`social-card.png` in `og:image`) because there is no final
  hosted URL yet; change it to the absolute URL once the page is hosted.
- **Test count omitted in copy on purpose.** Docs mention test counts that grew as the suites
  expanded; launch copy says "automated test suite" instead of a fixed number. The final
  overnight state is documented in `../AUDIT-2026-12-19.md`: 70 backend tests and 19 plugin
  JUnit tests, plus the Paper 26.1.2 mineflayer integration run.
- **Demo edit disclosure.** The landing page and launch copy note that the Hana gossip shot was
  captured right after the main take with the same plugin and model; full details are in
  `../DEMO-VIDEO.md`.
- `index.html` footer includes the standard "Not an official Minecraft product. Not approved by
  or associated with Mojang or Microsoft." disclaimer.

## What was not touched

Work was limited to `/home/dschan/projects/npc-docs/promo/` (plus temp working files under
`/home/dschan/tmp/npcpromo/`). No edits were made in `npc-brain`, `mc-npc-plugin` or other
folders, no git state was modified, no services were restarted and nothing was uploaded.
