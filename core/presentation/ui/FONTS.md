# Bundled UI fonts (`:core:presentation:ui`)

| File | Family | License |
|------|--------|---------|
| `res/font/inter_regular.ttf` | Inter | [OFL 1.1](https://openfontlicense.org/) |
| `res/font/inter_medium.ttf` | Inter | [OFL 1.1](https://openfontlicense.org/) |
| `res/font/inter_semibold.ttf` | Inter | [OFL 1.1](https://openfontlicense.org/) |
| `res/font/inter_bold.ttf` | Inter | [OFL 1.1](https://openfontlicense.org/) |

Latin subset files from [Fontsource](https://fontsource.org/) for reliable Compose Preview and offline use.

- **Inter** — assistant markdown body, headings, lists, tables, and captions (`EnclaveMarkdownFontFamily` / `EnclaveReadingFontFamily` / `LlmBodyTextStyle`, weights 400/500/600/700) (ENC-1391).
- App UI type uses the gospel system-sans fallback (`FontFamily.Default` via `EnclaveTypography.uiFontFamily`); this module bundles no UI-chrome font.
- Source Serif 4 was removed from this module in ENC-1391 (Android). The desktop crate keeps its own Source Serif 4 copies for desktop Markdown; see `desktop/src/icons.rs`.
