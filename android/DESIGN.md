# PowerMote DESIGN.md

Design system for the PowerMote Android app: a calm, confident, technical remote control for a Windows PC.
Personality: **Calm · Confident · Technical**. Dark-first (the app is always dark). WCAG 2.2 AA target.

## Where the direction comes from

Built with Made Good Designs' free tools (https://madegooddesigns.com):

- **Palette** — [Website Color Palette Generator](https://madegooddesigns.com/tools/website-color-palette-generator/) (`contrast` style, brand `#5b8cff`, split harmony) + [Color Scale Generator](https://madegooddesigns.com/tools/color-scale-generator/) for the semantic action tones.
- **Type pairing** — [Space Grotesk font pairing](https://madegooddesigns.com/space-grotesk-font-pairing/): Space Grotesk headings + Inter body ("Reliable tech").
- **Type scale** — [Type Scale Generator](https://madegooddesigns.com/tools/type-scale-generator/), minor-third (1.2), base 16 px, adjusted for mobile.
- **Contrast** — [Contrast Checker](https://madegooddesigns.com/tools/contrast-checker/): every text/icon pair below passes AA (4.5:1 normal text, 3:1 large/UI).
- **DESIGN.md seed** — [DESIGN.md Generator](https://madegooddesigns.com/tools/design-md-generator/) (Mobile app, Technical/Confident/Calm, brand `#5b8cff`), then refined here.
- **Web status page** — landing-page references from [Frontpages](https://frontpages.dev) (mined with its MCP server): **Exa** (saturated blue hero over a faint blueprint grid, product UI as the one white/contrasting window), **Bolt** (single highlighted word in brand blue under a large bold headline, pill CTAs) and **Nike After Dark** (dark field, oversized display type, soft ambient glow). The page keeps PowerMote's own dark tokens, Space Grotesk/Inter stacks and Sleep-tone pairing card.
- **App redesign (Dec 2026)** — composition references from [Inspo](https://inspomcp.dev) (MCP, `recommend` + `search_screens` + `find_components`): recommended macrostructure **Feature Stack** for a dark technical utility (evidence: 79% dark, grotesk-sans display, cool accents). Exemplars studied: `developer-apple-com` (132 px display numeral with a glow accent on black), `lithic` (thin concentric line geometry on a dark hero card, bold two-line headline), `huly` (ambient glow beneath a bold hero), `reactsummit-com` (a stat band under the hero). Tokens, typefaces and action tones are unchanged; the redesign changes hierarchy, composition and type scale in use.
- Fonts are Space Grotesk and Inter under the SIL Open Font License (licence texts in `android/licenses/`, font files in `android/app/src/main/res/font/`).

## Colour tokens

| Token | Value | Role | Contrast check |
| --- | --- | --- | --- |
| `Bg` | `#0A0C10` | Page background (dark background) | — |
| `SurfaceCard` | `#161920` | Cards, inputs, chips, sheets | — |
| `SurfaceRaised` | `#1E232C` | Raised surface inside cards, icon wells | — |
| `Stroke` | `#2B2F36` | Dividers, card and input borders | — |
| `StrokeStrong` | `#3A4150` | Emphasised outline | — |
| `TextPrimary` | `#EEEFF1` | Body text, headings | 17.0:1 on Bg, 15.3:1 on SurfaceCard |
| `TextSecondary` | `#ADB1BA` | Captions, secondary text | 9.1:1 on Bg, 8.2:1 on SurfaceCard |
| `Accent` | `#5B8CFF` | Primary electric blue: buttons, links, active tool, focus | 6.2:1 on Bg, 5.6:1 on SurfaceCard |
| `AccentOn` | `#111111` | Label/icon on primary and accent fills | 6.0:1 on Accent, 8.9:1 on AccentWarm |
| `AccentWarm` | `#FF9763` | Warm accent: warnings, outdated-server banner, Drop file | 8.3:1 on SurfaceCard |
| `Success` | `#2DD4BF` | Teal: online dot, success, Wake PC / PC stats | passes AA as text on dark surfaces |
| `Danger` | `#FFA5A1` | Coral: errors, offline state | passes AA on dark surfaces |

### Semantic action tones (generated scale 950 → 900 gradient, 300 icon)

| Action | Container start | Container end | Icon / accent | Check |
| --- | --- | --- | --- | --- |
| Sleep | `#182651` | `#273D7D` | `#A1C1FE` | icon 8.1:1 on start |
| Hibernate | `#182651` | `#273D7D` | `#A1C1FE` | shares Sleep's "pause" tone |
| Shut down | `#500B0B` | `#7B1416` | `#FFA5A1` | icon 8.0:1 on start |
| Restart | `#461B00` | `#692F00` | `#F7AE76` | icon 8.0:1 on start |
| Lock | `#01312D` | `#004D47` | `#2DD4BF` | icon 7.6:1 on start |
| Sign out | `#182651` | `#273D7D` | `#C5D9FD` | icon 10.3:1 on start |
| Monitor off | `#1E232C` | `#262C37` | `#B6BCC6` | neutral, low emphasis |

Labels on every action container use `#EEEFF1` (12.3–13.1:1 on all starts).

## Typography

- **Headings / titles / labels on buttons:** Space Grotesk (variable, weights 500–700), tight tracking.
- **Body, captions, chips, form text:** Inter (variable, weights 400–700).
- Scale (minor-third 1.2): headline 30/34 sp (-0.6 sp tracking), titleLarge 20/25, titleMedium 17/22, titleSmall 15/20, bodyLarge 16/24, bodyMedium 14/21, bodySmall 12.5/18, labelLarge 15/20, labelMedium 13/18, labelSmall 11/15 (+0.4 tracking, used for status pill and "PC REMOTE").

## Shape and spacing

- Radii: command cards **28 dp**, status/section cards **20–24 dp**, chips/inputs/buttons **16 dp**, icon wells **13–16 dp**, status pills full round, dialogs **28 dp**, widgets **24 dp** outer / **16 dp** buttons.
- Spacing grid: 4 / 8 / 12 / 16 / 20 dp; screen gutter 20 dp; card padding 14–18 dp.
- Touch targets: primary buttons ≥ 142 dp tall; chips 44 dp; media keys 46 dp in a 6-up bar; icon buttons 38–40 dp with Material minimum touch size.

## Components

- **Blueprint backdrop** (Home and Onboarding): 44 dp grid lines fading out over the top 560 dp, plus one Accent radial glow at the top-left in dark themes. Purely decorative (`Canvas`), sits behind the header and hero card.
- **Brand header** (`PowerMoteBrand`): 40 dp `Accent` tile with `AccentOn` bolt, "PowerMote" in Space Grotesk 20 sp, "PC REMOTE" in 11 sp labelSmall with 1.6 sp tracking; the settings gear sits opposite on Home as an icon button with content description "PC settings".
- **PC hero card** (Home, below the brand header): 28 dp `SurfaceCard` + 1 dp `Stroke`, `displaySmall` 30 sp hostname, 54 dp icon well (`SleepContainer` + `SleepIcon` when online, `SurfaceRaised` + `TextSecondary` otherwise), and an eyebrow above it ("SET UP", "CONNECTED TO", "NOT REACHABLE", "CONNECTING"). `StatusPill` (Online = `Success`, Offline = `Danger`, Checking/Not set = `TextSecondary`) sits on the top row beside the refresh icon. Three 1 dp concentric signal arcs (action tint at 12%) and a soft `Success` glow radiate from the bottom-right corner. When online with PC data, a stat band sits under a divider: BATTERY (teal when charging), UPTIME, SCHEDULES — 11 sp tracked labels over 17 sp values with 1 dp vertical dividers. Offline and unset states simply omit the band.
- **Command bento** (Home): featured 150 dp `Sleep` tile (1.45 weight) beside `Lock` (1.0, 150 dp); `Shut down` and `Restart` (132 dp each) sit in the row below. Every tile keeps its semantic gradient, 1 dp tinted border, 42–46 dp icon well, 17 sp Space Grotesk label, 12.5 sp tagline at 72% opacity, and adds a 11 sp index in the top-right ("01"–"04"). The featured tile carries a 104 dp echo of its icon at 10% opacity, bottom-right. Disabled tiles drop to 55% opacity; busy tiles swap the icon for a spinner.
- **Numbered eyebrows** (`Eyebrow`): 11 sp `Accent` index + 18 dp 1 dp rule + `labelMedium` label at 0.8 sp tracking. Used for "01 — Commands", "02 — Quick tools", "03 — Media" and the dynamic PC sections ("Schedules", "Scenes", "On your PC") so each section reads like a chapter; the visible section words themselves stay as-is.
- **Tool chips** (Timer, Wake PC, Send to PC, Drop file, PC stats, Hibernate, Sign out, Monitor off): full-round 44 dp pills on `SurfaceCard` with a 17 dp tinted icon, 13 sp Inter Medium label and 12/15 dp horizontal padding in a sideways scroller.
- **Media bar**: one 22 dp `SurfaceCard` bar holding six equal 46 dp icon buttons (play/pause, next, previous, volume up/down, mute) with 20 dp `TextPrimary` icons.
- **Pending banner**: `Accent` at 10% fill / 30% border, 20 dp radius, timer icon well, "Sleep scheduled for HH:mm" in Space Grotesk 15 and a Cancel text button in `Accent`.
- **Outdated-server banner**: `AccentWarm` 8% fill / 30% border with an info icon.
- **Lists** (Schedules, On your PC): 20 dp / 18 dp `SurfaceCard` rows with a 34–38 dp Sleep-toned icon well, title in Space Grotesk 15, meta in muted Inter 12.5, trailing action in `Accent`.
- **Onboarding**: the same backdrop and brand header, then a 228 dp illustration stage — a 148 dp gradient icon tile (44 dp radius, action tone per step), three 1 dp signal rings, an Accent glow, and a 132 sp ghost step numeral ("01") aligned to the trailing edge. The step label ("STEP 1 OF 3") is Accent with a 1 dp rule filling the row, followed by the `headlineMedium` title and `bodyMedium` copy; indicator bars and a 54 dp, 18 dp-radius primary button close the screen.
- **Settings and Send to PC headers**: an Accent "PC REMOTE" eyebrow over the `headlineSmall` / `titleLarge` screen title and back arrow; settings cards use 24 dp radius.
- **Dialogs**: 28 dp radius, `SurfaceCard` container, 50 dp action-toned icon well, Space Grotesk 20 title, Inter 14 body, pill-shaped confirm buttons using the action tone with `#111111` text.
- **Inputs**: `SurfaceCard` fill, 16 dp radius, 1 dp `Stroke` border, `Accent` focus border/label/cursor, `Danger` error border and supporting text.
- **Switches**: `Accent` track with `#111111` thumb when on.
- **Widgets, tiles, launcher icon**: the same tokens — widget background `#0A0C10`, button fills `#182651 / #500B0B / #461B00 / #01312D`, label `#EEEFF1`; launcher background `#182651` with a `#A1C1FE` bolt; Quick Settings glyphs white for system tinting.
- **Web status page** (`http://127.0.0.1:8765/`): same dark tokens. Full-width hero on a blueprint grid (56 px lines, accent + success ambient glows) with an eyebrow, a clamp(40–68 px) Space Grotesk headline and a muted lede; fixed brand bolt tile and a teal "Server running" pill in the top bar. Below it one "Connect a phone" window panel (`Surface` gradient, 26 dp radius, 3-dot bar, API pill) holding two quick cards — Pairing code on the Sleep gradient (`#182651 → #273D7D`, 40+ px, letter-spaced) and PC address on `SurfaceRaised` — then the remaining rows as a th/td token table with monospace `#A1C1FE` values. Stacks to one card column below 540 px. Only the status dot animates, and only under `prefers-reduced-motion: no-preference`.

## Voice

Short, unhurried, plain sentences. No exclamation marks. Name the real unit or value ("Saved to …", "next Wed 23:30", "87% · plugged in"). Confirmation dialogs say what will happen and what the user can do about it.

## Rules

1. Use the tokens above (Compose `Theme.kt` values); do not introduce raw hex values in screens.
2. Never place text directly on an action container without checking contrast; labels use `TextPrimary`.
3. One primary accent (`Accent`) per view plus semantic action tones; `AccentWarm` is for warnings and the Drop file tool only.
4. Keep the horizontal rhythm: 20 dp gutters, 14 dp grid gap, 8–10 dp between chips.
5. Every tappable icon carries a content description; busy states replace icons with spinners instead of disabling silently.
6. Follow system / Light / Dark / Pure black are the Appearance options; tokens switch through the palette state in `Theme.kt`.

## Appearance modes

- **Dark (default):** tokens above.
- **Pure black (OLED):** background `#000000`, surface `#0A0A0C`, raised `#121216`, border `#232329` / `#34343C`; text, accents and action tones stay the same.
- **Light:** background `#FAFAFB`, surface `#FFFFFF`, raised `#F1F3F7`, border `#D5D9E1` / `#B8BECB`, text `#21242B`, muted `#5F636D`, accent `#3256BD`, on-accent `#FFFFFF`, warm accent `#A9570B`, success `#106F65`, danger `#B30E21`. Checked with the Contrast Checker: text 14.9–15.5:1, muted 5.8–6.0:1, accent 6.3–6.6:1, warm 5.0–5.2:1, success 6.0:1, danger 6.7–7.0:1. Command cards keep the dark semantic gradients; labels on pastel confirm buttons use the fixed `OnSemantic` `#111111` (10.0–10.4:1).
- **System:** follows the phone's dark/light setting.
