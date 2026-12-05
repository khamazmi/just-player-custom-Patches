
# Khamazmi Player Patches

A personal collection of custom patches for **Just Player** on Android.

The goal is to improve playback controls and usability while preserving the original player's functionality, including HDR and Dolby Vision support.

## About

This project is developed independently and is intended for use with the Morphe patching ecosystem.

Repository: https://github.com/khamazmi/just-player-custom-patches

## How to use

Once a release is available:

1. Open Morphe Manager.
2. Add this repository as a patch source:
   `khamazmi/just-player-custom-patches`
3. Select the patches you want to apply.

<a href="https://morphe.software/add-source?github=khamazmi/just-player-custom-patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## Patches list

<!-- PATCHES_START -->
> **[v1.0.0-dev.47](https://github.com/khamazmi/just-player-custom-patches/releases/tag/v1.0.0-dev.47)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`dev`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**9 patches** across **3 apps**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**Just Player**](PATCHES.md#just-player-combroukenplayer) | 4 | `0.220`, `0.221` | [`com.brouken.player`](https://play.google.com/store/apps/details?id=com.brouken.player) |
| 2 | [**Mpv∞**](PATCHES.md#mpv-appinfinitympvz) | 3 | — | [`app.infinity.mpvz`](https://play.google.com/store/apps/details?id=app.infinity.mpvz) |
| 3 | [**Next Player**](PATCHES.md#next-player-devanilbeesettinextplayer) | 2 | — | [`dev.anilbeesetti.nextplayer`](https://play.google.com/store/apps/details?id=dev.anilbeesetti.nextplayer) |
<!-- PATCHES_END -->

## Development

- Development takes place on the `dev` branch.
- Releases are automated through GitHub Actions.
- Commit messages use semantic conventions:
  - `feat:` for new features
  - `fix:` for bug fixes
  - `chore:` for maintenance

## License

Licensed under the GNU General Public License v3.0. See [LICENSE](LICENSE).
khan
