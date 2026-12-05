# Patches

> Generated from `patches-list.json` — **v1.0.0-dev.47** (`dev`) · **9 patches** across **3 apps** · back to [README](README.md)

---

## Just Player (com.brouken.player)

**Supported versions:** `0.220` `0.221`

| Patch | Details |
|---|---|
| **Hold for 2x Speed** | Temporarily plays at 2x speed while holding the video. |
| **Online Subtitles** | Adds online subtitle search (OpenSubtitles, SubDL, Wyzie and Stremio addons), TMDB identification, local subtitle loading, per-video multi-subtitle tracks, delay and appearance controls. |
| **Player Lock** | Adds an independent player lock with hidden controls and a temporary unlock button. |
| **Remove Rotation Button** | Hides the rotation button from the player controls. |

---

## Mpv∞ (app.infinity.mpvz)

| Patch | Details |
|---|---|
| **Native Mode: 30s Keyframe Back Buffer** | Upgrades Mpv∞ Native Media3 back buffer from (10s, false) to (30s, true) for faster, smoother scrubbing. |
| **Native Mode: Enable CBR Seeking** | Enables constant-bitrate seeking on DefaultExtractorsFactory so files without full seek tables can scrub in Native mode like Just Player. |
| **Native Mode: Prefer FFmpeg Decoders** | Switches Mpv∞ Native Media3 from EXTENSION_RENDERER_MODE_ON to PREFER so bundled FFmpeg handles stubborn audio/video tracks like Just Player. |

---

## Next Player (dev.anilbeesetti.nextplayer)

| Patch | Details |
|---|---|
| **Back Buffer (30s)** | Keeps 30 seconds of played video in memory so scrubbing backward does not re-buffer. |
| **Fast Seek (Closest Sync)** | Forces Media3 keyframe seeking (CLOSEST_SYNC) in Next Player to prevent loading circles while scrubbing. |

---
