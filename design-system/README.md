# Writeopia design system

The single source of truth of the v4 look: tokens in `tokens/` (W3C Design Tokens format),
built into the code the apps use and mirrored into the Figma variables.

```
tokens/            the source (edit here, review in a PR)
  color.json       semantic colors, light value + dark in $extensions["io.writeopia.modes"]
  dimension.json   space, radius, size
  typography.json  the v4/UI text styles
  elevation.json   the two shadows of each level
  motion.json      durations, easings, springs (PROPOSED, see the catalog)
  density.json     pointer (Mac) vs touch (iPhone, iPad) rows and text
  effect.json      the lantern of "Choose your space"
scripts/build.py   tokens -> build/ (standard library only)
scripts/catalog.py the local catalog page
build/             generated, do not edit
  swift/WrTokens.swift  kotlin/WrTokens.kt  css/tokens.css  tokens.flat.json  catalog/index.html
```

```bash
python3 design-system/scripts/build.py           # build
python3 design-system/scripts/build.py --check   # also fail if WrTheme.swift drifted from the tokens
open design-system/build/catalog/index.html      # look at it
```

Pipeline (decided 2026-11-30): JSON in this repo is the source; Figma variables are synced from
`build/tokens.flat.json`; the apps consume the generated code. Until the apps switch to
`WrTokens`, `--check` keeps the hand-written `WrTheme.swift` equal to the tokens.
