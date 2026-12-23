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

- **PC status card** (home, below the brand header): `SurfaceCard` + 1 dp `Stroke`, 24 dp radius; icon well `SurfaceRaised` with `Accent` monitor icon when online; PC hostname in Space Grotesk 17; address in muted Inter 12.5; status pill (Online = `Success`, Offline = `Danger`, Checking/Not set = `TextSecondary`) on a 12% tint with 32% border; refresh icon at the trailing edge.
- **Command cards** (Sleep, Shut down, Restart, Lock): vertical gradient from container start to end, 1 dp border of the icon colour at 22%, 16% icon well, 26 dp icon, 17 sp Space Grotesk label, 12.5 sp Inter tagline at 72% opacity. Disabled cards drop to 55% opacity; busy cards swap the icon for a spinner.
- **Tool chips** (Timer, Wake PC, Send to PC, Drop file, PC stats, Hibernate, Sign out, Monitor off): horizontal scroller of 44 dp `SurfaceCard` squircles with a 17 dp tinted icon and 13 sp Inter Medium label.
- **Media bar**: one 20 dp `SurfaceCard` bar holding six equal 46 dp icon buttons (play/pause, next, previous, volume up/down, mute) with 20 dp `TextPrimary` icons.
- **Pending banner**: `Accent` at 10% fill / 30% border, 20 dp radius, timer icon well, "Sleep scheduled for HH:mm" in Space Grotesk 15 and a Cancel text button in `Accent`.
- **Outdated-server banner**: `AccentWarm` 8% fill / 30% border with an info icon.
- **Lists** (Schedules, On your PC): 20 dp / 18 dp `SurfaceCard` rows with a 34–38 dp Sleep-toned icon well, title in Space Grotesk 15, meta in muted Inter 12.5, trailing action in `Accent`.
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
