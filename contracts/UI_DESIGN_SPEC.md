# UI_DESIGN_SPEC.md

Scope: Android Compose visual identity — theme families, tokens, locked
chat/input/history specs, previews. Desktop tokens live in `DESKTOP_RULES.md`.
Enforce with `ARCHITECTURE_RULES.md` (Scaffold/IME).

**Authority.** The Shippopotamus gospels are canonical for **new** UI work:
`contracts/gospel/design/colors.md` (semantic palette, both modes),
`contracts/gospel/design/identity.md` (identity and shape language),
`contracts/gospel/android/compose.md` (components and buttons), and
`contracts/gospel/android/glass.md` (glass bars, sheets, and overlays),
routed via `contracts/gospel/AGENTS.md` (submodule; values live in
`:core:presentation:ui` `ShippopotamusTokens.kt`, guarded by
`ShippopotamusTokensTest`). Where gospel and §§ below conflict, gospel wins
for new work and the register (§3) governs existing surfaces in preserve-mode
until ratified migration sub-issues land. Never silently resolve a registered
conflict in feature code.

## 1. Invariants

| Always | Never |
|---|---|
| Semantic tokens from the active theme spec (`:core:presentation:ui`) | Hex literals or raw Material chrome (`Button`, `Card`, …) in `:feature:*`/`:app` — Detekt-enforced |
| Neutral spec-driven `Enclave*` components; extend them before inventing styles | Name new public components `Neo*`/`Material*`, or branch on theme family in feature code |
| One accent per family/screen; semantic exceptions only (shield red `Color.Red`, success/error) | Second competing accent (gradients, neon, hazard colors) on the same screen |
| `@Preview` matrix for shared components (Tonal + Neo × Light + Dark); deferred lambda state reads in modifiers | Real ViewModels/Hilt in previews; tying recomposition directly to fast-emitting state |
| Functional motion only (press/scroll/IME feedback), respecting reduced motion | Decorative loops, marquees, scroll-jacking, landing-page/dashboard templates |
| WCAG AA contrast; 48dp touch targets | Blank empty/loading/error panes |

## 2. Theme families

Two families share one semantic spec bundle (`EnclaveThemeId` Tonal/NeoBrutalist,
`ColorMode` System/Light/Dark, `EnclaveThemeSpec`, `LocalEnclaveTheme`;
`ThemePreferences` persisted via DataStore, mapped domain → UI by the app shell).
Feature code depends on semantics, never on `MaterialTheme` or family details.
The root theme composable is the only place resolving a spec
(`(family, dark) → spec`) and the only place wrapping `MaterialTheme`;
adding a family is a new spec file, no feature rewrites. Settings exposes
**Theme family** and **Appearance**; changes recompose without restart.

One `Enclave*` implementation per component serves both families: components
read the spec accessor, never branch per family internally, and may delegate
ripple/state-layer/content-color details to Material primitives fed by the
`Theme.kt` bridge. Detekt `ForbiddenMaterialComposeInFeatures` +
`ForbiddenRawColorLiteralInFeatures` enforce the feature-side bans.

- **Material bridge (target contract):** the bridge derives the complete M3
  color roles and type scale from the spec + gospel tokens (background layers →
  background/surface/container tiers, indigo accent → primary/containers,
  border steps → outline roles, semantics → error/containers, scrim/overlay →
  scrim), with no framework-default fallbacks once the bridge-expansion tickets
  land; until then the shipped family resolves its current role subset from the
  gospel tokens. The neutral spec itself carries only family-shared roles.
- **Typography semantics:** `labelLarge` for buttons, body as reading style,
  gospel `bodySmall` letter-spacing adjustment, never weight 300; gospel font
  families (Shippopotamus Sans, falling back to Roboto Flex/Google Sans Flex
  variable until a gospel font asset ships).
- **Tonal borders/elevation:** borders on outlined variants only (1dp outline
  role, 2dp accent when focused); filled/tonal/elevated variants are borderless
  and separate via tonal tiers + standard M3 elevation. That elevation is not
  the banned decorative soft shadow; Tonal never uses Neo's hard offset shadow.
- **Neo geometry:** 4dp corners, 2dp borders, hard offset shadows, peach accent
  on dark. Neo is product chrome — not industrial/CRT brutalism.
- **Shapes (Tonal):** M3 scale via `ShippopotamusShapeScale` (canonical radii
  in the gospel/`ShippopotamusTokens.kt`); role mapping: extraSmall text-field
  tops/small containers · small menus/chips · medium cards/panels/dialogs/sheets/
  square buttons · large hero cards/FABs · extraLarge sheet tops/large dialogs ·
  full pill buttons/extended FABs/switch/nav indicator. Nested child radius =
  parent radius − padding.
- **Buttons:** gospel pill is the Tonal goal default; the square variant is
  allowed (shipped 12dp Tonal button is that variant). Formal ratification of
  Enclave's Tonal button language is pending Sean (ENC-137) — don't migrate
  existing screens on this alone. Both variants morph on press per the gospel.
- **Glass bars/sheets:** gospel glass (Haze) is canonical for bars, sheets, and
  overlays — top bar always glazed, bottom bar always glass, never solid;
  body/content surfaces stay opaque tonal. Shipped glass already
  runs on the Haze 2.x API (`EnclaveGlassHost`/`GlassStyleResolver` in
  `:core:presentation:ui`); Tonal translucent / Neo opaque per spec.
- **Bar icon buttons (ENC-976, Sean-directed; Stratum parity):** icon buttons
  on bars, screen/sheet headers, and list rows are NAKED — no container
  background, border, or shadow; the bar/row is the surface — and tinted the
  whitish onSurface role. `EnclaveIconButton` is the one canonical component
  for this job; its KDoc carries the when-to-use rule and the documented
  container exceptions (floating-over-content and media-surface buttons pass
  an explicit background). Filled/primary color is reserved for emphasis and
  active/selected states: filled icon tiles, toggles, segmented controls,
  and primary buttons keep their fill and are not bar icon buttons.
  `EnclaveSecondaryIconButton` is the separate dense in-content action
  (message/bubble rows), never a bar button. The composer is all-naked
  (Sean, Dec 16 2026, chosen from rendered mockups; this supersedes the
  earlier trailing-action container exception recorded the same day): the
  attach action and every trailing action (`StandardTrailingAction`:
  send/mic/stop, live-voice, expand) render with no container, and state
  reads from the icon tint alone — whitish onSurface at rest, error for
  the recording/generating stop action, primary for the send action and
  the enabled live-voice action (primary marks primary/active actions),
  standard disabled alpha when disabled. This supersedes the §4
  input-bar lock for the composer buttons' chrome only; the rest of §4
  stands.
- **Spec-carried exceptions** (rendering-unchanged, read from spec, not tokens):
  `screenHorizontalPadding` 20dp both families; `userBubbleShadowOffset` 6dp;
  `thumbnailCorner` 6dp; `pillShape` 50%; `iconTileSize` 40dp; family-shaped
  `sheetShape`/`sheetHandleShape`; `mediaStage` true black + `onMedia` white
  (sanctioned fullscreen-media exception in both families/modes).

Preserve-mode code homes: `Color.kt`, `TonalSpec.kt`, `NeoBrutalistSpec.kt`,
`Type.kt`, and `EnclaveNeoTokens.kt` (in `:core:presentation:ui`) drive the
shipped dual-family themes; gospel adoption does not rewrite their values
until a ratified migration re-points the specs at gospel tokens.

## 3. Reconciliation register (Enclave legacy vs gospel)

These entries are Enclave's local exceptions to gospel canon in the v2 sense:
Area is the scope, Status carries the reason, and the owner is Sean —
ratification happens only through the named migration sub-issues.

Already aligned: semantic-token architecture with Detekt hex/Material bans;
dark-first intent; 48dp targets; tonal no-hard-shadow direction.

| # | Area | Status |
|---|---|---|
| C1–C6 | Accent, dark surfaces, text ramp, borders, pure black/white, light+Dynamic Color | **Resolved for Material (Tonal):** gospel palette live via `ShippopotamusTokens`. Neo legacy values (peach dark, purple light, zinc ramp) unchanged and sanctioned for Neo only. |
| C7 | Hard shadows / Neo geometry | Open. Neo family keeps 4dp/2dp/hard shadow; gospel tonal model governs new non-Neo work. |
| C8 | Typography | Open. Legacy `Type.kt` scales/fonts are preserve-mode; new work follows gospel M3 scale. |
| C9 | Spacing system | Open. No Spacing object yet; use spec roles (§2 exceptions) over ad-hoc padding. |
| C10 | Component metrics | Open (heights/switch/nav/field metrics). Button shape: see §2 (ENC-137 pending). |
| C11 | Input bar | Open vs field spec, but §4 lock wins for existing chat input until explicitly migrated. |
| C12 | Motion | Open. Enclave functional-only motion stands for existing surfaces; gospel expressive/morph primitives are for new work within §1. |
| C13 | Glass/blur | **Resolved in glass direction** for bars/sheets/overlays (§2); shipped on Haze 2.x. |
| C14 | Semantic colors | Open. Legacy error/success/provider-tier colors preserve-mode; gospel desaturated set for new work. |

Full register closure is a ratification audit, not a drive-by restyle: changing
a registered-conflict surface's values requires the migration sub-issue that
ratifies it.

## 4. Locked specs (preserve exactly)

**Chat.** `ChatScreen` owns its `Scaffold` (`ChatTopBar`, local `SnackbarHost`,
`contentWindowInsets = WindowInsets(0)`; IME pattern in `ARCHITECTURE_RULES.md`).
Top bar: left menu → History (callback), center "Enclave" + `ModeBadge` only in
Crew/Think mode, right new-chat → `viewModel.createNewChat()`. `MessageList` is
a `LazyColumn` (`reverseLayout = false`, stable keys); bubbles use 20dp
asymmetric corners — user bottom-right 4dp, assistant bottom-left 4dp.

**Input bar — do not alter:** `Row` (text field `weight(1f)` + send button);
`RoundedCornerShape(28.dp)`; multiline max 6 lines then internal scroll; text
cleared immediately on send; text-area start padding 16dp; 16sp/22sp type;
collapse icon at `Alignment.TopEnd`, zero offset; outer horizontal padding
16dp; action-row icon spacing 4dp. Keep room for attachment chips above the field.

**History.** Owns its `Scaffold`+`HistoryTopBar` (back · search field · settings);
stable lazy keys; sticky date-group headers; search filtering lives only in
`HistoryViewModel`.

## 5. Change modes and system UI

For any UI edit, first fix the mode — **new** (gospel canonical), **extend**
(current tokens/components on that surface), or **preserve** (locked §4 specs
must not drift) — then make the smallest change in that mode. Reuse existing
`Enclave*` components/spec roles before adding tokens; add a spec role when a
value repeats across screens. Don't rewrite copy, navigation labels, or
information architecture unless asked. Small edits need no design document or
audit table; reserve written plans for consequential migrations
(workflow triage in `contracts/WORKFLOW.md` is separate).

Progress >30s uses `Notification.ProgressStyle`; `DownloadScreen` derives its
percentage directly from `WorkInfo.progress` (no mirrored ViewModel state).

## Verification

`./gradlew detekt` (Material/hex rules, `maxIssues: 0`),
`./gradlew :app:assembleDebug`, Light+Dark previews present, and screenshot
goldens via `testDebugScreenshotTestDefaultTestSuite` when shared components
change — review every regenerated PNG (`UNIT_TESTING.md` for gates/tiers).