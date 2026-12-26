# Artwork provenance

The original pixel logo, computer, sky, coin, deleted marker, Home chat icon, and app icon artwork originate in the MIT-licensed [Macchina Zero server](https://github.com/antirez/macchinazero), revision `a0c02ee6b0e9124eeeb5730564cc29cae8edb176`, by Salvatore Sanfilippo. Source vector files are retained here; PNG adaptations used by the native Android UI were rasterized from the original artwork. The original MIT copyright and permission notice is retained in [licenses/macchinazero-MIT.txt](../licenses/macchinazero-MIT.txt).

The separate iOS/macOS reference, [mz-app](https://github.com/n3d1117/mz-app), revision `2c6671f677a55ca52f017f690ed671314ac0ea61`, is MIT-licensed; see [licenses/mz-app-MIT.txt](../licenses/mz-app-MIT.txt). No proprietary assets are used.

The mobile masthead additionally uses `miniere.svg`, the original hat and pixel icon paths from `web/layout.html`, `web/community.html` and `presentation.go`, and static representative sky frames calculated from the exact MIT `web/sky.js` and `web/landscape.js` (same upstream revision above). Original vectors and upstream sky sources are retained under `source/`. `python artwork/render-header.py` regenerates the PNGs offline (Python Pillow and Node.js). Android selects a static frame by Rome time, with winter art December 8–January 6 inclusive; there is no animation, timer, web runtime or network work for artwork.

The compact native feeds also use the original pixel up/down, discussion, bookmark (empty/filled), overflow, pin, external-link and share icon paths from the same upstream `presentation.go`. Their SVG sources and generated PNG masks are reproduced by the same offline artwork script.

Comment reaction icons and picker masks are rasterized from the same upstream revision: six colored symbols in `web/reactions.svg` and `react`/`react+` paths in `presentation.go`. Their original path data is retained under `source/reaction-*.svg`; the existing offline generator regenerates the PNGs.

The native community navigation and Home subscription section additionally use the original folder and Following symbols from `web/community.html` at the same MIT revision; source paths and deterministic pixel rasterizations are retained.
