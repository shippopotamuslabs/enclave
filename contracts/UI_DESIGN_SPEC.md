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
| `@Preview` matrix for shared components (Tonal Light + Dark); deferred lambda state reads in modifiers | Real ViewModels/Hilt in previews; tying recomposition directly to fast-emitting state |
| Functional motion only (press/scroll/IME feedback), respecting reduced motion | Decorative loops, marquees, scroll-jacking, landing-page/dashboard templates |
| WCAG AA contrast; 48dp touch targets | Blank empty/loading/error panes |

## 2. Theme

One family (Tonal) uses one semantic spec bundle (`ColorMode`
System/Light/Dark, `EnclaveThemeSpec`, `LocalEnclaveTheme`;
`ThemePreferences` persisted via DataStore, mapped domain → UI by the app shell).
Feature code depends on semantics, never on `MaterialTheme` details.
The root theme composable is the only place resolving a spec
(`dark → spec`) and the only place wrapping `MaterialTheme`.
Settings exposes **Appearance** (color mode); changes recompose without restart.
The NeoBrutalist family was deleted (ENC-1050, ENC-1032 phase 1): no family
value is read at runtime. A stored legacy `theme_family` value migrates once:
`Tonal` deletes silently; any other stored value records an exceptional
failure, deletes the key, and falls back to Tonal at the stored color mode.

One `Enclave*` implementation per component serves the Tonal family: components
read the spec accessor and may delegate
ripple/state-layer/content-color details to Material primitives fed by the
`Theme.kt` bridge. Detekt `ForbiddenMaterialComposeInFeatures` +
`ForbiddenRawColorLiteralInFeatures` enforce the feature-side bans.

- **Material bridge (target contract):** the bridge derives the complete M3
  color roles and type scale from the spec + gospel tokens (background layers →
  background/surface/container tiers, indigo accent → primary/containers,
  border steps → outline roles, semantics → error/containers, scrim/overlay →
  scrim), with no framework-default fallbacks once the bridge-expansion tickets
  land; until then the shipped spec resolves its current role subset from the
  gospel tokens.
- **Typography semantics:** `labelLarge` for buttons, body as reading style,
  gospel `bodySmall` letter-spacing adjustment, never weight 300; gospel font
  families (Shippopotamus Sans, falling back to Roboto Flex/Google Sans Flex
  variable until a gospel font asset ships). Markdown reading text is the
  ENC-1391 exception: assistant Markdown in ChatScreen uses bundled Inter
  (400/500/600/700, `EnclaveMarkdownFontFamily` / `LlmBodyTextStyle` 16sp/24sp)
  for prose, headings, lists, tables, and captions. App UI type stays on
  the gospel system-sans fallback; Source Serif 4 no longer ships on Android.
- **Borders/elevation:** borders on outlined variants only (1dp outline
  role, 2dp accent when focused); filled/tonal/elevated variants are borderless
  and separate via tonal tiers + standard M3 elevation. That elevation is not
  the banned decorative soft shadow. The only hard offset shadow is the locked
  user-bubble shadow (spec-carried exception below).
- **Shapes (Tonal):** M3 scale via `ShippopotamusShapeScale` (canonical radii
  in the gospel/`ShippopotamusTokens.kt`); role mapping: extraSmall text-field
  tops/small containers · small menus/chips · medium cards/panels/dialogs/sheets/
  square buttons · large hero cards/FABs · extraLarge sheet tops/large dialogs ·
  full pill buttons/extended FABs/switch/nav indicator. Nested child radius =
  parent radius − padding.
- **Buttons:** gospel pill is the Tonal goal default; the square variant is
  allowed (shipped 12dp Tonal button is that variant). Pill ratified as the
  Tonal default (ENC-1052, Dec 23 2026): the shared segmented control carries
  the pill via the theme spec; remaining square buttons migrate under their
  own tickets. Migrated shared buttons use Material state layers. They do
  not morph on press. The press-morph plumbing had no callers after
  ENC-1051. ENC-1076 deleted it.
- **Glass bars/sheets:** gospel glass (Haze) is canonical for bars, sheets, and
  overlays — top bar always glazed, bottom bar always glass, never solid;
  body/content surfaces stay opaque tonal. Shipped glass already
  runs on the Haze 2.x API (`EnclaveGlassHost`/`GlassStyleResolver` in
  `:core:presentation:ui`); translucent per spec.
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
  `screenHorizontalPadding` 20dp; `userBubbleShadowOffset` 6dp;
  `thumbnailCorner` 6dp; `pillShape` 50%; `iconTileSize` 40dp;
  `sheetShape`/`sheetHandleShape`; `mediaStage` true black + `onMedia` white
  (sanctioned fullscreen-media exception in both modes).

Preserve-mode code homes: `Color.kt` (provider tiers only), `TonalSpec.kt`,
and `Type.kt` (in `:core:presentation:ui`) drive the shipped Tonal theme;
shared layout metrics live in `EnclaveTokens.kt` (re-homed values unchanged,
ENC-1050). ENC-1051 migrated the shared primitives and the renderer to
Material wrappers. The custom surface engine (`EnclaveSurfaceNode` and
friends) now serves direct modifier callers only. Register entry C15
carries the remaining debt. It is not a new preserve-mode surface.

## 3. Reconciliation register (Enclave legacy vs gospel)

These entries are Enclave's local exceptions to gospel canon in the v2 sense:
Area is the scope, Status carries the reason, and the owner is Sean —
ratification happens only through the named migration sub-issues.

Already aligned: semantic-token architecture with Detekt hex/Material bans;
dark-first intent; 48dp targets; tonal no-hard-shadow direction.

| # | Area | Status |
|---|---|---|
| C1–C6 | Accent, dark surfaces, text ramp, borders, pure black/white, light+Dynamic Color | **Resolved for Material (Tonal):** gospel palette live via `ShippopotamusTokens`. |
| C7 | Hard shadows / Neo geometry | **Closed by removal (ENC-1050):** the Neo family is deleted; no hard offset shadows remain except the locked user-bubble shadow. |
| C8 | Typography | Open. `Type.kt` Markdown reading style is Inter 16sp/24sp since ENC-1391 (headings/code per `Theme.kt`); the Neo IBM Plex scale branch is deleted (ENC-1050); new UI work follows the gospel M3 scale on the system-sans fallback. |
| C9 | Spacing system | Open. No Spacing object yet; use spec roles (§2 exceptions) over ad-hoc padding. |
| C10 | Component metrics | Open (heights/switch/nav/field metrics). Button shape: see §2 (pill ratified, ENC-1052). |
| C11 | Input bar | Open vs field spec, but §4 lock wins for existing chat input until explicitly migrated. |
| C12 | Motion | Open. Enclave functional-only motion stands for existing surfaces; gospel expressive/morph primitives are for new work within §1. Button press morph is carved out in C16. |
| C13 | Glass/blur | **Resolved in glass direction** for bars/sheets/overlays (§2); shipped on Haze 2.x. |
| C14 | Semantic colors | Open. Provider-tier colors preserve-mode (`Color.kt`); error/success read the gospel tokens since ENC-1050. |
| C15 | Custom surface engine | Open. The engine stays after ENC-1051 for direct modifiers. `enclaveSurface`: 38 caller files (chat 13, core-ui shared 8, settings 6, studio 4, onboarding 3, core-ui enclave 3, history 1). `enclaveMenuSurface`: 5 main files plus 1 screenshot test file. `enclaveSurfaceEdges`: 1 file. `UserBubble` needs the asymmetric shape and the 6dp offset shadow (§4 lock, §2 exception). It is the hard dependency. Other `withShadow` sites resolve to 0dp/Transparent under Tonal. They migrate mechanically. Migration runs as per-group follow-up tickets. Full deletion waits for Sean's ruling on the §4 bubble shadow. |
| C16 | Shared button primitives (ENC-1051 migration) | Open. Gospel (`android/compose.md`) presses pill and square buttons to `ShippopotamusPressedShape` 12dp on a high-stiffness spring at scale 0.96 plus ripple. The morph does not apply here: Material state layers and ripple inside the Material 3 wrappers (ENC-1062 et seq.) replace it. ENC-1076 deleted the morph plumbing as dead code. Owner: Sean (Option C, ENC-1032/ENC-1051). |
| C17 | Headline gradient (ENC-1375, ENC-1376) | Waived by Sean approval of the ENC-1375/ENC-1376 mockups: the indigo gradient on headline line 2 is the one gradient in the app (the §1 one-accent rule otherwise stands). Colors live in the `accentGradientStart`/`accentGradientEnd` spec roles; values and contrast vs `surfaceBase` are pinned in `ShippopotamusTokensTest`. Scope: `PaywallScreen` headline line 2 and onboarding `MediaStep` headline line 2 ("plugins."). Owner: Sean. |

Full register closure is a ratification audit, not a drive-by restyle: changing
a registered-conflict surface's values requires the migration sub-issue that
ratifies it.

## 4. Locked specs (preserve exactly)

**Chat.** `ChatScreen` owns its `Scaffold` (`ChatTopBar`, inline turn error surface
replacing the former local `SnackbarHost` per ENC-1113,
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