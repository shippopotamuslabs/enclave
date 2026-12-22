# ENC-1032 spike: drop the NeoBrutalist Android theme family?

Status: spike report only. The report makes no product change.
Scope: Android (`:core:presentation:ui`, `:app`, `:feature:*`, `:core:*`).
Desktop Rust keeps its own Neo chrome under `contracts/DESKTOP_RULES.md`.
The spike does not touch desktop.

Base: `ccb1551b3` in both worktrees.
Report worktree: `/tmp/enc15-wt/ENC-1032` (`shippopotamus/enc-1032-spike-drop-neo-theme`).
Prototype worktree: `/tmp/enc15-wt/ENC-1032-proto` (`spike-enc-1032-textbutton-prototype`).
Prototype commit: `4bf72d31c`. The prototype code lives only there.

## Recommendation in one paragraph

Pick Option C: delete the Neo family now, keep the Enclave surface engine
under the single Tonal family, and migrate components to Material 3
wrappers one at a time behind their own goldens. Family deletion is
mechanical and compiler-guided. The surface engine already renders
Tonal correctly (borderless filled surfaces, no offset shadow except the
locked user-bubble shadow). A full Material rewrite in one step (Option A)
buys the same endpoint with one large golden churn. Option B keeps every
dual-family cost and still loses the hard offset shadow, because Material
elevation cannot draw it. The exact decision question for Sean sits in
the decision packet near the end of the report.

## 1. Verified inventory

Method: `grep -r` counts over `*.kt` in the report worktree, excluding
`build/` output. Golden counts: `find` over
`*/screenshotTestDefaultDebug/reference/*.png`. File bodies support the
classification in §2. The report names its one soft count where it occurs
(Tonal goldens by elimination).

### 1.1 `NeoBrutalist` files, repo-wide

`NeoBrutalist` appears in 115 Kotlin files and 483 lines:

| Source set | Files | Lines |
|---|---|---|
| `src/main` | 21 | 38 |
| `src/test` | 13 | 50 |
| `src/screenshotTest` | 80 | 390 |
| `detekt-rules/src/architectureTest` | 1 | 5 |
| Total | 115 | 483 |

Production code carries only 38 lines. Screenshot tests carry 390 lines.
The 21 main files:

- Theme core (6): `EnclaveThemeId.kt` (1),
  `NeoBrutalistSpec.kt` (3), `EnclaveThemeSpec.kt` (1),
  `ColorSchemeResolver.kt` (1), `Theme.kt` (2),
  `ShippopotamusTokens.kt` (1).
- Persistence and settings (5): domain `ThemePreferences.kt` (1),
  `ThemePreferencesMapping.kt` (1), `SettingsModels.kt` (1),
  `SettingsViewModel.kt` (2), `ThemeFamilySelection.kt` (4).
- Component previews (10 files, 2 lines each = one Neo light preview and
  one Neo dark preview): `EnclaveTextButton.kt`, `EnclaveSwitch.kt`,
  `EnclaveSurface.kt`, `EnclaveDivider.kt`, `EnclaveDropdownField.kt`,
  `EnclaveSwipeToDeleteRow.kt`, `EnclaveChooserGroupPart2.kt`,
  `EnclaveDialogs.kt`, `ShimmerEffect.kt`,
  `InFeatureOptionalPackCardPart2.kt`. Seven sit under
  `component/enclave/`; three sit in `dialog/`, `download/`, and
  `component/` beside it.

The 13 test files hold 50 lines. Two files test Neo only:
`ColorSchemeResolverNeoTest.kt` and `EnclaveNeoTokensTest.kt` (the second
holds zero `NeoBrutalist` lines; it tests the `EnclaveNeoTokens` symbol).
Eleven files test both families and hold Neo cases to trim, led by
`EnclaveThemeSpecTest.kt` (8), `EnclaveShapesSpecTest.kt` (8), and
`EnclaveTypographySpecTest.kt` (7).

Headline symbols:

| Symbol | Lines | Files | Main lines |
|---|---|---|---|
| `EnclaveThemeId` | 984 | 107 (main 20, test 5, screenshot 81) | 71 |
| `EnclaveThemeSpec` | 48 | 15 | — |
| `LocalEnclaveTheme` + `EnclaveThemeAccessor` | 1,344 | 215 | — |
| `EnclaveNeoTokens` | 92 | 21 | — |

Spec access dominates the coupling. One spec serves both families today.
Components read `EnclaveThemeAccessor` roles and never branch on the
family. Deleting the family changes spec values. It does not rewrite
215 files.

### 1.2 Tokens and helpers: surfaces, press, shadows

`enclaveSurface` (the spec-policy surface modifier):

- Word hits: 140 lines repo-wide.
- Call sites: 63 `enclaveSurface(` lines in 52 main files.
- Definitions (3, all in `component/enclave/`): `enclaveSurface`
  (`EnclaveModifiers.kt:168`), `enclaveSurfaceEdges`
  (`EnclaveModifiersPart2.kt:36`), `enclaveSurfaceClipClickable`
  (`EnclaveModifiersPart2.kt:127`, internal).

`enclaveButtonPress` (the shared press modifier): 18 lines in 3 files.
The definition and args live in `EnclaveButtonPressState.kt`.
`EnclavePrimaryButton.kt` and `EnclaveSecondaryButton.kt` consume it.
No other component uses it.

Shadows:

- Spec roles: `EnclaveElevations` (`EnclaveThemeSpec.kt:180`) carries
  `cardShadowOffset`, `buttonShadowOffset`, `userBubbleShadowOffset`,
  `useHardShadow`, `hardShadowColor`.
- Neo values: `buttonShadowOffset` 5dp dark / 2dp light
  (`EnclaveNeoTokens.kt:54`), `useHardShadow = true`,
  `hardShadowColor` black on dark / slate `#0F172A` on light
  (`Color.kt:25`).
- Tonal values: offsets 0dp, `useHardShadow = false`, transparent shadow.
- Locked exception: `userBubbleShadowOffset` stays 6dp in both families
  (`UI_DESIGN_SPEC.md` §2). The user bubble draws its hard shadow under
  Tonal today. Shadow drawing code must survive any family deletion
  while that lock stands.
- `enclaveButtonShadowOffset()` (`EnclaveModifiers.kt:74`) gates the
  offset on `useHardShadow`: Tonal gets 0dp.
- `enclaveHardShadow` (public modifier, `EnclaveModifiers.kt:89`) has
  zero call sites. Only its definition files mention it. Any option may
  delete it as dead code.
- `EnclaveNeoTokens` (86 lines) mixes Neo-only geometry (4dp corner,
  2dp border, hard offsets) with family-shared metrics that live there
  by history: `iconButtonSize` 44dp, `trailingActionSize` 48dp,
  `albumThumbnailSize` 72dp, `rowSpacing`, `sectionHeaderLetterSpacing`.
  Deletion must re-home the shared metrics, not delete them. The spec
  bundle already copy-holds the locked shapes (`EnclaveThemeSpec.kt:108`).

One Neo leftover draws under Tonal today: `EnclaveSecondaryIconButton`
passes an explicit 2dp shadow offset with `withShadow = true`
(`EnclaveIconButton.kt`). The surface node honors an explicit offset in
both families. Tonal therefore shows a hard shadow on every secondary
icon button. Section 3 treats the fix as its own decision.

### 1.3 Theme identity, persistence, and the stored-preference path

Four representations of the family exist. The app shell maps between
the domain and UI mirrors so domain types never reach composables:

| Layer | Type | File |
|---|---|---|
| Domain (persisted) | `ThemeFamily { Tonal, NeoBrutalist }` | `core/domain/.../theme/ThemePreferences.kt:16` |
| UI mirror | `EnclaveThemeId { Tonal, NeoBrutalist }` | `core/ui/theme/EnclaveThemeId.kt:4` |
| Settings UI | `ThemeFamilyUi { Tonal, NeoBrutalist }` | `feature/settings/SettingsModels.kt:122` |
| Spec bundle | `EnclaveThemeSpec.id: EnclaveThemeId` + `dark` | `core/ui/theme/EnclaveThemeSpec.kt:353` |

Read path at runtime:

1. `DataStoreThemePreferencesRepository`
   (`core/infrastructure/data/.../DataStoreThemePreferencesRepository.kt`)
   reads `theme_family` and `theme_color_mode` string keys from the
   shared settings DataStore.
2. `ObserveThemePreferencesUseCase` exposes the domain
   `ThemePreferences` flow. The domain default is already Tonal plus
   System (ENC-430). Fresh installs start on Tonal. A stored family
   always wins over the default.
3. `EnclaveAppViewModel` (`app/.../presentation/EnclaveAppViewModel.kt`)
   maps prefs to the UI mirror via `ThemePreferencesMapping.toUi()`
   (`app/.../theme/ThemePreferencesMapping.kt:11`) and feeds
   `EnclaveTheme(darkTheme, dynamicColor = false, themeFamily)`
   in `MainActivity.kt:70` and `EnclaveApp.kt:109`.
4. `EnclaveTheme` (`Theme.kt:73`) resolves `(family, dark)` through
   `EnclaveThemeSpecFactory.resolve` (`EnclaveThemeSpec.kt:574`) and
   wraps `MaterialTheme` with the bridge
   (`ColorSchemeResolver`, `TypographyResolver`, `ShapeResolver`).

Write path: Settings ▸ Appearance renders `ThemeFamilySelection`
(a two-segment `EnclaveSegmentedControl`: "Shippopotamus Material" /
"Neo-Brutalist", `ThemeFamilySelection.kt:18`). Selection flows through
`SettingsViewModel.onThemeFamilyChange` (`SettingsViewModel.kt:243`)
to `SetThemeFamilyUseCase` to the DataStore write. The live tree
recomposes from the persisted flow. No restart applies the change.

Legacy migration already in place: `theme_color_mode` falls back to
the legacy `settings_theme` key (`SettingsPreferenceKeys.THEME`,
values `DARK`/`LIGHT`) when no explicit mode exists
(`DataStoreThemePreferencesRepository.kt:49`). The family has no legacy
source. The legacy `AppTheme` carried the mode only.

Stored-Neo migration under deletion needs no DataStore work. The
repository parses the stored string defensively:

```kotlin
prefs[FAMILY_KEY]?.let { runCatching { ThemeFamily.valueOf(it) }.getOrNull() }
    ?: ThemePreferences().family
```

Remove `ThemeFamily.NeoBrutalist` and a stored `"NeoBrutalist"` value
fails `valueOf`, hits the catch, and lands on Tonal. The next explicit
write overwrites the stale string. The user lands on Tonal at their
stored light/dark/system mode, with no notice. Count of stored-Neo
installs: unknown. The spike found no telemetry source for it.

Exhaustive switches the compiler will force open (6 sites, 9 branches):

- `ThemePreferencesMapping.kt:16` (domain → UI family)
- `SettingsViewModel.kt:190` (domain → settings UI)
- `SettingsViewModel.kt:247` (settings UI → domain)
- `ThemeFamilySelection.kt:22` (settings UI → segment index)
- `EnclaveThemeSpecFactory.resolve` (`EnclaveThemeSpec.kt:577`)
- `ColorSchemeResolver.resolve` (`ColorSchemeResolver.kt:28`)

Two defaults name Neo directly and flip with it:

- `EnclaveTheme(themeFamily = EnclaveThemeId.NeoBrutalist)`
  (`Theme.kt:76`): a bare `EnclaveTheme {}` renders Neo with the system
  dark flag. Eighteen generic previews per the Konsist census (see 1.4)
  sit on this default.
- `LocalEnclaveTheme` default (`Theme.kt:37`):
  `NeoBrutalistSpec.resolve(dark = true)`. Previews and tests that read
  the accessor outside a theme get Neo dark today.

`dynamicColor` stays hardcoded `false` in `EnclaveAppViewModel`. Family
deletion does not change that path.

### 1.4 Preview and screenshot-golden matrix

The matrix is families × modes: Tonal/Neo × Light/Dark. Two harnesses
carry it: `@Preview` functions in `src/main`, and screenshot tests
(`src/screenshotTest`) that render named preview functions to goldens.

Counts (grep method in the header):

| Matrix cell | `src/main` preview functions | `src/screenshotTest` render functions | Golden PNGs |
|---|---|---|---|
| Tonal Light | 10 | 188 | ≈190 by name |
| Tonal Dark | 10 | 187 | ≈188 by name |
| Neo Light | 10 | 188 | 189 |
| Neo Dark | 10 | 188 | 190 |
| Total | 40 | 751 | 803 (Neo 379, Tonal 424) |

Notes on the counts:

- Matrix-named functions total 804 grep hits. Thirteen hits sit in
  `PreviewMatrixKonsistTest.kt` fixture strings, not real functions.
  Real render functions: 791 (main 40 + screenshot 751).
- `src/main` holds 40 matrix functions for 10 components × 4 cells.
  The Konsist invariant (`PreviewMatrixKonsistTest`, ENC-784) covers
  only the matrix-adopting subset, defined structurally by matrix-named
  previews in the component file. Its adoption census counted 55 public
  `Enclave*` composables: 8 full-matrix then (10 now),
  18 generic-preview-only under bare `EnclaveTheme {}` (Neo dark),
  29 with no preview. The invariant forbids a partial matrix on an
  adopting component. It does not require adoption.
- `@Preview` annotations in `src/main`: 179 across 81 files. The matrix
  names are a subset. Screenshot tests define their own render
  functions and call them in all four cells.
- Screenshot Kotlin files: 84 total. 80 reference `NeoBrutalist`.
- Goldens by module: `:core:presentation:ui` 313, `:feature:settings`
  186, `:feature:chat` 160, `:feature:studio` 48,
  `:feature:onboarding` 40, `:feature:download` 30,
  `:feature:history` 22, `:app` 4. Total 803.
- Neo PNGs by filename substring: 379 (NeoLight 189, NeoDark 190).
  Tonal PNGs: 424 by elimination (803 − 379). Filename counts give
  TonalLight ≈190 and TonalDark ≈188; 46 Tonal goldens carry other
  names (for example "Solid Dark" variants). Treat 424 as the Tonal
  total and the 190/188 split as approximate.
- `EnclaveThemeId` screenshot lines: 887 in 81 files. Each screenshot
  function names its family and mode explicitly. Deleting a family
  deletes its functions. It does not leave dangling calls.

Golden cost of the matrix today: every shared-component change renders
and reviews four cells. Neo cells consume 379 of 803 goldens (47%).

## 2. Component classification: `component/enclave/`

Directory:
`core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/enclave/`.
54 files, 5,652 lines. Classes:

- **Wraps M3**: the body delegates interaction/rendering to a Material 3
  primitive and feeds spec colors/shapes into it.
- **Hand-rolled**: the body builds the surface with `enclaveSurface`,
  `enclaveSurfaceClipClickable`, or `enclaveButtonPress`, plus foundation
  `clickable`. The custom node draws fill, border, and hard shadow.
- **Layout**: composition only (rows, headers, scaffolds). No surface of
  its own. It delegates named buttons to `Enclave*` components.
- **Engine**: internal draw/interaction machinery, no public component.
- **Renderer**: hand-drawn progress art (Canvas).

"Custom behavior" names what a Material rewire must reproduce or drop:
Neo shadow/press (hard offset shadow, press scale/corner morph, shadow
collapse), hand-set metrics (heights under the 48dp gospel minimum),
manual disabled treatment. "M3 gain" names what the primitive adds:
48dp minimum interactive size, `Role.Button`/merged semantics, focus
and hover state layers, built-in disabled colors.

| File | Class | Custom behavior kept today | M3 gain on rewire |
|---|---|---|---|
| `EnclavePrimaryButton.kt` (92) | Hand-rolled | Press morph + shadow via `enclaveButtonPress`; Neo shadow draws, Tonal offset 0; scale 0.96 Tonal, 1.0 Neo; 52dp min height; disabled drops shadow, swaps to `surfaceVariant` | `Button` shape/state layer; already ≥48dp tall |
| `EnclaveSecondaryButton.kt` (57) | Hand-rolled | Same press engine; surface fill; Neo shadow draws; disabled dims text to 38% alpha | `OutlinedButton`/`FilledTonalButton` roles |
| `EnclaveTextButton.kt` (99) | Hand-rolled | No shadow/border/morph; 12dp/8dp padding; height ≈36dp (<48dp); disabled tints text variant only (38% alpha), lambda variant does not dim | `TextButton`: `Role.Button`, hover/focus, 48dp min |
| `EnclaveIconButton.kt` (331) | Hand-rolled | Naked bar treatment or boxed tile; secondary tile always draws 2dp hard shadow (both families); sizes 44dp default, 40dp tile (<48dp); manual `Role.Button` | `IconButton`: 48dp touch, state layer, roles built in |
| `EnclaveMediaActionButton.kt` (81) | Hand-rolled | `enclaveSurface` + 44dp icon well (`EnclaveNeoTokens.iconButtonSize`); shadow offset helper | `IconButton` (filled variant) |
| `EnclaveFilterChip.kt` (97) | Hand-rolled | `enclaveSurfaceClipClickable`; custom selected/check art path | `FilterChip`: selected state, check icon, 48dp touch |
| `EnclaveSegmentedControl.kt` (87) | Hand-rolled | 40dp track height (<48dp); per-segment `clickable`, no indication, no role | `SegmentedButton`: roles, state layers, 48dp |
| `EnclaveStepper.kt` (121) | Hand-rolled | 44dp segments (<48dp); manual `Role.Button` semantics; 2dp Neo-token dividers | Segmented/stepper primitives; 48dp |
| `EnclaveThemeChip.kt` (69) | Hand-rolled | `defaultMinSize(minHeight = 52dp)` + clip-clickable surface | Chip primitives |
| `EnclaveSelectionCard.kt` (63) | Hand-rolled | Clip-clickable surface card; selection read from mark art | `Card(onClick)`: ripple, elevation, roles |
| `EnclaveChevronCard.kt` (107) | Hand-rolled | Clip-clickable surface row + chevron affordance | `Card`/`ListItem` |
| `EnclaveActionRow.kt` (68) | Hand-rolled | `enclaveSurface` + plain `clickable` (no role, no min height) | `ListItem(onClick)` |
| `EnclaveNavRow.kt` (94) | Hand-rolled | `enclaveSurface` + `clickable` row | `ListItem(onClick)` |
| `EnclaveDestructiveRow.kt` (102) | Hand-rolled | `enclaveSurface` + `clickable(enabled)`; error tint by caller colors | `ListItem` with error roles |
| `EnclaveAlbumSelectionRow.kt` (128) | Hand-rolled | `enclaveSurface` thumbnails at Neo-token 72dp; `clickable` row | `ListItem` + image surface |
| `EnclaveToggleRow.kt` (100) | Hand-rolled | Surface row; whole-row `clickable` flips state; embeds `EnclaveSwitch` (an M3 wrapper) | `ListItem` + `Switch` with merged toggle semantics |
| `EnclaveChooserGroup.kt` (188) | Hand-rolled | 48dp rows; conditional `clickable`; plain `Box`/`Row` layout, no surface node at row level | `ListItem` group semantics/roles |
| `GoogleSignInButton.kt` (74) | Hand-rolled | `enclaveSurface` + `clickable`; 48dp min height; hard shadow offset drawn | `Button(OutlinedButton)` |
| `EnclavePanel.kt` (61) | Hand-rolled | `enclaveSurface` column container; Neo-token 4dp row spacing | `Card`/`Surface` container |
| `EnclaveSurface.kt` (78) | Hand-rolled | The container primitive: `Box` + `enclaveSurface` node; border policy by family (Neo always, Tonal outlined only) | `Surface`/`Card` (loses offset shadow) |
| `EnclaveBadge.kt` (43) | Hand-rolled | `enclaveSurface` pill label, no interaction | `Badge`/`AssistChip` surface |
| `EnclaveIconTile.kt` (52) | Hand-rolled | 40dp spec tile (`iconTileSize`) on `enclaveSurface` | `Surface` tile |
| `EnclaveSelectionMark.kt` (73) | Hand-rolled | 28dp mark on `enclaveSurface`; manual semantics description | Checkbox/radio visuals from M3 |
| `EnclaveCheckbox.kt` (79) | Wraps M3 | Thin: M3 `Checkbox` ×2 overloads with spec-fed colors. No custom draw | Already M3: roles, 48dp, state layer |
| `EnclaveSwitch.kt` (74) | Wraps M3 | Thin: M3 `Switch` with spec-fed colors | Already M3 |
| `EnclaveDivider.kt` (77) | Wraps M3 | Thin: M3 `HorizontalDivider`; full 4-way preview matrix | Already M3 |
| `EnclaveScaffold.kt` (191) | Wraps M3 | M3 `Scaffold`/`SnackbarHost` + glass overlay seam (`EnclaveTabScaffold`) | Already M3 |
| `EnclaveOutlinedTextField.kt` (143) | Wraps M3 | M3 `OutlinedTextField` + spec shape (`extraSmall`) and colors helper | Already M3 |
| `EnclaveSearchField.kt` (97) | Wraps M3* | M3 `OutlinedTextField` (48dp) + M3 `IconButton` clear; *field sits on `enclaveSurface` | Already M3; drop surface node |
| `EnclaveApiKeyField.kt` (131) | Wraps M3* | `EnclaveOutlinedTextField` + raw M3 `TextButton` ("Clear Saved Key", error tint); visibility toggle delegates | Already M3 (note raw `TextButton` precedent) |
| `EnclaveDropdownField.kt` (142) | Wraps M3 | `ExposedDropdownMenuBox` + `EnclaveOutlinedTextField` + M3 `DropdownMenuItem`; menu surface via `enclaveMenuSurface` | Already M3; menu chrome is the custom part |
| `EnclaveSwipeToDeleteRow.kt` (122) | Wraps M3 | M3 `SwipeToDismissBox` with spec error-container colors | Already M3 |
| `EnclaveDisabledActionTooltip.kt` (86) | Wraps M3 | M3 `TooltipBox`/`PlainTooltip`; disabled-click swallow helper | Already M3 |
| `EnclaveModalBottomSheet.kt` (137) | Wraps M3 | `JumpFreeModalBottomSheet` over M3 sheet state; `BottomSheetDefaults` handle fed spec shape/color | Already M3 (handle shape is the family hook) |
| `EnclaveAppBarChrome.kt` (59) | Wraps M3 | M3 `Surface` + `HorizontalDivider` hairline; glass effect modifier; Neo renders solid (glass disabled) | Already M3; glass stays custom (Haze) in every option |
| `EnclaveSheetTabRow.kt` (100) | Wraps M3* | M3 `HorizontalDivider` underline; *tabs are hand-rolled `clickable` with custom indicator bar, no role | `TabRow`: selected semantics, indicator animation |
| `EnclaveCircularProgressIndicator.kt` (148) | Renderer | Full Canvas spinner reimplementation (determinate + indeterminate), 32dp art, spec colors | M3 `CircularProgressIndicator`: animation, semantics, RTL |
| `EnclaveBackScreenHeader.kt` (63) | Layout | `EnclaveAppBarChrome` + `EnclaveIconButton` + spec-typed `Text` | None direct; inherits button rewire |
| `EnclaveSheetHeader.kt` (85) | Layout | Row layout; back/close via `EnclaveIconButton` | None direct |
| `EnclaveProviderConfigureScaffold.kt` (104) | Layout | `EnclaveTabScaffold` + back header + `EnclavePrimaryButton` save bar | None direct; inherits button rewire |
| `EnclaveSectionHeader.kt` (35) | Layout | `Text` only; letter spacing from `EnclaveNeoTokens` (0.8sp) | None (token re-home only) |
| `EnclaveSystemBarStyle.kt` (27) | Layout | Side-effect only: system bar colors from `MaterialTheme.colorScheme.surface` | None |
| `EnclaveTelemetrySheetContent.kt` (184) | Layout | Sheet typography/panels composed of `Text` rows; no surface node hits | None direct |
| `EnclaveWizardStepBar.kt` (52) | Layout | Progress segments at 6dp height; pure layout | None (non-interactive) |
| `EnclavePasswordVisibilityToggle.kt` (29) | Layout | Delegates to `EnclaveIconButton` at Neo-token 48dp trailing size | Inherits icon-button rewire |
| `EnclaveModifiers.kt` (215) | Engine | `enclaveSurface`/`enclaveMenuSurface` node entry, border policy resolution, glass effect, shadow/border color helpers | Deleted in A/B; kept (retargeted) in C |
| `EnclaveModifiersPart2.kt` (147) | Engine | `enclaveSurfaceEdges`, `enclaveSurfaceClipClickable` (clip + clickable chain) | Deleted in A/B; kept in C |
| `EnclaveSurfaceNode.kt` (219) | Engine | Draw node: shadow path, shaped fill, border last. Explicit offset draws in both families | Deleted in A/B (M3 `Surface`/`Card` draw); kept in C |
| `EnclaveBorderRenderer.kt` (198) | Engine | Foundation `BorderLogic` replica for the node border pass | Deleted with the node |
| `EnclaveBorderRendererPart2.kt` (89) | Engine | Border draw helpers (rectangle/rounded/corners) | Deleted with the node |
| `EnclaveHardShadowNode.kt` (88) | Engine | Offset-fill draw node behind `enclaveHardShadow` (zero callers) | Deleted in every option |
| `EnclaveButtonPressState.kt` (134) | Engine | Press `InteractionSource` + animated corner/scale; reduced-motion snap; Neo = no-morph (1.0 scale) | M3 has no corner-morph press; keep only if gospel morph ships |
| `OutlineCache.kt` (67) | Engine | Outline/path cache for the draw nodes | Deleted with the node |
| `EnclaveChooserGroupPart2.kt` (65) | Engine (previews) | Preview functions only; carries the Neo matrix previews for two components | Deleted with the family (Options A/C) |

Counts: Wraps M3 13 (2 hybrid), Hand-rolled 23, Layout 8, Renderer 1,
Engine 9. Total 54. Hand-rolled interactives and containers are the
rewire surface for Options A/B. Layout files need no direct work; they
inherit whichever button and surface primitives survive. Engine files
serve both families today. They are not Neo-only code: the node resolves
border policy, glass, and the locked bubble shadow from the active spec.

Two findings the table exposes:

- Sub-48dp interactive heights exist in both families today:
  segmented track 40dp, stepper segments 44dp, icon buttons 44dp,
  secondary icon tiles 40dp, text buttons ≈36dp. The gospel requires
  48×48dp for every interactive (`android/compose.md`) and
  `UI_DESIGN_SPEC.md` §1 states 48dp targets. Material rewires fix
  compliance. They also change pixels. The fixes belong to the rewire
  step for each component, not to the family deletion step.
- Only `EnclaveStepper`, `EnclaveSelectionMark`, and the icon buttons
  set semantics roles by hand. Every other hand-rolled `clickable`
  exposes no role. Material primitives supply `Role.Button`, toggle
  and selected semantics, focus indication, and hover state layers.

## 3. Options

Shared facts for the options:

- Components already form one spec-driven implementation per component.
  No component branches on the family (Konsist/Detekt posture in
  `UI_DESIGN_SPEC.md` §2). Family deletion moves spec values. It does
  not rewrite component bodies.
- The Material bridge already derives the full M3 color roles, type
  scale, and shapes per family (`Theme.kt`, `ColorSchemeResolver`,
  `TypographyResolver`, `ShapeResolver`). The §2 "target contract" is
  mostly shipped. Open bridge work is Tonal-first polish, not a Neo
  prerequisite.
- §4 locked specs (chat bubbles, input bar, history) use family-identical
  locked shapes (`EnclaveThemeSpec.kt:108`). No option breaks §4 by
  deleting the family. Component rewires must still respect §4 locks
  (input bar metrics, bubble corners) per migration sub-issue.
- Desktop stays out of every option. `AGENTS.md` sanctions Neo-brutalist
  product chrome on `desktop/` only (owner Sean). Android deletion does
  not touch `desktop/src/theme.rs`.

### Option A — Delete Neo, rewire everything to Material wrappers

Delete the family and rewrite the 23 hand-rolled components plus the
Canvas progress indicator onto M3 primitives (`Button`, `TextButton`,
`IconButton`, `Card`, `ListItem`, `FilterChip`, `SegmentedButton`,
`TabRow`, `Surface`). Delete the draw engine (661 lines: surface node,
border renderers, hard-shadow node, outline cache). Feed spec colors
and shapes into the primitives through the existing bridge. Keep the
`Enclave*` names and parameter surfaces where callers depend on them
(the prototype pattern in §5).

- **Files touched:** the 21 main Neo files (§1.1); theme core deletes
  (`NeoBrutalistSpec.kt` 87 lines, `EnclaveNeoTokens.kt` slimming with
  shared metrics re-homed, `Color.kt` Neo colors deleted — keep
  `ErrorRed`/`SuccessGreen`/`ProviderTier*` only where callers remain;
  `ProviderTier*` serves `OpenRouterProvidersBottomSheet` in both
  families); Neo builder branches in `EnclaveThemeSpec.kt` and
  `neoColorScheme` in `ColorSchemeResolver.kt` (≈100 lines);
  23 component rewires + 1 renderer swap; engine deletions (8 files,
  `ButtonPressState` only if the press morph dies with the rewrite);
  Settings picker removal (`ThemeFamilySelection.kt`,
  `SettingsModels.ThemeFamilyUi`, 2 ViewModel mappings); persistence
  enum trim (domain + UI mirror + mapping).
- **Golden volume:** delete 379 Neo PNGs (47%). Re-record Tonal goldens
  for every screen containing a rewired component. Buttons and surfaces
  appear across settings, chat, dialogs, and sheets, so expect most of
  the 424 Tonal PNGs to re-record. Upper bound: 803 PNGs touched
  (379 deleted + 424 re-recorded).
- **Preview/test changes:** delete ≈396 Neo matrix functions (main 20,
  screenshot 376). Rewrite `PreviewMatrixKonsistTest` from 4-way to
  2-way (Tonal Light/Dark) or delete it. Bare `EnclaveTheme {}` previews
  flip from Neo dark to the new Tonal default (§1.3). Delete
  `ColorSchemeResolverNeoTest` and `EnclaveNeoTokensTest`. Trim Neo cases
  from 11 dual-family test files (50 test lines carry the string).
  Settings tests drop the Neo segment cases.
- **User-visible change:** the Settings theme-family picker disappears.
  Stored-Neo users open the app in Tonal (indigo accent, gospel palette,
  glass bars, rounded shapes, press scale 0.96, no offset shadows) at
  their stored mode. Sub-48dp controls grow to 48dp. The stray Tonal
  secondary-icon shadow (§1.2) disappears with the rewire.
- **Register breaks:** `UI_DESIGN_SPEC.md` §3 C1–C6 loses its "sanctioned
  for Neo only" half (peach/purple/zinc values deleted). C7 closes by
  removal (no Neo geometry remains to govern). C8 loses the Neo IBM Plex
  scale branch (`neoTypography()`); the shared serif reading style stays.
  C10 needs the ENC-137 pill-versus-square ratification before button
  rewires finalize shapes. C14 loses Neo `ErrorRed`/`SuccessGreen`
  values. §2 loses the Neo-geometry bullet and the "Neo opaque" glass
  clause. §1 preview invariant becomes Tonal-only. `AGENTS.md` loses
  exception row 1 (owner Sean). Each break needs Sean ratification per
  the §3 register rule; none is silent.
- **Migration:** stored `"NeoBrutalist"` self-migrates to Tonal through
  the existing `runCatching` fallback (§1.3). No DataStore schema change.
  Six exhaustive switches get compiler-guided edits. The settings picker
  removal is a product choice, not a compile requirement: the picker
  could stay pinned to Tonal, but a one-option picker is dead UI.
- **Maintenance saved:** goldens 803 → 424 before rewires, then stable
  at 424 with M3-owned rendering. Matrix previews halve (4 cells → 2).
  Engine −661 lines (plus press state −134 if dropped). Per-component
  interaction code (roles, focus, disabled, 48dp) moves to M3 and stops
  being maintained here. Residual cost: bridge completeness for the
  single family, and `Enclave*` wrapper upkeep at M3 upgrade time.

### Option B — Keep the Neo look through Material theming only

Keep both families and both enums. Express Neo only through bridge
values: palette (`ColorSchemeResolver.neoColorScheme` already does),
shapes (uniform 4dp via `ShapeResolver`), typography (existing Neo
scale). Rewire hand-rolled components to M3 primitives fed by the
bridge. Delete the draw engine. Hard offset shadows become M3 elevation
(blurred shadow plus tonal lift) or disappear. Outlined M3 variants
supply the 2dp borders where the primitive offers them.

- **Files touched:** 23 component rewires + renderer swap + engine
  deletions (same list as A) minus persistence, enums, settings picker,
  and spec-file deletes. Plus bridge additions: Neo border/elevation
  expression through M3 roles (filled variants are borderless by
  design, so bordered-everywhere needs outlined variants at most call
  sites). `EnclaveNeoTokens` shared metrics still need re-homing where
  the engine dies.
- **Golden volume:** delete 0 PNGs. Re-record up to 803: every Neo
  golden shifts (shadow model changes), and Tonal goldens shift wherever
  a shared component loses its custom surface (48dp mins, state layers,
  shape tokens). Review load stays at 100% and grows for the migration
  release itself.
- **Preview/test changes:** the 4-way matrix stays whole. Konsist
  unchanged. Neo tests survive in adapted form (bridge-role assertions
  replace draw assertions). No test file deletes outright.
- **User-visible change:** Neo stays selectable and recognizable
  (peach-on-charcoal dark, purple light, square corners, bordered
  surfaces). It loses the hard offset shadow and its press behavior.
  Buttons gain ripple state layers and 48dp minimums. The look reads as
  "Material with square corners", not neo-brutalism.
- **Register breaks:** C7 amends instead of closing: geometry exception
  stays, hard-shadow exception ends. C1–C6 sanctioned Neo values stay.
  `AGENTS.md` row 1 survives narrowed (palette and geometry only;
  shadows removed). §2 Neo-geometry bullet rewrites (shadow clause
  deleted). §1 matrix invariant unchanged. Smaller contract diff than
  A/C, still Sean-owned.
- **Migration:** none. Stored preferences, picker, defaults, and enums
  all stay. Rollback is a revert.
- **Maintenance saved:** engine −661 lines and per-component interaction
  code moves to M3. Nothing else shrinks: 803 goldens, 4-way previews,
  dual-family tests, and two spec builders all remain. New design risk:
  M3 primitives fight the bordered-everywhere rule at every call site.
  The team pays bridge work per component to fake a look the primitive
  does not offer. B saves the least and dilutes the identity it keeps.

### Option C — Delete Neo, keep the engine, migrate components one by one (hybrid, recommended)

Phase 1 deletes the family (Option A without the rewires). The surface
engine, press state, and overlay/glass machinery stay, retargeted to
the single Tonal spec: border policy resolves borderless/outlined,
offsets are 0 except the locked bubble shadow, glass is always on when
a host exists. Phase 2 migrates hand-rolled components to M3 wrappers
component by component (the §5 prototype is the template), each step
behind its own goldens. The engine shrinks file by file as its last
callers migrate. It fully deletes only if phase 2 completes everywhere.

- **Files touched (phase 1):** the 21 main Neo files; spec deletes as
  in A (`NeoBrutalistSpec.kt`, Neo branches ≈100 lines, Neo `Color.kt`
  values, `EnclaveNeoTokens` slimming with shared metrics re-homed to
  the spec or a neutral tokens file); persistence enum trim; settings
  picker removal; `Theme.kt` defaults flip to Tonal (both the
  `themeFamily` parameter default and the `LocalEnclaveTheme` default);
  screenshot Neo functions deleted (≈396). Phase 2 touches one component
  (plus its goldens) per step.
- **Golden volume:** phase 1 deletes 379 Neo PNGs and re-records ≈0
  Tonal PNGs (the engine renders Tonal identically; screenshot functions
  already name Tonal explicitly). Two optional pixel changes ride along
  only if Sean approves them in phase 1: zeroing the stray secondary-icon
  shadow, and the bare-default preview flip (preview-only, golden-free).
  Phase 2 re-records per component (the TextButton slice in §5 shows the
  size of one step).
- **Preview/test changes:** phase 1 halves the matrix (4-way → 2-way).
  `PreviewMatrixKonsistTest` rewrites to Tonal Light/Dark. Test deletes
  and trims match Option A. Phase 2 adds no matrix work; migrated
  components keep their 2-way cells.
- **User-visible change:** phase 1 matches Option A exactly (picker
  gone, stored-Neo users land on Tonal, Neo look gone). Tonal pixels do
  not change in phase 1. Phase 2 brings M3 gains incrementally:
  48dp compliance, roles, focus/hover per component.
- **Register breaks:** identical to Option A (C1–C6 Neo half, C7, C8 Neo
  branch, C14 Neo values, §1/§2 clauses, `AGENTS.md` row 1). C10/ENC-137
  still gates button shapes in phase 2. The engine retention needs one
  honest register note until phase 2 ends: custom surface drawing
  remains as Tonal debt with a named exit (per-component migration),
  not as a new preserve-mode surface.
- **Migration:** identical to Option A (self-migration through
  `runCatching`, six compiler-guided switches, picker removal decision).
- **Maintenance saved:** phase 1 captures the matrix savings (goldens
  803 → 424, previews halve, Neo tests delete, spec branches delete).
  Phase 2 captures the engine savings gradually (−661 lines as callers
  empty out). Cost: two phases to full Option A savings, and the engine
  obligation (node fixes, M3 upgrade compat) persists during phase 2.
  Benefit: every step stays small, reviewable, and golden-scoped. The
  family decision and the Material decision stop blocking each other.

## 4. Recommendation and decision packet

Recommendation: **Option C** (delete the family, keep the engine under
Tonal, migrate components to Material wrappers one at a time). Reasons,
from the evidence:

1. Fresh installs already default to Tonal (ENC-430). Neo persists only
   as an opt-in for existing installs. Deletion removes a legacy path,
   not the current default experience.
2. Production coupling is thin: 38 `NeoBrutalist` lines in `src/main`.
   The cost lives in the test matrix (390 screenshot lines, 379 goldens,
   ≈396 Neo render functions). Phase 1 pays that cost once, in pure
   deletions.
3. The engine is dual-family code, not Neo code. `EnclaveSurfaceNode`
   resolves Tonal border policy and glass today, and the locked §2
   bubble shadow needs offset drawing under any single-family outcome.
   Deleting the engine in the same step as the family (Option A) couples
   two risks with no need.
4. Option B keeps the full matrix cost and cannot reproduce the hard
   offset shadow. It spends the rewire budget to keep a diluted look.

Option A remains the correct end state if Sean wants the engine gone
without a long phase 2. Option C reaches it in bounded steps and stops
cleanly after phase 1 if priorities change.

### Decision packet for Sean

Exact question:

> Sean: approve deleting the Android NeoBrutalist family — stored Neo
> preferences silently migrate to Tonal on upgrade, the Settings
> theme-family picker is removed, and 379 Neo screenshot goldens are
> deleted — while keeping the Enclave surface engine under Tonal and
> migrating components to Material 3 wrappers one at a time (Option C),
> instead of keeping Neo through Material theming only (Option B:
> peach/square/bordered look stays, hard offset shadows are removed,
> full 803-golden matrix stays) or doing the full Material rewrite in
> one step (Option A: same deletion as C plus all component rewires
> and engine removal up front)?

Sub-decisions (needed under A or C; recommended default first):

1. Stored-Neo users: silent switch to Tonal at upgrade (default; the
   `runCatching` fallback already does this), or a one-time in-app
   notice that the Neo theme was retired?
2. Stray Tonal shadow: remove the 2dp hard shadow
   `EnclaveSecondaryIconButton` draws under Tonal today (default; it is
   a Neo leftover, and removal shifts only goldens containing that tile),
   or keep it as Tonal chrome?
3. Button shape for rewires: ratify the gospel pill as the Tonal default
   (ENC-137), or keep the shipped 12dp square variant? The §5 prototype
   stays neutral (rectangular) until Sean decides. Primary and secondary
   button rewires cannot finalize shapes before this answer.

If Sean keeps Neo as product identity on Android (the desktop posture),
pick Option B and accept the shadow loss in C7. The spike found no
middle option that keeps hard shadows without the custom engine.

## 5. Prototype: `EnclaveTextButton` as a Material 3 `TextButton` wrapper

Location: prototype worktree only
(`/tmp/enc15-wt/ENC-1032-proto`, branch
`spike-enc-1032-textbutton-prototype`, commit `4bf72d31c`:
`feat(ui): prototype EnclaveTextButton as Material3 TextButton wrapper (ENC-1032)`).
One file changed (+46/−21):
`core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/component/enclave/EnclaveTextButton.kt`.
No prototype code enters the report worktree or any production branch.

The rewrite wraps `androidx.compose.material3.TextButton` behind both
existing overloads. It tunes the primitive to the current visuals:
transparent container, `RectangleShape` (the current `clickable` draws
an unclipped rectangular ripple), `contentPadding` 12dp/8dp (the current
manual padding), `labelLarge` SemiBold text, and the caller `color` at
38% alpha when disabled (the current manual disabled tint). The lambda
variant captures the ambient `LocalContentColor` for both enabled and
disabled states, because the current `Row` variant applies no tint and
callers supply their own colors. The four matrix previews stay
byte-identical, so the orchestrator can golden-compare rest states
directly.

Call-site census (report-worktree grep, `src/main`): 64
`EnclaveTextButton(` hits including 2 definitions and 4 previews, so
≈58 call sites. No caller passes `color=`. The lambda variant serves
`VaultMismatchConfirmDialog`, `CredentialsConfigurationForm`,
`TtsConfigurationForm`, and `LiveVoiceConfigureScreen` (spinner plus
label content). The text variant serves dialogs, sheets, banners, and
rows across chat, settings, history, download, and `:core:presentation:ui`.

Design notes encoded in the prototype:

- `EnclaveApiKeyField` already calls the raw Material `TextButton` for
  its error-tinted "Clear Saved Key" action. The wrapper pattern has an
  in-repo precedent.
- The M3 `TextButton` content slot is a `RowScope`, matching the lambda
  variant signature exactly. No adapter lambda is needed.
- `ButtonDefaults.textButtonColors(...)` carries the disabled treatment,
  so the body drops the manual `if (enabled) color else color.copy(...)`
  branch.

### API breaks

None in signatures. Both overload parameter lists stay byte-identical
(names, order, defaults). Callers compile unchanged:

- Text variant: `(text, onClick, modifier, enabled, color = primary)`.
- Lambda variant: `(onClick, modifier, enabled, content: RowScope)`.

Behavioral breaks (no signature change):

- Height grows to the 48dp minimum interactive size (unavoidable inside
  the M3 primitive). Bare calls today measure ≈36dp (labelLarge line
  plus 8dp+8dp padding). Callers that already pass
  `Modifier.heightIn(min = 48.dp)` (`VaultMismatchConfirmDialog`) see no
  growth.
- Semantics merge: Material merges descendant semantics into the button
  node. TalkBack reads one button node. Today the clickable `Row`/`Box`
  exposes no merged role node.
- Ripple bounds to the (rectangular) shape. Pressed-state pixels differ
  from the current unbounded ripple. Rest-state screenshot tests render
  unfocused and unpressed, so rest goldens should differ only by size.
- Lambda-variant content `LocalContentColor`: the prototype captures the
  ambient color, so caller tints do not shift. A stock-default rewrite
  (Option A end state) would tint content `primary` and dim it when
  disabled. That choice belongs to the migration sub-issue, not hidden
  in the wrapper.
- Row arrangement: the M3 button row centers its content group. The
  current `Row` packs from the start. Observed lambda callers wrap
  content, so the delta should not render. A caller passing
  `fillMaxWidth` with multi-child content would shift; none observed.

### Visual risks

- Overall height growth in dialogs and sheets that stack text buttons
  (dialog action rows, bottom-sheet footers). Layouts may reflow by
  ≈8–12dp per button row.
- State layers (hover, focus, press) tint the label background where
  today only a ripple shows. Invisible at rest; visible in manual QA
  with keyboard, mouse, or touch press capture.
- Disabled lambda-variant labels keep full-strength color in the
  prototype (faithful to today). Stock M3 dims them. Reviewers must not
  mistake the faithful choice for the Option A end state.

### Golden delta the orchestrator must measure

The child ran no Gradle build (brief constraint). On the prototype
branch, run the screenshot suites and diff every PNG against the base
branch:

1. `:core:presentation:ui` controls suite (`EnclaveControlsScreenshotTest`,
   TextButton previews ×4 cells): pixel-diff count and button height
   delta per cell. Expect rest-state diffs from height only.
2. Dialog and sheet goldens containing `EnclaveTextButton`: vault
   mismatch dialog, CAC session and chat confirm dialogs, settings
   bottom sheets (BYOK, model deletion, data controls, subscriptions),
   history delete dialog, download notices.
3. Lambda-variant screens: credentials test-connection row, TTS and
   LiveVoice fetch buttons. Confirm no tint shift (ambient capture) and
   no spinner/label misalignment.
4. Record per-golden: changed pixels, height delta, and whether the
   delta is height-only or a tint/alignment defect. Height-only diffs
   approve the pattern. Tint diffs reopen the lambda-variant color
   choice before any Option A/C phase 2 step adopts it.

## Appendix: method, risks, unresolved

Method: all counts come from `grep -r`/`find` in the report worktree at
base `ccb1551b3` (commands in the spike brief). The child read in full:
the theme core (`Theme.kt`, `EnclaveThemeSpec.kt`, `NeoBrutalistSpec.kt`,
`TonalSpec.kt`, resolvers, `EnclaveThemeId.kt`, `EnclaveNeoTokens.kt`,
`Color.kt`), the persistence chain (domain prefs, DataStore repository,
mapping, app ViewModel, settings selection and ViewModel theme paths),
and the button/surface internals (`EnclaveTextButton`,
`EnclavePrimaryButton`, `EnclaveSecondaryButton`, `EnclaveSurface`,
`EnclaveModifiers`, `EnclaveButtonPressState`, `EnclaveIconButton` core,
`EnclaveModalBottomSheet`). Other components were classified from
import/call-site greps plus spot reads of call patterns (see §2).

Unresolved:

- §2 classes for engine files rest on structural greps and partial reads,
  not full-body reads of `EnclaveSurfaceNode`, the border renderers, and
  `OutlineCache`. A phase 2 estimate should re-read those bodies.
- Tonal golden split (424 total) is exact by elimination; the
  Light/Dark split (≈190/≈188) is filename-based and approximate.
- The prototype is uncompiled. Its `TextButton` API follows the in-repo
  M3 BOM (2026.12.00) usage and stable `ButtonDefaults` signatures.
  The orchestrator compile on the prototype branch is the first proof.
- Stored-Neo install count is unknown. Silent migration impact cannot
  size without product telemetry the spike does not have.
- ENC-137 (pill versus 12dp square) stays open. It gates primary and
  secondary button shape choices in Options A/B/C phase 2.
- Desktop Neo chrome (`desktop/src/theme.rs`) is untouched and needs its
  own Sean decision if Android deletion should mirror there. The spike
  recommends no mirroring assumption.

## 6. Prototype golden delta (orchestrator measurement, 2026-12-23)

The prototype branch compiles. The orchestrator ran the full root
screenshot suite (`testDebugScreenshotTestDefaultTestSuite --continue`)
on prototype commit `4bf72d31c` and compared every rendered PNG
against its committed golden (PIL pixel diff, all modules):

- 139 of 801 rendered goldens changed (17%). 662 are pixel-identical.
- 24 are size changes only: same width, taller height (the Material
  button min-height plus padding). Example: `ByokCredentialsForm`
  1203px → 1260px (+57px at 3x density, ≈19dp).
- 115 are same-size pixel diffs: content below the taller button
  shifts down inside the fixed-height canvas. Full-screen captures
  show the largest percentages (up to 28%) because every field below
  the button moves, not because colors change.
- Visual spot checks (golden vs actual side by side): TextButton
  preview cells and the LiveVoiceConfigure screen. Label text, tint,
  and layout are unchanged. The delta is height/shift only. No tint
  or alignment defect appeared in the samples.

Verdict for section 5: height-only diffs approve the Material-wrapper
pattern for `EnclaveTextButton`, with re-records priced into any
phase-2 rewire. The 48dp bake-in ruling (ENC-1028 slice d) is
compatible: the wrapper already supplies the larger touch target that
grows the button.




